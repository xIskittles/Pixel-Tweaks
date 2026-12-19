package dev.pixelmods.tweaks;

import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import de.robv.android.xposed.*;
import static de.robv.android.xposed.XposedHelpers.*;

final class StatusSpacing implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private static final String PHONE="com.android.systemui.statusbar.phone.";
    private static final String TRACE="PixelSpacing";
    private final ViewGroup group;
    private final boolean carrierGroup;
    private final WeakHashMap<View,Ink> cache=new WeakHashMap<>();
    private final ArrayList<View> row=new ArrayList<>();
    private final float dp;
    private final RectF rect=new RectF();
    private TextView clock;
    private boolean failed,stacked;
    private final WeakHashMap<TextView,Name> names=new WeakHashMap<>();
    private static class Name {
        final float size;
        String text;
        float width;
        Name(TextView label) {size=label.getTextSize();}
        float measure(TextView label){
            if(!TextUtils.equals(text,label.getText())){
                text=label.getText().toString();
                width=android.text.Layout.getDesiredWidth(label.getText(),label.getPaint())*size/
                        Math.max(1f,label.getTextSize());
            }
            return width;
        }
    }
    private int clockWidth;
    private float clockSize;
    private int digits;
    private static class Ink {
        int left,right,width,height,key;
        boolean measured;
        long retryAt;
        int attempts;
    }

    static void install(ClassLoader cl) {
        String[] classes={PHONE+"StatusIconContainer",
                "com.android.systemui.shade.carrier.ShadeCarrierGroup"};
        for(int i=0;i<classes.length;i++){
            boolean carriers=i==1;
            Class<?> type=findClassIfExists(classes[i],cl);
            if(type==null) continue;
            XposedBridge.hookAllConstructors(type,new XC_MethodHook(){
                @Override protected void afterHookedMethod(MethodHookParam p){
                    ViewGroup g=(ViewGroup)p.thisObject;
                    if(getAdditionalInstanceField(g,TRACE)==null)
                        setAdditionalInstanceField(g,TRACE,new StatusSpacing(g,carriers));
                }
            });
        }
    }

    private StatusSpacing(ViewGroup v,boolean carriers){
        group=v;
        carrierGroup=carriers;
        dp=v.getResources().getDisplayMetrics().density;
        v.addOnAttachStateChangeListener(this);
    }

    @Override public void onViewAttachedToWindow(View v){
        v.getViewTreeObserver().addOnPreDrawListener(this);
    }
    @Override public void onViewDetachedFromWindow(View v){
        if(v.getViewTreeObserver().isAlive()) v.getViewTreeObserver().removeOnPreDrawListener(this);
        row.clear();
        cache.clear();
        clock=null;
    }

    @Override public boolean onPreDraw(){
        if(failed || !group.isShown() || group.getWidth()==0 || group.getAlpha()==0) return true;
        try {
            if(carrierGroup) carriers();
            else icons();
        } catch(Throwable t) {
            failed=true;
            android.util.Log.w(TRACE,"Keep platform spacing",t);
        }
        return true;
    }

    // Cache the nontransparent columns of the rendered glyph, including its native padding.
    private Ink measure(View v,boolean dot){
        Ink m=cache.get(v);
        if(m==null) {m=new Ink();cache.put(v,m);}
        int w=v.getWidth(),h=v.getHeight();
        if(dot){
            int radius=Math.round(2*dp);
            m.left=w/2-radius;
            m.right=w/2+radius;
            m.measured=false;
            return m;
        }
        int key=contentKey(v);
        long now=android.os.SystemClock.uptimeMillis();
        boolean same=m.measured && m.width==w && m.height==h && m.key==key;
        if(same && now<m.retryAt) return m;
        if(!same) {
            m.attempts=0;
            m.key=key;m.width=w;m.height=h;
            m.left=0;m.right=w;m.measured=true;
        }
        // A newly visible icon can still be drawing its overflow dot or a partial signal.
        // Confirm its bounds after the icon animation and after the shade settles.
        m.attempts++;
        long delay=m.attempts==1?280:700;
        m.retryAt=m.attempts<3?now+delay:Long.MAX_VALUE;
        if(m.attempts<3) group.postInvalidateDelayed(delay+16);
        if(w<1 || h<1 || w>512 || h>256) return m;
        Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try {
            v.draw(new Canvas(bmp));
            int[] pixels=new int[w*h];
            bmp.getPixels(pixels,0,w,0,0,w,h);
            int l=w,r=0;
            for(int i=0;i<pixels.length;i++) if((pixels[i]>>>24)>=12){
                int x=i%w;
                l=Math.min(l,x);r=Math.max(r,x+1);
            }
            if(r>l && (r-l>4.5f*dp || m.attempts>=3)){
                m.left=l;
                m.right=r;
            }
        } catch(RuntimeException ignored) {
            // Hardware-only icons keep their layout bounds.
        } finally {bmp.recycle();}

        return m;
    }

    private static int contentKey(View v) {
        if(v.getVisibility()!=View.VISIBLE) return 0;
        if(v instanceof ImageView image) {
            android.graphics.drawable.Drawable d=image.getDrawable();
            return d==null?0:31*System.identityHashCode(d)+d.getLevel();
        }
        int key=v.getWidth();
        if(v instanceof ViewGroup g)
            for(int i=0;i<g.getChildCount();i++) key=31*key+contentKey(g.getChildAt(i));
        return key;
    }

    private void icons(){
        if(group.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL) return;
        row.clear();
        int total=0;
        for(int i=0;i<group.getChildCount();i++){
            View v=group.getChildAt(i);
            if(v.getVisibility()!=View.VISIBLE || v.getWidth()==0 || v.getAlpha()<.01f) {
                cache.remove(v);
                continue;
            }
            int state=(int)callMethod(v,"getVisibleState");
            if(state!=0 && state!=1) {
                cache.remove(v);
                if(v.getLeft()!=0) v.offsetLeftAndRight(-v.getLeft());
                continue;
            }
            if(Math.abs(v.getScaleX()-1)>.01f) {
                cache.remove(v);
                return;
            }
            if (state==0 && v instanceof ImageView && v.getClass().getName().endsWith("StatusBarIconView")
                    && getFloatField(v,"mIconAppearAmount")<.999f) {
                cache.remove(v);
                // Don't retain the width of a shrinking dot as the final icon width.

                return;
            }
            Ink m=measure(v,state==1);
            total+=m.right-m.left;
            int pos=row.size();
            while(pos>0 && row.get(pos-1).getTranslationX()>v.getTranslationX()) pos--;
            row.add(pos,v);
        }
        int count=row.size();
        if(count==0) return;
        // Include the overflow dot in the same row. The battery starts at the right boundary.
        int gap=StatusGeometry.gap(group.getWidth(),total,count,dp);
        int edge=group.getWidth()-gap;
        for(int i=0;i<count;i++){
            View v=row.get(count-1-i);
            Ink m=cache.get(v);
            int target=edge-m.right;
            int delta=target-Math.round(v.getX());
            if(delta!=0) v.offsetLeftAndRight(delta);
            edge-=m.right-m.left+gap;
        }
    }

    private int id(String name){
        return group.getResources().getIdentifier(name,"id","com.android.systemui");
    }
    private static TextView label(View v){
        if(v.getVisibility()!=View.VISIBLE) return null;
        if(v instanceof TextView text && !TextUtils.isEmpty(text.getText())) return text;
        if(v instanceof ViewGroup g)
            for(int i=0;i<g.getChildCount();i++){
                TextView t=label(g.getChildAt(i));
                if(t!=null) return t;
            }
        return null;
    }

    private void carriers(){
        if(!(group.getParent() instanceof ViewGroup parent) || group.getHeight()<30*dp) return;
        if(clock==null) clock=parent.findViewById(id("clock"));
        if(clock==null || !clock.isShown()) return;
        if(clockSize!=clock.getTextSize() || digits!=clock.length()){
            clockSize=clock.getTextSize();digits=clock.length();
            clockWidth=(int)Math.ceil(Math.max(clock.getPaint().measureText(clock.getText().toString()),
                    clock.getPaint().measureText(digits>=8?"88:88:88":digits>=6?"8:88:88":"88:88")));

        }
        // MotionLayout scales the seconds along with the rest of the clock.
        rect.set(0,0,Math.max(clockWidth,clock.getWidth()),clock.getHeight());
        clock.getMatrix().mapRect(rect);
        int available=Math.round(group.getX()+group.getWidth()-clock.getLeft()-rect.right-12*dp);
        if(available<32*dp) return;
        row.clear();
        int needed=0;
        for(int i=0;i<group.getChildCount();i++){
            View child=group.getChildAt(i);
            if(child.getVisibility()!=View.VISIBLE) continue;
            TextView t=label(child);
            if(t!=null){
                Name name=names.computeIfAbsent(t,Name::new);
                int extra=Math.max(0,child.getWidth()-t.getWidth());
                float width=name.measure(t);
                needed+=Math.ceil(width)+extra;
                int cap=Math.max(1,available-extra);
                if(t.getMaxWidth()!=cap && (width>t.getMaxWidth() || width>cap)) t.setMaxWidth(cap);
                float size=name.size*Math.max(.78f,Math.min(1f,(cap-3)/Math.max(1f,width)));
                if(Math.abs(t.getTextSize()-size)>.25f)
                    t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);
                row.add(child);
            } else if(!(child instanceof ViewGroup)) needed+=child.getMeasuredWidth();
        }
        boolean two=row.size()==2 && needed+Math.round(3*dp)>available;
        if(!two && stacked){
            stacked=false;
            group.requestLayout();
            return;
        }
        if(row.isEmpty() || (!two && needed<=available)) return;
        stacked=two;
        int height=two?group.getHeight()/2:group.getHeight();
        int max=two?available:available/row.size();
        int end=group.getWidth();
        for(int i=0;i<row.size();i++){
            View child=row.get(i);
            TextView t=label(child);
            if(t.getEllipsize()!=TextUtils.TruncateAt.END) t.setEllipsize(TextUtils.TruncateAt.END);
            child.measure(View.MeasureSpec.makeMeasureSpec(max,View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
            int w=Math.min(child.getMeasuredWidth(),max);
            int y=two?i*height:0;
            child.layout(end-w,y,end,y+height);
            if(!two) end-=w;
        }
        for(int i=0;i<group.getChildCount();i++){
            View v=group.getChildAt(i);
            if(v.getVisibility()==View.VISIBLE && !(v instanceof ViewGroup) && !(v instanceof TextView))
                v.layout(0,0,0,0);
        }
    }
}
