package com.carplaybox.audio;
public final class RouteSnapshotTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception {
        check(RouteSnapshot.maneuver(2)==1 && RouteSnapshot.maneuver(3)==2,"verified left/right");
        check(RouteSnapshot.maneuver(999)==255,"unknown icon omitted");
        RouteSnapshot p=new RouteSnapshot();p.update(0,2,3,1000,60,50,"road","next","dest",1000);
        byte[] a=p.encode(1500);check(a[12]==1 && a[13]==1 && a[15]==3,"active state");
        check(p.encode(11001)[12]==(byte)255,"timeout clears old maneuver");
        p.update(2,2,3,1000,60,50,"road","next","dest",12000);
        check(p.encode(12000)[12]==0,"cruise has no route");
        p.update(0,2,3,-1,60,50,"road","next","dest",13000);
        check(p.encode(13000)[12]==0,"invalid update does not overwrite known no-route");
        p.publish("百度地图",1,-1,3000,300,100,"current","left","",14000,false);
        check(p.encode(14000)[13]==1,"normalized Baidu turn");
        int first=p.encode(14000)[15]&255;
        p.publish("百度地图",1,-1,2990,299,90,"current","left","",14100,false);
        check((p.encode(14100)[15]&255)==first,"distance update keeps maneuver index");
        p.stop("高德地图",14200);
        check(p.encode(14200)[12]==1,"background cruise cannot stop another navigator");
        p.publish("腾讯地图",2,-1,2000,200,100,"t","r","dest",14300,false);
        check(p.encode(14300)[13]==1,"background source does not steal active route");
        p.publish("腾讯地图",2,-1,2000,200,100,"t","r","dest",14400,true);
        check(p.encode(14400)[13]==2,"foreground navigator can take over");
        p.stop("腾讯地图",14500);
        byte[] stopped=p.encode(14500);
        check(stopped[12]==0 && stopped[19]==0 && stopped[27]==0,"stop clears all distances");
        check(RouteSnapshot.baiduManeuver(7)==1 && RouteSnapshot.baiduManeuver(3)==2,"Baidu direction mapping");
        check(RouteSnapshot.tencentManeuver(1)==3 && RouteSnapshot.tencentManeuver(2)==1,"Tencent broadcast direction mapping");
        check(RouteSnapshot.tencentManeuver(999)==255,"unknown Tencent direction omitted");
        System.out.println("Navigation model bounds/expiry tests: PASS");
    }
}
