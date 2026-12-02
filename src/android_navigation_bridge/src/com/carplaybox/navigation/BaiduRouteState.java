package com.carplaybox.navigation;

/** Aggregates independent LBS callbacks without refreshing old fields when polled. */
final class BaiduRouteState {
    boolean active;
    long stoppedAt=-1,remainAt=-1,turnAt=-1;
    int remaining=-1,seconds=-1,distance=-1,turn=-1;
    String current="",next="";
    void active(boolean value,long now) {
        active=value;
        if(!value){stoppedAt=now;remainAt=turnAt=-1;remaining=seconds=distance=turn=-1;current=next="";}
    }
    void remain(int meters,int duration,long now) {
        if(meters<0 || meters>100000000 || duration<0 || duration>604800)return;
        remaining=meters;seconds=duration;remainAt=now;
    }
    void turn(int kind,int meters,String road,String nextRoad,long now) {
        if(meters<0 || meters>100000000)return;
        turn=kind;distance=meters;current=clean(road);next=clean(nextRoad);turnAt=now;
    }
    long sample(long now) {
        if(!active)return stoppedAt;
        long oldest=Math.min(remainAt,turnAt);
        return oldest>=0 && now>=Math.max(remainAt,turnAt) && now-oldest<=10000?oldest:-1;
    }
    private static String clean(String text){return text==null?"":text.substring(0,Math.min(512,text.length()));}
}
