package com.carplaybox.bt;

final class OutputPolicy {
    static boolean blocks(boolean active,int usage,int uid,int bluetoothUid){
        // Usage 15 is the injected microphone, never a speaker output.
        return active && uid!=bluetoothUid && usage!=15;
    }
}
