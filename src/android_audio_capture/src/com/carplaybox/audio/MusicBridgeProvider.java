package com.carplaybox.audio;
import android.content.*;
import android.database.Cursor;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.*;

/** Shares only the Bluetooth controller token with our signed player UI. */
public final class MusicBridgeProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public Bundle call(String method,String arg,Bundle extras) {
        getContext().enforceCallingOrSelfPermission("com.carplaybox.audio.permission.PHONE_BRIDGE","Private music bridge");
        if("start".equals(method)){new Handler(Looper.getMainLooper()).post(()->CarPlayServices.start(getContext()));return new Bundle();}
        if("activate".equals(method) || "deactivate".equals(method)){
            BluetoothMusicBridge b=BluetoothMusicBridge.current();Bundle out=new Bundle();
            boolean ready=b!=null && b.selectMedia("activate".equals(method));if(b==null)new Handler(Looper.getMainLooper()).post(()->CarPlayServices.start(getContext()));
            out.putBoolean("ready",ready);return out;
        }
        if(!"state".equals(method))throw new IllegalArgumentException("Unknown music request");
        Bundle out=new Bundle();BluetoothMusicBridge b=BluetoothMusicBridge.current();
        if(b!=null){out.putBoolean("enabled",b.isEnabled());out.putBoolean("hasPhone",b.hasPhone());out.putInt("linkState",b.linkState());out.putBoolean("connected",b.isConnected());out.putString("phone",b.phoneName());
            out.putBoolean("playing",b.isPlaying());out.putBoolean("streamOnly",b.isStreamOnly());
            MediaController controller=b.controller();if(controller!=null)out.putParcelable("token",controller.getSessionToken());}
        return out;
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
