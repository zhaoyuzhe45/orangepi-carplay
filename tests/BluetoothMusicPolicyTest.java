package com.carplaybox.audio;
public final class BluetoothMusicPolicyTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args) {
        BluetoothMusicPolicy p=new BluetoothMusicPolicy();
        check(!p.update(true,2,0),"connected but paused does not interrupt local music");
        check(p.update(true,3,100),"phone starts: pause other music once");
        check(!p.update(true,3,200),"metadata repeats do not repeatedly take focus");
        check(p.playing(),"phone has media priority while playing");
        check(!p.update(true,2,300) && !p.playing(),"pause releases priority");
        check(p.update(true,3,400),"next user playback can take focus again");
        check(!p.update(false,3,500) && !p.playing(),"disconnect ignores stale playback");
        check(!p.update(true,6,600),"buffering alone never pauses another player");
        check(BluetoothMusicPolicy.shouldPause("com.example.music",3),"music session paused");
        check(!BluetoothMusicPolicy.shouldPause("com.android.bluetooth",3),"never pause phone as competitor");
        check(!BluetoothMusicPolicy.shouldPause("com.baidu.naviauto",3),"navigation guidance is preserved");
        check(!BluetoothMusicPolicy.shouldPause("com.example.music",2),"already paused session untouched");
        check(p.update(true,1,Boolean.TRUE,700),"short video stream plays despite AVRCP stopped");
        check(!p.update(true,2,Boolean.TRUE,800) && p.playing(),"stale AVRCP pause cannot hide active stream");
        check(!p.update(true,3,Boolean.FALSE,900) && !p.playing(),"stream stop clears stale AVRCP playing");
        check(p.update(true,3,null,1000),"unavailable stream query falls back to AVRCP");
        check(!p.update(false,3,Boolean.TRUE,1100) && !p.playing(),"disconnect clears both sources");
        check(p.update(true,0,Boolean.TRUE,1200),"stream works without AVRCP player");
        System.out.println("Bluetooth music arbitration: PASS");
    }
}
