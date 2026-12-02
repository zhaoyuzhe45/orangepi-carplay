package com.carplaybox.audio;

import android.bluetooth.*;
import android.content.*;
import android.media.browse.MediaBrowser;
import android.media.session.*;
import android.os.*;
import android.util.Log;
import android.media.MediaMetadata;

/** A2DP Sink/AVRCP ownership is independent of HFP and PAN. All work runs off the main thread. */
final class BluetoothMusicBridge implements AutoCloseable {
    private static final String TAG="CarPlayBluetoothMusic";
    private static final String BT="com.android.bluetooth";
    private static final String CONNECTION="android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED";
    private static final String STREAM="android.bluetooth.a2dp-sink.profile.action.PLAYING_STATE_CHANGED";
    private static final int SINK=11;
    private static volatile BluetoothMusicBridge instance;
    private static volatile boolean phonePlaying;
    private final Context context;
    private final HandlerThread thread=new HandlerThread("carplay-bluetooth-music");
    private final BluetoothMusicPolicy policy=new BluetoothMusicPolicy();
    private final SharedPreferences prefs,phonePrefs;
    private BluetoothCalls.Reconnect reconnect;
    private Handler handler;
    private BluetoothAdapter adapter;
    private BluetoothProfile profile;
    private MediaBrowser browser;
    private volatile MediaController controller;
    private volatile boolean mediaConnected;
    private volatile String phoneName="";
    private volatile boolean streamOnly;
    private String selected="";
    private long bindAt=-10000,browseAt=-10000;
    private int browserGeneration;
    private boolean requested,registered,savedPause;
    private volatile boolean running;
    static boolean playing(){return phonePlaying;}
    static BluetoothMusicBridge current(){return instance;}
    MediaController controller(){return mediaConnected?controller:null;}
    String phoneName(){return phoneName;}
    boolean isConnected(){return mediaConnected;}
    boolean isPlaying(){return mediaConnected && phonePlaying;}
    boolean isStreamOnly(){return mediaConnected && streamOnly;}
    static boolean avrcpPlaying(PlaybackState state){return state!=null && (state.getState()==3 || state.getState()==4 || state.getState()==5);}
    static String metadataText(String text){return text==null || "Not Provided".equalsIgnoreCase(text) || "Unavailable".equalsIgnoreCase(text)?"":text.trim();}
    static PlaybackState playback(MediaController c){
        PlaybackState state=c.getPlaybackState();BluetoothMusicBridge b=instance;
        if(b==null || !BT.equals(c.getPackageName()))return state;
        boolean playing=b.isPlaying(),generic=b.isStreamOnly();
        PlaybackState.Builder result=state==null?new PlaybackState.Builder():new PlaybackState.Builder(state);
        int value=playing?(avrcpPlaying(state)?state.getState():PlaybackState.STATE_PLAYING):PlaybackState.STATE_PAUSED;
        return result.setState(value,generic?PlaybackState.PLAYBACK_POSITION_UNKNOWN:state==null?0:state.getPosition(),
                playing && !generic && state!=null?state.getPlaybackSpeed():0,
                state==null?SystemClock.elapsedRealtime():state.getLastPositionUpdateTime()).build();
    }
    static MediaMetadata metadata(MediaController c){
        MediaMetadata m=c.getMetadata();BluetoothMusicBridge b=instance;
        if(b==null || !BT.equals(c.getPackageName()))return m;
        if(b.isStreamOnly())return new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,"手机音频").build();
        if(m==null)return null;
        MediaMetadata.Builder result=new MediaMetadata.Builder(m);
        for(String key:new String[]{MediaMetadata.METADATA_KEY_TITLE,MediaMetadata.METADATA_KEY_ARTIST,MediaMetadata.METADATA_KEY_ALBUM})
            result.putString(key,metadataText(m.getString(key)));
        return result.build();
    }
    BluetoothMusicBridge(Context context) {
        this.context=context.getApplicationContext();
        prefs=context.getSharedPreferences("carplay_bluetooth_music",0);
        phonePrefs=context.getSharedPreferences("carplay_bluetooth",0);
        selected=phonePrefs.getString("phone","");
        savedPause=selected.equals(prefs.getString("reconnect_phone","")) && prefs.getBoolean("reconnect_paused",false);
        reconnect=new BluetoothCalls.Reconnect(savedPause);
    }
    void start() {
        if(running)return;running=true;instance=this;thread.start();handler=new Handler(thread.getLooper());
        handler.post(()->{
            adapter=BluetoothAdapter.getDefaultAdapter();
            IntentFilter f=new IntentFilter(CONNECTION);
            f.addAction(STREAM);
            context.registerReceiver(events,f,"android.permission.BLUETOOTH",handler);registered=true;
            poll.run();
        });
    }
    private final BluetoothProfile.ServiceListener listener=new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int type,BluetoothProfile value) {
            handler.post(()->{
                if(!running){adapter.closeProfileProxy(SINK,value);return;}
                profile=value;requested=false;tick();
            });
        }
        @Override public void onServiceDisconnected(int type) {
            handler.post(()->{mediaConnected=false;setPlayback(false,0);}); // Proxy handles framework rebind.
        }
    };
    private final BroadcastReceiver events=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent event) {
            if(!running)return;
            if(STREAM.equals(event.getAction())) {
                BluetoothDevice d=event.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if(d!=null && d.getAddress().equals(selected))tick();
            }else if(CONNECTION.equals(event.getAction())) {
                BluetoothDevice d=event.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                int state=event.getIntExtra(BluetoothProfile.EXTRA_STATE,-1);
                if(d!=null && d.getAddress().equals(selected)) {
                    reconnect.observe(state,SystemClock.elapsedRealtime());savePause();
                    if(state==BluetoothProfile.STATE_DISCONNECTED)setPlayback(false,0);
                }
                tick();
            }
        }
    };
    private final MediaController.Callback mediaEvents=new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            if(state!=null)setPlayback(connected(),state.getState());
        }
        @Override public void onSessionDestroyed(){controller=null;setPlayback(false,0);}
    };
    private void setPlayback(boolean connected,int state) {
        if(!running)return;
        Boolean streaming=null;
        if(connected && profile!=null)try {
            streaming=(Boolean)profile.getClass().getMethod("isA2dpPlaying",BluetoothDevice.class).invoke(profile,adapter.getRemoteDevice(selected));
        }catch(Exception unavailable){/* Older profiles fall back to AVRCP. */}
        boolean before=phonePlaying;
        boolean started=policy.update(connected,state,streaming,SystemClock.elapsedRealtime());
        phonePlaying=policy.playing();
        streamOnly=phonePlaying && state!=3 && state!=4 && state!=5;
        if(before!=phonePlaying)Log.i(TAG,"Playback="+phonePlaying+" stream="+streaming+" avrcp="+state);
        if(!started)return;
        // The firmware sink requests focus when remote audio starts. Do not echo PLAY:
        // doing so can race a user's PAUSE or start playback again after focus loss.
        try {
            for(MediaController other:context.getSystemService(MediaSessionManager.class).getActiveSessions(null)) {
                PlaybackState s=other.getPlaybackState();
                if(s!=null && BluetoothMusicPolicy.shouldPause(other.getPackageName(),s.getState()))
                    other.getTransportControls().pause();
            }
            Log.i(TAG,"Phone music started; paused competing music sessions");
        }catch(RuntimeException e){Log.w(TAG,"Music session arbitration unavailable: "+e.getClass().getSimpleName());}
    }
    private boolean connected() {
        try{return profile!=null && !selected.isEmpty() &&
            profile.getConnectionState(adapter.getRemoteDevice(selected))==BluetoothProfile.STATE_CONNECTED;}
        catch(RuntimeException e){return false;}
    }
    private void savePause() {
        if(savedPause==reconnect.paused() && selected.equals(prefs.getString("reconnect_phone","")))return;
        savedPause=reconnect.paused();prefs.edit().putBoolean("reconnect_paused",savedPause).putString("reconnect_phone",selected).apply();
        Log.i(TAG,"Media auto-connect paused="+savedPause);
    }
    private void browse(long now) {
        if(controller!=null || now-browseAt<10000)return;
        browseAt=now;
        final int generation=++browserGeneration;
        if(browser!=null)browser.disconnect();
        browser=new MediaBrowser(context,new ComponentName(BT,
                "com.android.bluetooth.a2dpsink.mbs.A2dpMediaBrowserService"),new MediaBrowser.ConnectionCallback(){
            @Override public void onConnected() {
                if(!running || generation!=browserGeneration)return;
                controller=new MediaController(context,browser.getSessionToken());
                controller.registerCallback(mediaEvents,handler);
                policy.update(false,0,SystemClock.elapsedRealtime());
                PlaybackState state=controller.getPlaybackState();
                if(state!=null)setPlayback(connected(),state.getState());
            }
            @Override public void onConnectionSuspended(){if(generation==browserGeneration){clearController();setPlayback(false,0);}}
            @Override public void onConnectionFailed(){if(generation==browserGeneration)clearController();}
        },null);
        browser.connect();
    }
    private void clearController() {
        if(controller!=null)controller.unregisterCallback(mediaEvents);
        controller=null;
    }
    private void tick() {
        if(!running || adapter==null)return;
        try {
            if(!adapter.isEnabled()){mediaConnected=false;setPlayback(false,0);return;}
            long now=SystemClock.elapsedRealtime();
            if(profile==null) {
                if(!requested && now-bindAt>=10000){bindAt=now;requested=adapter.getProfileProxy(context,listener,SINK);}
                return;
            }
            String next=phonePrefs.getString("phone","");
            if(!selected.equals(next)) {
                setPlayback(false,0);selected=next;reconnect.reset();savePause();
            }
            // Subscribe before the phone starts streaming; the initial PLAY can be brief
            // because Oreo pauses remote playback until its local session obtains focus.
            browse(now);
            mediaConnected=connected();
            if(mediaConnected) {
                PlaybackState state=controller==null?null:controller.getPlaybackState();
                setPlayback(true,state==null?0:state.getState());
                phoneName=adapter.getRemoteDevice(selected).getName();
                for(BluetoothDevice device:profile.getConnectedDevices())if(device.getAddress().equals(selected))
                    reconnect.observe(BluetoothProfile.STATE_CONNECTED,now);
                savePause();return;
            }
            setPlayback(false,0);
            if(selected.isEmpty())return;
            BluetoothDevice device=adapter.getRemoteDevice(selected);
            if(device.getBondState()!=BluetoothDevice.BOND_BONDED)return;
            int state=profile.getConnectionState(device);
            if(reconnect.due(true,state,now)) {
                boolean queued=(Boolean)profile.getClass().getMethod("connect",BluetoothDevice.class).invoke(profile,device);
                if(!queued)reconnect.failed(now);
                Log.i(TAG,"Media reconnect queued="+queued);
            }
            savePause();
        }catch(Exception e){Log.w(TAG,"Media profile unavailable: "+e.getClass().getSimpleName());}
    }
    private final Runnable poll=new Runnable(){@Override public void run(){if(!running)return;tick();handler.postDelayed(this,500);}};
    @Override public void close() {
        if(!running)return;running=false;phonePlaying=false;mediaConnected=false;instance=null;
        handler.post(()->{
            browserGeneration++;
            handler.removeCallbacks(poll);
            if(registered)context.unregisterReceiver(events);
            if(controller!=null)controller.unregisterCallback(mediaEvents);
            if(browser!=null)browser.disconnect();
            if(adapter!=null && profile!=null)adapter.closeProfileProxy(SINK,profile);
            thread.quitSafely();
        });
    }
}
