package com.carplaybox.audio;

/** Playback, rather than pairing/connection, owns music priority. Android PlaybackState values. */
final class BluetoothMusicPolicy {
    private boolean playing;
    boolean playing(){return playing;}
    boolean update(boolean connected,int state,long now) {
        return update(connected,state,null,now);
    }
    boolean update(boolean connected,int state,Boolean streaming,long now) {
        boolean next=connected && (streaming!=null?streaming:(state==3 || state==4 || state==5));
        boolean started=next && !playing;playing=next;return started;
    }
    static boolean shouldPause(String pkg,int state) {
        if(state!=3 && state!=4 && state!=5)return false;
        return !"com.android.bluetooth".equals(pkg) && !"com.carplaybox.audio".equals(pkg) &&
            !"cn.audi.knobmap.amap1".equals(pkg) && !"com.autonavi.amapauto".equals(pkg) &&
            !"com.baidu.naviauto".equals(pkg) && !"com.baidu.BaiduMap.auto".equals(pkg) &&
            !"com.tencent.wecarnavi".equals(pkg);
    }
}
