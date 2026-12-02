package com.carplaybox.audio;

/** UI state only. The phone never pauses or promotes itself above an active local player. */
final class BluetoothMusicPolicy {
    // Only an explicit, recently requested route change can pause local sessions.
    static final class Activation {
        private long deadline=-1;
        void request(boolean enabled,long now){deadline=enabled?now+30000:-1;}
        boolean takePause(boolean connected,long now){
            if(deadline<0 || now>deadline){deadline=-1;return false;}
            if(!connected)return false;
            deadline=-1;return true;
        }
    }
    private boolean playing,streamOnly;
    private long streamAt=-1;
    boolean playing(){return playing;}
    boolean streamOnly(){return streamOnly;}
    void update(boolean connected,int state,Boolean streaming,boolean named,long now){
        boolean play=state==3 || state==4 || state==5;
        if(!connected || (streaming==null?!play:!streaming)){
            streamAt=-1;playing=streamOnly=false;return;
        }
        if(streamAt<0)streamAt=now;
        playing=(named && play) || now-streamAt>=2500;
        streamOnly=playing && !(named && play);
    }
}
