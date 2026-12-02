package com.carplaybox.audio;
import java.util.*;
public final class BluetoothCallsTest {
    private static void check(boolean yes,String why) { if(!yes)throw new AssertionError(why); }
    public static void main(String[] args) throws Exception {
        check("+8613800138000".equals(BluetoothCalls.number("+86 138-0013-8000")),"ordinary number");
        for(String bad:new String[]{""," ","*#06#","123;456","123,456","ATD123","12+345","１２３","12\n345","+","1"})
            check(BluetoothCalls.number(bad)==null,"unsafe dial: "+bad);
        int[] expected={4,5,1,3,2,2,5,0};
        for(int i=0;i<8;i++)check(BluetoothCalls.iapState(i)==expected[i],"state "+i);
        check(BluetoothCalls.iapState(8)==-1,"unknown not fabricated");
        BluetoothCalls.Call ringing=new BluetoothCalls.Call("uuid-a",4,false,"13800138000");
        BluetoothCalls.Call active=new BluetoothCalls.Call("uuid-b",0,true,"");
        List<BluetoothCalls.Call> calls=Arrays.asList(ringing);
        check(BluetoothCalls.allowed("answer","uuid-a",calls),"incoming answer");
        check(BluetoothCalls.allowed("reject","uuid-a",calls),"incoming reject");
        check(!BluetoothCalls.allowed("hangup","uuid-a",calls),"ringing is reject");
        check(!BluetoothCalls.allowed("answer","uuid-stale",calls),"stale target");
        check(!BluetoothCalls.allowed("answer","uuid-a",Arrays.asList(ringing,active)),"do not disrupt second call");
        check(BluetoothCalls.allowed("hangup","uuid-b",Arrays.asList(active)),"active hangup");
        check(!BluetoothCalls.allowed("reject","uuid-b",Arrays.asList(active)),"active not reject");
        check(!BluetoothCalls.allowed("hangup","uuid-b",Collections.emptyList()),"disconnect clears target");
        check(!BluetoothCalls.allowed("hangup","uuid-b",Arrays.asList(active,active)),"duplicate ID rejected");
        check(!BluetoothCalls.allowed("answer","uuid-a",Arrays.asList(new BluetoothCalls.Call("uuid-a",5,false,""))),"waiting unsupported");
        BluetoothCalls.Call real=new BluetoothCalls.Call("01234567-89ab-cdef-0123-456789abcdef",0,false,"123");
        byte[] encoded=BluetoothCalls.encode(Arrays.asList(real),1000);
        check(encoded.length==55 && encoded[49]==4 && encoded[50]==1 && encoded[51]==3,"snapshot layout/state");
        check(BluetoothCalls.encode(Collections.emptyList(),1000).length==13,"valid empty calls");
        boolean rejected=false;
        try { BluetoothCalls.encode(Arrays.asList(real,real),1000); }catch(java.io.IOException expectedFailure) { rejected=true; }
        check(rejected,"duplicate UUID rejected");rejected=false;
        try { BluetoothCalls.encode(Arrays.asList(active),1000); }catch(java.io.IOException expectedFailure) { rejected=true; }
        check(rejected,"malformed UUID rejected");
        BluetoothCalls.Reconnect retry=new BluetoothCalls.Reconnect();
        check(!retry.due(false,0,0),"disabled reconnect");
        for(int i=0;i<3;i++) {
            long at=new long[]{0,5000,15000}[i];
            check(retry.due(true,0,at),"bounded retry "+i);
            retry.observe(1,at+10);
            retry.observe(0,at+500);
            check(!retry.due(true,0,at+501),"no immediate retry");
        }
        check(retry.paused(),"three fast rejections pause");
        check(!retry.due(true,0,3600000),"pause does not expire into reconnect storm");
        BluetoothCalls.Reconnect restored=new BluetoothCalls.Reconnect(true);
        check(!restored.due(true,0,0),"saved pause survives restart");
        restored.reset();
        check(restored.due(true,0,0),"explicit connect can resume");
        restored.observe(1,10);restored.observe(2,500);restored.observe(0,1000);
        check(!restored.due(true,0,1001),"brief connection preserves backoff");
        check(restored.due(true,0,5000),"second brief attempt");
        restored.observe(1,5010);restored.observe(2,5500);restored.observe(0,6000);
        check(restored.due(true,0,15000),"third brief attempt");
        restored.observe(1,15010);restored.observe(2,15500);restored.observe(0,16000);
        check(restored.paused(),"brief HFP connection cannot reset rejection counter");
        // A phone may initiate a connection after its telephone profile is enabled again.
        restored.observe(2,20000);restored.observe(2,50000);
        check(!restored.paused(),"stable inbound connection recovers pause");
        restored.observe(0,51000);
        check(restored.due(true,0,51000),"stable success resets retry delay");
        BluetoothCalls.Reconnect range=new BluetoothCalls.Reconnect();
        for(int i=0;i<8;i++) {
            long at=i*70000;
            check(range.due(true,0,at),"out-of-range retry");
            range.observe(1,at+10);range.observe(0,at+20000);
        }
        check(!range.paused(),"slow radio timeouts do not imply remote refusal");
        BluetoothCalls.Reconnect unqueued=new BluetoothCalls.Reconnect();
        for(long at:new long[]{0,5000,15000}) {
            check(unqueued.due(true,0,at),"request rejected by framework");
            unqueued.failed(at);
        }
        check(unqueued.paused(),"unqueued requests also stop repeating");
        unqueued.reset();check(!unqueued.paused(),"device selection clears old failure state");
        BluetoothCalls.Reconnect pending=new BluetoothCalls.Reconnect();
        check(pending.due(true,0,0),"queued initial request");
        check(!pending.due(true,0,5000),"do not overlap an unobserved queued request");
        check(pending.due(true,0,60000),"lost state callback eventually retries");
        System.out.println("Bluetooth call validation/state/target tests: PASS");
    }
}
