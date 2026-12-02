package com.carplaybox.navigation;

import android.app.ActivityManager;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import android.util.Log;
import org.json.JSONObject;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Firmware-signed, read-only adapter for Baidu Auto's authorized LBS API. No shared UID. */
public final class NavigationProvider extends ContentProvider {
    private static final String MAP="com.baidu.naviauto",CLIENT="com.carplaybox.audio";
    private static final String API=MAP+".imaplbs.IMapAutoAPIService",EVENT=MAP+".imaplbs.IEventListener";
    private final BaiduRouteState state=new BaiduRouteState();
    private Handler handler;
    private IBinder remote;
    private byte[] key;
    private boolean bound;
    private long nextBind,requestedAt;
    private int requestId,generation,mapUid=-1;
    private String pid,lastError="";
    private volatile Bundle latest=new Bundle();
    @Override public boolean onCreate() {
        HandlerThread t=new HandlerThread("carplay-baidu-lbs");t.start();handler=new Handler(t.getLooper());
        pid=Integer.toString(android.os.Process.myPid());return true;
    }
    @Override public Bundle call(String method,String arg,Bundle extras) {
        try {
            if(Binder.getCallingUid()!=getContext().getPackageManager().getApplicationInfo(CLIENT,0).uid)
                throw new SecurityException("Only CarPlay Audio can read navigation");
        }catch(android.content.pm.PackageManager.NameNotFoundException e){throw new SecurityException("CarPlay Audio missing");}
        if(!"snapshot".equals(method))throw new IllegalArgumentException("Unknown method");
        // No remote IPC on this Binder thread, and no map process is started at boot.
        handler.removeCallbacks(poll);handler.post(poll);
        return new Bundle(latest);
    }
    private boolean mapRunning() {
        List<ActivityManager.RunningAppProcessInfo> processes=getContext().getSystemService(ActivityManager.class).getRunningAppProcesses();
        if(processes!=null)for(ActivityManager.RunningAppProcessInfo p:processes)
            if(MAP.equals(p.processName))return true;
        return false;
    }
    private final Runnable poll=()->{
        long now=SystemClock.uptimeMillis();
        try {
            if(!mapRunning()){if(bound)disconnect();return;}
            if(remote==null) {
                if(bound && now-requestedAt>15000)disconnect();
                if(!bound && now>=nextBind) {
                    mapUid=getContext().getPackageManager().getApplicationInfo(MAP,0).uid;
                    requestedAt=now;nextBind=now+10000;
                    bound=getContext().bindService(new Intent().setComponent(new ComponentName(MAP,MAP+".imaplbs.LBSApiService")),this.connection,Context.BIND_AUTO_CREATE);
                }
            } else if(now>=nextBind) {
                nextBind=now+3000;
                request("is_in_navi",false);
                if(state.active)request("get_remain_info",false);
            }
            publish();
        }catch(Exception e){error(e);disconnect();}
    };
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName name,IBinder binder){handler.post(()->{
            if(!bound)return;
            try {
                remote=binder;final int session=++generation;
                key=Base64.decode(send("on_sync_connect_state"),Base64.DEFAULT);
                if(key.length!=16 && key.length!=24 && key.length!=32)throw new IllegalStateException("Invalid LBS key");
                binder.linkToDeath(()->handler.post(()->{if(session==generation)disconnect();}),0);
                Parcel data=Parcel.obtain(),reply=Parcel.obtain();
                try {
                    data.writeInterfaceToken(API);data.writeStrongBinder(new Binder(){
                        @Override protected boolean onTransact(int code,Parcel in,Parcel out,int flags)throws RemoteException {
                            if(code==INTERFACE_TRANSACTION){if(out!=null)out.writeString(EVENT);return true;}
                            if(code!=1)return super.onTransact(code,in,out,flags);
                            if(Binder.getCallingUid()!=mapUid)throw new SecurityException("Unexpected LBS sender");
                            in.enforceInterface(EVENT);String message=in.readString();
                            if(message!=null && message.length()<=65536)handler.post(()->{
                                if(session==generation)try{response(message);}catch(Exception e){error(e);}
                            });
                            return true;
                        }
                    });data.writeString(pid);
                    if(!remote.transact(2,data,reply,0))throw new RemoteException("No LBS listener API");reply.readException();
                }finally{data.recycle();reply.recycle();}
                request("add_on_navi_status_change_listener",true);
                request("add_on_remain_info_change_listener",true);
                request("add_on_turn_info_change_listener",true);
                request("is_in_navi",false);nextBind=0;lastError="";
                Log.i("CarPlayNavigation","Baidu authorized navigation subscription ready");
            }catch(Exception e){error(e);disconnect();}
        });}
        @Override public void onServiceDisconnected(ComponentName name){handler.post(()->disconnect());}
        @Override public void onBindingDied(ComponentName name){handler.post(()->disconnect());}
        @Override public void onNullBinding(ComponentName name){handler.post(()->disconnect());}
    };
    private String send(String message)throws Exception {
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{data.writeInterfaceToken(API);data.writeString(message);
            if(!remote.transact(1,data,reply,0))throw new RemoteException("No LBS send API");
            reply.readException();return reply.readString();
        }finally{data.recycle();reply.recycle();}
    }
    private String crypt(String text,boolean encrypt)throws Exception {
        // Fixed IV is part of this vendor's local Binder protocol, not our storage format.
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(encrypt?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),
            new GCMParameterSpec(128,"7777889654578967".getBytes(StandardCharsets.UTF_8)));
        byte[] bytes=cipher.doFinal(encrypt?text.getBytes(StandardCharsets.UTF_8):Base64.decode(text,Base64.DEFAULT));
        return encrypt?Base64.encodeToString(bytes,Base64.NO_WRAP):new String(bytes,StandardCharsets.UTF_8);
    }
    private void request(String function,boolean listener)throws Exception {
        JSONObject json=new JSONObject().put("requestId",++requestId).put("function",function).put("flag",listener?1:0).put("pid",pid);
        String result=send(crypt(json.toString(),true));
        if(result!=null && !result.isEmpty())response(result);
    }
    private void response(String encrypted)throws Exception {
        if(encrypted.length()>65536)throw new IllegalArgumentException("Oversized LBS message");
        JSONObject json=new JSONObject(crypt(encrypted,false));
        if(json.optInt("errorCode",-1)!=0)throw new IllegalStateException("LBS error "+json.optInt("errorCode"));
        String function=json.optString("function"),result=json.optString("result","");
        long now=SystemClock.uptimeMillis();
        if(function.equals("is_in_navi") || function.equals("add_on_navi_status_change_listener")) {
            if(result.equals("true") || result.equals("1"))state.active(true,now);
            else if(result.equals("false") || result.equals("0"))state.active(false,now);
        } else if(result.startsWith("{")) {
            JSONObject value=new JSONObject(result);
            if(function.equals("get_remain_info") || function.equals("add_on_remain_info_change_listener"))
                state.remain(value.optInt("remainDistance",-1),value.optInt("remainTime",-1),now);
            else if(function.equals("add_on_turn_info_change_listener"))
                state.turn(value.optInt("turnKind",-1),value.optInt("distanceToNextTurn",-1),value.optString("roadName",""),value.optString("nextRoadName",""),now);
        }
        publish();
    }
    private void publish() {
        Bundle b=new Bundle();b.putLong("sampled",state.sample(SystemClock.uptimeMillis()));b.putBoolean("active",state.active);
        b.putInt("turn",state.turn);b.putInt("remaining",state.remaining);b.putInt("seconds",state.seconds);b.putInt("distance",state.distance);
        b.putString("current",state.current);b.putString("next",state.next);latest=b;
    }
    private void disconnect() {
        generation++;remote=null;key=null;
        if(bound){bound=false;try{getContext().unbindService(connection);}catch(IllegalArgumentException ignored){}}
        nextBind=SystemClock.uptimeMillis()+10000;state.active(false,SystemClock.uptimeMillis());publish();
    }
    private void error(Exception e){String name=e.getClass().getSimpleName()+": "+e.getMessage();if(!name.equals(lastError))Log.w("CarPlayNavigation",name);lastError=name;}
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
