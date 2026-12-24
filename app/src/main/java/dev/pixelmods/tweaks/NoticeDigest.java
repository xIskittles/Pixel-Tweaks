package dev.pixelmods.tweaks;

import android.app.Notification;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.service.notification.StatusBarNotification;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.WeakHashMap;
import static de.robv.android.xposed.XposedHelpers.*;
import static dev.pixelmods.tweaks.LockGeometry.clamp;

/** One summary per app. Never read notification extras, titles or message content. */
final class NoticeDigest extends Drawable {
    private final NoticeGroups all=new NoticeGroups(), compact=new NoticeGroups();
    private final IdentityHashMap<NoticeGroups.Item,StatusBarNotification> sources=new IdentityHashMap<>();
    private final WeakHashMap<StatusBarNotification,Drawable> icons=new WeakHashMap<>();
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect=new RectF();
    private View host;
    private float dp,doze,x,y,room,alpha;
    private int surface=0xff252729, signature;
    private int cards;
    private boolean valid;

    NoticeDigest(){
        text.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
    }

    void begin(){
        all.clear();
        compact.clear();
        sources.clear();
        cards=0;
        valid=true;
    }

    void add(View row,boolean inShelf){
        try {
            Object adapter=getObjectField(row,"mEntryAdapter");
            Object entry=getObjectField(adapter,"entry");
            StatusBarNotification sbn=(StatusBarNotification)getObjectField(entry,"mSbn");
            String name=(String)getObjectField(row,"mAppName");
            if(sbn==null || name==null || name.isBlank() ||
                    sbn.getNotification().visibility==Notification.VISIBILITY_SECRET){
                valid=false;
                return;
            }
            int count=1;
            boolean fresh=!ViewedNotice.seen(row);
            if((sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY)!=0){
                Object children=callMethod(entry,"getAttachedNotifChildren");
                if(children instanceof List<?> list && !list.isEmpty()){
                    count=list.size();
                    for(Object child:list) if(!ViewedNotice.seenEntry(child)) fresh=true;
                }
            }
            int user=sbn.getUid();
            String pkg=sbn.getPackageName();
            sources.put(all.add(pkg,user,name,count,fresh),sbn);
            if(fresh && cards<2 && compact.size()==0) cards++;
            if(inShelf) sources.put(compact.add(pkg,user,name,count,fresh),sbn);
        } catch(RuntimeException | LinkageError unavailable){ valid=false; }
    }

    boolean ready(){return valid && all.size()>0;}
    int lines(){return all.lines();}
    int cards(){return cards;}
    float height(float density){return (12+34*lines())*density;}
    void surface(int color){surface=color;}

    private Drawable icon(StatusBarNotification sbn){
        if(!icons.containsKey(sbn)){
            Drawable d=null;
            try {
                Icon small=sbn.getNotification().getSmallIcon();
                if("uz.unnarsx.cherrygram".equals(sbn.getPackageName())) d=new TelegramNotice(host);
                else if(small!=null && small.getType()==Icon.TYPE_RESOURCE){
                    d=small.loadDrawable(host.getContext());
                    if(d!=null) d.mutate().setTint(0xfff0f3f2);
                }
            } catch(RuntimeException | LinkageError ignored){}
            icons.put(sbn,d);
        }
        return icons.get(sbn);
    }

    void clear(){
        if(host!=null) host.getOverlay().remove(this);
        host=null;
        signature=0;
        sources.clear();
    }

    void show(View root,float density,float center,float top,float bottom,float fraction,float opacity){
        if(!ready() || opacity<=0 || bottom-top<28*density ||
                (compact.size()==0 && fraction<=.35f)){clear();return;}
        if(host!=root){
            if(host!=null) host.getOverlay().remove(this);
            host=root;
            host.getOverlay().add(this);
        }
        int key=surface;
        for(var item:sources.keySet()){
            key=31*key+System.identityHashCode(item);
            key=31*key+System.identityHashCode(sources.get(item));
            key=31*key+item.count*2+(item.fresh?1:0);
        }
        setBounds(0,0,root.getWidth(),root.getHeight());
        if(key==signature && x==center && y==top && room==bottom-top &&
                doze==fraction && alpha==opacity && dp==density) return;
        signature=key;
        x=center; y=top; room=bottom-top; doze=fraction; alpha=opacity; dp=density;
        invalidateSelf();
    }

    private float width(NoticeGroups groups){
        float width=0;
        for(int i=0;i<groups.lines();i++){
            NoticeGroups.Item item=groups.at(i);
            float content=groups.overflow()>0 && i==2 ? text.measureText(NoticeGroups.more(groups.overflow()))+40*dp
                    : text.measureText(item.label)+(item.count>1?96:64)*dp;
            width=Math.max(width,content);
        }
        return Math.min(getBounds().width()-48*dp,clamp(width,groups.lines()==1?118*dp:168*dp,246*dp));
    }

    @Override public void draw(Canvas canvas){
        if(host==null || dp<=0) return;
        float t=clamp((doze-.35f)/.5f,0,1);
        t=t*t*(3-2*t);
        int n=compact.lines(), m=all.lines();
        float lines=n==0 ? m : n+(m-n)*t;
        text.setTextSize(14*dp);
        float width=n==0 ? width(all) : width(compact)*(1-t)+width(all)*t;
        float h=Math.min(room,(12+34*lines)*dp);
        if(h<=0 || width<=0) return;
        float a=alpha*(n==0?t:1);
        float r=Math.min(h/2,22*dp);
        rect.set(x-width/2,y,x+width/2,y+h);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(Color.rgb(Math.round(Color.red(surface)*(1-doze)),Math.round(Color.green(surface)*(1-doze)),
                Math.round(Color.blue(surface)*(1-doze))));
        fill.setAlpha(Math.round(a*235));
        canvas.drawRoundRect(rect,r,r,fill);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(.8f*dp);
        fill.setColor(Color.WHITE);
        fill.setAlpha(Math.round(a*(28+34*doze)));
        canvas.drawRoundRect(rect,r,r,fill);
        if(t<1 && n>0) rows(canvas,compact,a*(1-t));
        if(t>0) rows(canvas,all,a*(n==0?1:t));
    }

    private void rows(Canvas canvas,NoticeGroups groups,float opacity){
        int count=groups.lines();
        float pitch=(rect.height()-8*dp)/count;
        float unit=Math.min(dp,pitch/29);
        text.setTextSize(14*unit);
        for(int i=0;i<count;i++){
            boolean more=i==2 && groups.overflow()>0;
            NoticeGroups.Item item=groups.at(i);
            float cy=rect.top+4*dp+(i+.5f)*pitch;
            float baseline=cy-(text.ascent()+text.descent())*.5f;
            int a=Math.round(opacity*(more?170:item.fresh?248:161));
            text.setColor(Color.WHITE);
            text.setAlpha(a);
            if(more){
                text.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(NoticeGroups.more(groups.overflow()),x,baseline,text);
                continue;
            }
            String badge=NoticeGroups.badge(item.count);
            float left=rect.left+46*dp;
            float limit=rect.width()-(badge.isEmpty()?64:96)*dp;
            CharSequence label=TextUtils.ellipsize(item.label,text,Math.max(1,limit),TextUtils.TruncateAt.END);
            if(count==1 && badge.isEmpty()) left=x+(29*dp-text.measureText(label,0,label.length()))/2;
            float cx=left-20*dp;
            Drawable d=icon(sources.get(item));
            if(d!=null){
                int half=Math.round(9*unit);
                d.setBounds(Math.round(cx)-half,Math.round(cy)-half,Math.round(cx)+half,Math.round(cy)+half);
                d.setAlpha(a);
                d.draw(canvas);
            } else {
                text.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(item.label,0,item.label.offsetByCodePoints(0,1),cx,baseline,text);
            }
            text.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(label,0,label.length(),left,baseline,text);
            text.setTextAlign(Paint.Align.RIGHT);
            if(!badge.isEmpty()) canvas.drawText(badge,rect.right-18*dp,baseline,text);
        }
    }

    public void setAlpha(int a){}
    public void setColorFilter(ColorFilter f){}
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
