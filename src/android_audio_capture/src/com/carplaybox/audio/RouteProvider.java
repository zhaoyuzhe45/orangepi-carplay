package com.carplaybox.audio;
import android.app.ActivityManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import java.util.List;

/** Vendor adapters run off the media/control thread; CPR1 remains the common output. */
final class RouteProvider extends BroadcastReceiver implements AutoCloseable {
    private static final String AMAP="AUTONAVI_STANDARD_BROADCAST_SEND";
    private static final String TENCENT="WECARNAVIAUTO_STANDARD_BROADCAST_SEND";
    private static final String BRIDGE="com.carplaybox.navigation";
    private final Context context;
    private final RouteSnapshot snapshot=new RouteSnapshot();
    private final HandlerThread thread=new HandlerThread("carplay-route");
    private final Handler handler;
    private volatile boolean running=true;
    private String foreground="",tencentDestination="",lastError="";
    private long baiduSample=-1,tencentAt=-1;
    RouteProvider(Context context) {
        this.context=context.getApplicationContext();thread.start();handler=new Handler(thread.getLooper());
        IntentFilter f=new IntentFilter(AMAP);f.addAction(TENCENT);
        context.registerReceiver(this,f,"android.permission.ACCESS_FINE_LOCATION",handler);
        handler.post(poll);
    }
    private boolean installed(String pkg) {
        try{context.getPackageManager().getApplicationInfo(pkg,0);return true;}
        catch(PackageManager.NameNotFoundException e){return false;}
    }
    @Override public void onReceive(Context c,Intent intent) {
        if(!running || intent==null)return;
        try {
            long now=SystemClock.uptimeMillis();
            if(AMAP.equals(intent.getAction())) {
                if(intent.getIntExtra("KEY_TYPE",-1)!=10001 ||
                    (!installed("com.autonavi.amapauto") && !installed("cn.audi.knobmap.amap1")))return;
                int type=intent.getIntExtra("TYPE",-1);
                if(type==2){snapshot.stop("高德地图",now);return;}
                if(type!=0 && type!=1)return;
                snapshot.publish("高德地图",RouteSnapshot.maneuver(intent.getIntExtra("NEW_ICON",-1)),
                    intent.getIntExtra("CUR_SEG_NUM",-1),intent.getIntExtra("ROUTE_REMAIN_DIS",-1),
                    intent.getIntExtra("ROUTE_REMAIN_TIME",-1),intent.getIntExtra("SEG_REMAIN_DIS",-1),
                    intent.getStringExtra("CUR_ROAD_NAME"),intent.getStringExtra("NEXT_ROAD_NAME"),
                    intent.getStringExtra("endPOIName"),now,"高德地图".equals(foreground));
            } else if(TENCENT.equals(intent.getAction()) && installed("com.tencent.wecarnavi")) {
                int key=intent.getIntExtra("KEY_TYPE",intent.getIntExtra("KEY_TPYE",-1));
                if(key==2000) {
                    int type=intent.getIntExtra("TYPE",-1);
                    if(type==6 || type==22){tencentDestination=intent.getStringExtra("DestName");tencentAt=now;}
                    else if(type==7 || type==23){snapshot.stop("腾讯地图",now);tencentDestination="";tencentAt=-1;}
                } else if(key==2002) {
                    if(tencentAt<0 || now-tencentAt>10000)tencentDestination="";
                    tencentAt=now;
                    snapshot.publish("腾讯地图",RouteSnapshot.tencentManeuver(intent.getIntExtra("rg_on_direction",-1)),-1,
                        intent.getIntExtra("rg_on_dist_to_dest",-1),intent.getIntExtra("rg_on_time_to_dest",-1),
                        intent.getIntExtra("rg_on_distance",-1),intent.getStringExtra("rg_on_current_road_name"),
                        intent.getStringExtra("rg_on_next_road_name"),tencentDestination,now,"腾讯地图".equals(foreground));
                }
            }
        }catch(RuntimeException invalid){Log.w("CarPlayRoute","Invalid route event: "+invalid.getClass().getSimpleName());}
    }
    private final Runnable poll=new Runnable(){@Override public void run(){
        if(!running)return;
        try {
            List<ActivityManager.RunningTaskInfo> tasks=context.getSystemService(ActivityManager.class).getRunningTasks(1);
            String pkg=tasks.isEmpty() || tasks.get(0).topActivity==null?"":tasks.get(0).topActivity.getPackageName();
            foreground=pkg.equals("com.tencent.wecarnavi")?"腾讯地图":pkg.equals("com.baidu.naviauto")?"百度地图":
                (pkg.equals("com.autonavi.amapauto") || pkg.equals("cn.audi.knobmap.amap1"))?"高德地图":"";
            // Only the firmware-signed bridge is authorized to supply Baidu snapshots.
            if(context.getPackageManager().checkSignatures("android",BRIDGE)==PackageManager.SIGNATURE_MATCH) {
                Bundle b=context.getContentResolver().call(Uri.parse("content://"+BRIDGE),"snapshot",null,null);
                if(b!=null) {
                    long at=b.getLong("sampled",-1),now=SystemClock.uptimeMillis();
                    if(at>=0 && at!=baiduSample && now>=at && now-at<=10000) {
                        baiduSample=at;
                        if(!b.getBoolean("active"))snapshot.stop("百度地图",at);
                        else snapshot.publish("百度地图",RouteSnapshot.baiduManeuver(b.getInt("turn",-1)),-1,
                            b.getInt("remaining",-1),b.getInt("seconds",-1),b.getInt("distance",-1),
                            b.getString("current",""),b.getString("next",""),"",at,"百度地图".equals(foreground));
                    }
                }
            }
            lastError="";
        }catch(RuntimeException e){String error=e.getClass().getSimpleName();if(!lastError.equals(error))Log.w("CarPlayRoute","Route bridge: "+error);lastError=error;}
        handler.postDelayed(this,1000);
    }};
    byte[] read(){try{return snapshot.encode(SystemClock.uptimeMillis());}catch(java.io.IOException e){return new byte[]{1};}}
    @Override public void close(){running=false;context.unregisterReceiver(this);handler.removeCallbacksAndMessages(null);thread.quitSafely();}
}