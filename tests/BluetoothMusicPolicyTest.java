package com.carplaybox.audio;
public final class BluetoothMusicPolicyTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args){
        BluetoothMusicPolicy p=new BluetoothMusicPolicy();
        p.update(true,3,true,false,0);check(!p.playing(),"a dial tone is not a track");
        p.update(true,3,true,false,3000);check(p.playing() && p.streamOnly(),"anonymous stream may appear without taking over");
        p.update(true,3,true,true,3100);check(p.playing() && !p.streamOnly(),"real song keeps metadata even without changing local music");
        p.update(true,3,false,true,3200);check(!p.playing(),"stale PLAY with no stream is stopped");
        p.update(false,3,null,true,3300);check(!p.playing(),"disconnect clears playback");
        BluetoothMusicPolicy.Activation a=new BluetoothMusicPolicy.Activation();
        check(!a.takePause(true,0),"startup or incoming connection cannot pause a local player");
        a.request(true,1000);check(!a.takePause(false,1100),"rejected connections leave local music alone");
        check(a.takePause(true,2500) && !a.takePause(true,2501),"successful activation pauses once only");
        a.request(true,3000);a.request(false,3100);check(!a.takePause(true,3200),"deactivation cancels pending pause");
        a.request(true,4000);check(!a.takePause(true,55000),"late reconnect cannot pause a new local song");
        BluetoothCalls.Reconnect r=new BluetoothCalls.Reconnect(true);
        check(!r.dueMedia(true,0,1000),"retained rejection must back off");
        check(!r.dueMedia(false,0,130000),"no probing when phone has no link");
        check(r.dueMedia(true,0,130001),"a previously refused media profile must recover");
        r.failed(130100);check(!r.dueMedia(true,0,145000),"one slow retry, never a burst");
        r.reset();check(r.dueMedia(true,0,145001),"manual reconnect releases refusal immediately");
        System.out.println("Bluetooth manual music selection and media reconnect: PASS");
    }
}
