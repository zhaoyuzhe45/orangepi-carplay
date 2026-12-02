package com.carplaybox.bt;

import android.content.Context;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;

/** Runs on the Oreo sink handler. One decision per uninterrupted remote stream. */
public final class PhoneStreamGate implements Runnable {
    public interface Sink {boolean takeFocus();}
    private final Context context;
    private final Handler handler;
    private final Sink sink;
    private boolean active;
    private long start;
    public PhoneStreamGate(Context c,Handler h,Sink s){context=c;handler=h;sink=s;}
    public void start(){if(active)return;active=true;start=SystemClock.elapsedRealtime();run();}
    public void stop(){handler.removeCallbacks(this);active=false;}
    private boolean idle(){
        if(context.getSystemService(AudioManager.class).isMusicActive())return false;
        try{
            for(MediaController c:context.getSystemService(MediaSessionManager.class).getActiveSessions(null)){
                if("com.android.bluetooth".equals(c.getPackageName()))continue;
                PlaybackState p=c.getPlaybackState();if(p==null)continue;
                switch(p.getState()){case 3:case 4:case 5:case 6:case 8:return false;}
            }
            return true;
        }catch(RuntimeException unavailable){return false;}
    }
    @Override public void run(){
        if(!active)return;
        // Keep the stream pending while a local player owns the output. Neither
        // AVRCP PLAY, a dial tone nor a progressing remote track can interrupt it.
        if(SystemClock.elapsedRealtime()-start>=650 && idle() && sink.takeFocus())return;
        handler.postDelayed(this,650);
    }
    private static boolean hasText(String text){
        if(text==null)return false;
        String t=text.trim();return !t.isEmpty() && !"Not Provided".equalsIgnoreCase(t) && !"Unavailable".equalsIgnoreCase(t);
    }
    /** The Audi launcher's null metadata path skips cover lookup; fake tracks must not enter it. */
    public static MediaMetadata realTrack(MediaMetadata m){
        if(m==null)return null;
        for(String key:new String[]{MediaMetadata.METADATA_KEY_TITLE,MediaMetadata.METADATA_KEY_ARTIST,
                MediaMetadata.METADATA_KEY_ALBUM,MediaMetadata.METADATA_KEY_DISPLAY_TITLE})
            if(hasText(m.getString(key)))return m;
        if(m.getLong(MediaMetadata.METADATA_KEY_DURATION)>0 || m.getBitmap(MediaMetadata.METADATA_KEY_ART)!=null ||
            m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)!=null || m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)!=null)return m;
        return null;
    }
}
