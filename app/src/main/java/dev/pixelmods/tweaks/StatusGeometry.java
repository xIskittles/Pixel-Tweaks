package dev.pixelmods.tweaks;

final class StatusGeometry {
    static int gap(int available,int ink,int count,float density) {
        if(count<=0) return 0;
        return Math.min(Math.round(6.3f*density),Math.max(0,(available-ink)/count));
    }
}
