package com.carplaybox.audio;

import java.io.*;

public final class BluetoothGainSessionTest {
    static int find(String rows)throws Exception{return BluetoothGainSession.find(new BufferedReader(new StringReader(rows)),5194);}
    static String row(int pid,int id,String state,String mask,int stream){return "  1 "+state+" "+pid+" "+id+" A 0x001 00000001 "+mask+" 44100 "+stream+" 0 0 0\n";}
    public static void main(String[] args)throws Exception{
        String bt=row(5194,65,"yes","00000003",3);
        String others=row(8912,81,"yes","00000003",3)+row(5194,89,"yes","00000001",0)+row(5194,97,"no","00000003",3)+"12-04 AT::remove (...) "+bt;
        if(find(others+bt)!=65 || find(others)!=0 || find(bt+row(5194,105,"yes","00000003",3))!=0 || find(row(5194,0,"yes","00000003",3))!=0)throw new AssertionError("gain must target one active Bluetooth stereo music session only");
        System.out.println("Bluetooth gain session isolation: PASS");
    }
}
