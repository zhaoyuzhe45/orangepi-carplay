package com.carplaybox.audio;

import android.graphics.Bitmap;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Live regression: run with the music APK on the Android class path. */
public final class MusicOnlineCoverProbe {
    public static void main(String[] args) throws Exception {
        Method lookup=Class.forName("com.carplaybox.audio.MusicCoverLoader")
                .getDeclaredMethod("catalog",String.class,String.class,String.class);
        lookup.setAccessible(true);
        for(String[] track:new String[][]{{"茶花开了","王睿卓","茶花开了"},{"窗","虎二","窗"}}){
            Bitmap cover;
            try{cover=(Bitmap)lookup.invoke(null,(Object[])track);}
            catch(InvocationTargetException e){throw new AssertionError("Lookup failed for "+track[0],e.getCause());}
            if(cover==null || cover.getWidth()<64 || cover.getHeight()<64)throw new AssertionError("No album cover for "+track[0]);
            System.out.println(track[0]+": "+cover.getWidth()+"x"+cover.getHeight());
        }
    }
}
