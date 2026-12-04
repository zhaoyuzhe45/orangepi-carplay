package com.carplaybox.bt;

import com.carplaybox.audio.CoverMatch;

public final class BluetoothOutputAndCoverTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        check(!OutputPolicy.blocks(true,15,10068,1002),"virtual microphone must not block output");
        check(!OutputPolicy.blocks(true,1,1002,1002),"Bluetooth must not block itself");
        check(!OutputPolicy.blocks(false,1,10077,1002),"paused local player releases output");
        check(OutputPolicy.blocks(true,1,10077,1002),"keep local music playing during remote alerts");
        check(OutputPolicy.blocks(true,12,10087,1002),"do not interrupt navigation");
        check(OutputPolicy.blocks(true,1,-1,1002),"unknown active media still protects local playback");
        check(CoverMatch.matches(" Yellow ","Coldplay","Parachutes","Yellow","COLDPLAY","Parachutes"),"exact track match");
        check(!CoverMatch.matches("Yellow","Coldplay","","Yellow","Tribute Band","Parachutes"),"different artist");
        check(!CoverMatch.matches("Yellow","Coldplay","Live","Yellow","Coldplay","Parachutes"),"different edition");
        check(CoverMatch.matches("沈园外","阿YueYue&戾格&小田音乐社","沈园外","沈园外","阿YueYue、戾格、小田音乐社","沈园外"),"AVRCP and catalog credit separators");
        check(!CoverMatch.matches("沈园外","阿YueYue&戾格","沈园外","沈园外","阿YueYue、戾格、小田音乐社","沈园外"),"different lineup");
        check(!CoverMatch.matches("Not Provided","Unavailable","","Not Provided","Unavailable",""),"dummy metadata");
        System.out.println("Bluetooth output and cover selection: PASS");
    }
}
