package com.carplaybox.musicprobe;

import android.bluetooth.*;
import android.app.Instrumentation;
import android.os.*;
import java.util.concurrent.*;

/** Read-only instrumentation. The streaming argument asserts observed phone playback. */
public final class BluetoothMusicStreamProbe extends Instrumentation {
    private String expected;
    @Override public void onCreate(Bundle args){super.onCreate(args);expected=args.getString("streaming");start();}
    @Override public void onStart() {
        BluetoothAdapter adapter=BluetoothAdapter.getDefaultAdapter();
        Bundle result=new Bundle();CountDownLatch done=new CountDownLatch(1);
        runOnMainSync(()->adapter.getProfileProxy(getTargetContext(),new BluetoothProfile.ServiceListener(){
            @Override public void onServiceConnected(int id,BluetoothProfile profile){
                try {
                    if(profile.getConnectedDevices().isEmpty())throw new AssertionError("No A2DP phone connected");
                    BluetoothDevice device=profile.getConnectedDevices().get(0);
                    boolean streaming=(Boolean)profile.getClass().getMethod("isA2dpPlaying",BluetoothDevice.class).invoke(profile,device);
                    result.putBoolean("streaming",streaming);
                    Bundle bridge=getTargetContext().getContentResolver().call(android.net.Uri.parse("content://com.carplaybox.audio.music"),"state",null,null);
                    result.putBoolean("bridgePlaying",bridge!=null && bridge.getBoolean("playing"));
                    result.putBoolean("streamOnly",bridge!=null && bridge.getBoolean("streamOnly"));
                    android.media.session.MediaSession.Token token=bridge==null?null:bridge.getParcelable("token");
                    if(token!=null)result.putString("avrcp",String.valueOf(new android.media.session.MediaController(getTargetContext(),token).getPlaybackState()));
                    if(expected!=null && streaming!=Boolean.parseBoolean(expected))throw new AssertionError("A2DP stream state disagrees with expected phone playback");
                }catch(Throwable t){result.putString("error",t.toString());}
                finally{adapter.closeProfileProxy(id,profile);done.countDown();}
            }
            @Override public void onServiceDisconnected(int id){}
        },11));
        try{if(!done.await(8,TimeUnit.SECONDS))result.putString("error","Profile timeout");}
        catch(InterruptedException e){result.putString("error","Interrupted");}
        finish(result.containsKey("error")?-1:0,result);
    }
}
