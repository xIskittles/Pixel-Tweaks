package dev.pixelmods.tweaks;

import java.util.ArrayList;

/** Keep SystemUI order inside each priority, separate profiles and count children only. */
final class NoticeGroups {
    static final class Item {
        final String pkg, label;
        final int user;
        int count;
        boolean fresh;
        Item(String pkg,int user,String label){
            this.pkg=pkg;
            this.user=user;
            this.label=label;
        }
    }

    private final ArrayList<Item> items=new ArrayList<>();
    private int size;

    void clear(){ size=0; }
    int size(){ return size; }
    int lines(){ return Math.min(3,size); }
    int overflow(){ return size>3 ? size-2 : 0; }

    Item add(String pkg,int user,String label,int count,boolean fresh){
        for(int i=0;i<size;i++){
            Item item=items.get(i);
            if(item.user==user && item.pkg.equals(pkg)){
                item.count+=count;
                item.fresh|=fresh;
                return item;
            }
        }
        if(size==items.size()) items.add(null);
        Item item=items.get(size);
        if(item==null || item.user!=user || !item.pkg.equals(pkg) || !item.label.equals(label)){
            item=new Item(pkg,user,label);
            items.set(size,item);
        }
        size++;
        item.count=count;
        item.fresh=fresh;
        return item;
    }

    Item at(int index){
        for(int pass=0;pass<2;pass++) for(int i=0;i<size;i++){
            Item item=items.get(i);
            if(item.fresh==(pass==0) && index--==0) return item;
        }
        return null;
    }

    static String badge(int count) {
        return count<=1 ? "" : count>99 ? "99+" : String.valueOf(count);
    }

    static String more(int n){
        int unit=n%10, pair=n%100;
        String suffix=pair>=11 && pair<=14 ? "приложений" :
                unit==1 ? "приложение" : unit>=2 && unit<=4 ? "приложения" : "приложений";
        return "Ещё "+n+" "+suffix;
    }
}
