package com.carplaybox.audio;

import android.app.ActivityManager;
import android.content.Context;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.LoudnessEnhancer;
import android.content.pm.PackageManager;
import android.util.Log;
import java.io.*;
import java.util.List;
import java.util.concurrent.*;

/** One insert on the phone's A2DP media track. Never attach to output mix/session zero. */
final class BluetoothMusicGain {
    private static final String TAG="CarPlayBtGain", BT="com.android.bluetooth";
    private static final int TARGET_MB=602;
    private final Context context;
    private final ScheduledThreadPoolExecutor worker=new ScheduledThreadPoolExecutor(1,r->new Thread(r,"carplay-bt-gain"));
    private ScheduledFuture<?> check;
    private boolean wanted,closed;
    private int generation,session,misses;
    private LoudnessEnhancer effect;
    BluetoothMusicGain(Context context){this.context=context;worker.setRemoveOnCancelPolicy(true);worker.setKeepAliveTime(10,TimeUnit.SECONDS);worker.allowCoreThreadTimeOut(true);}
    synchronized void playing(boolean active){
        if(closed || wanted==active)return;
        wanted=active;int epoch=++generation;
        if(check!=null)check.cancel(false);
        if(active)check=worker.schedule(()->refresh(epoch),0,TimeUnit.MILLISECONDS);
        else worker.execute(this::release);
    }
    private int bluetoothPid()throws Exception{
        int uid=context.getPackageManager().getApplicationInfo(BT,0).uid;
        List<ActivityManager.RunningAppProcessInfo> processes=context.getSystemService(ActivityManager.class).getRunningAppProcesses();
        if(processes!=null)for(ActivityManager.RunningAppProcessInfo p:processes)if(p.uid==uid && BT.equals(p.processName))return p.pid;
        return 0;
    }
    private int activeSession()throws Exception{
        // Oreo's native audio service caches denied DUMP checks until it restarts.
        if(context.checkSelfPermission(android.Manifest.permission.DUMP)!=PackageManager.PERMISSION_GRANTED)throw new IOException("Audio session diagnostics permission not granted");
        int pid=bluetoothPid();if(pid<=0)throw new IOException("Bluetooth process not visible");
        // AudioPlaybackConfiguration on API 27 does not expose the native AudioTrack session ID.
        Process p=new ProcessBuilder("/system/bin/dumpsys","-t","2","media.audio_flinger").redirectErrorStream(true).start();
        try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()))){return BluetoothGainSession.find(r,pid);}
        finally{p.destroy();}
    }
    private void release(){
        if(effect!=null){
            try{if(effect.hasControl())effect.setEnabled(false);}catch(RuntimeException gone){/* Audio server restarted. */}
            finally{effect.release();effect=null;}
        }
        session=0;
    }
    private void refresh(int epoch){
        int id=0;
        try{id=activeSession();}catch(Exception e){if(misses==0)Log.w(TAG,"Cannot identify Bluetooth music session",e);}
        synchronized(this){
            if(closed || generation!=epoch || !wanted)return;
            try{
                if(session!=id || (effect!=null && (!effect.hasControl() || !effect.getEnabled())))release();
                if(id>0 && effect==null){
                    effect=new LoudnessEnhancer(id);
                    if(!effect.hasControl())throw new IllegalStateException("Gain controlled by another client");
                    effect.setTargetGain(TARGET_MB);
                    if(effect.setEnabled(true)!=AudioEffect.SUCCESS || !effect.getEnabled() || effect.getTargetGain()!=TARGET_MB)throw new IllegalStateException("Gain not applied");
                    session=id;Log.i(TAG,"Bluetooth media session="+id+" gain_mB="+TARGET_MB);
                }
            }catch(RuntimeException e){release();if(misses==0)Log.w(TAG,"Gain unavailable",e);}
            misses=effect==null?Math.min(5,misses+1):0;
            check=worker.schedule(()->refresh(epoch),effect!=null?30:(1L<<misses),TimeUnit.SECONDS);
        }
    }
    synchronized void close(){if(closed)return;closed=true;generation++;if(check!=null)check.cancel(false);worker.execute(this::release);worker.shutdown();}
}
