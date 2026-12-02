package com.carplaybox.navigation;
public final class BaiduRouteStateTest {
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args) {
        BaiduRouteState s=new BaiduRouteState();s.active(true,0);
        s.remain(2000,200,100);check(s.sample(100)==-1,"partial route not published");
        s.turn(7,50,"here","left",200);check(s.sample(200)==100,"oldest field owns freshness");
        s.remain(1000,100,10000);check(s.sample(10201)==-1,"remaining updates cannot revive old turn");
        s.turn(3,30,"other","right",10202);check(s.sample(10202)==10000,"fresh complete route");
        s.active(false,11000);check(!s.active && s.sample(11000)==11000 && s.current.isEmpty(),"stop clears previous route");
        s.active(true,12000);s.remain(500,60,12000);check(s.sample(12000)==-1,"new route never reuses old turn");
        s.turn(7,-1,"","",12000);check(s.sample(12000)==-1,"invalid distance never becomes zero");
        System.out.println("Baidu route callback freshness and lifecycle: PASS");
    }
}
