package dev.pixelmods.tweaks;

import android.app.BroadcastOptions;
import android.app.WallpaperManager;
import android.content.*;
import android.graphics.*;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import java.util.concurrent.atomic.AtomicBoolean;

final class WallpaperSoftener {
    static final String REQUEST="dev.pixelmods.tweaks.SOFTEN";
    static final String READY=REQUEST+".READY";
    static final String UI="com.android.systemui";
    static final String HOME="com.google.android.apps.nexuslauncher";
    static final String KEY="pixel_tweaks_home_blur";
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static final AtomicBoolean rerender = new AtomicBoolean();

    static void send(Context c,Intent i) {
        c.sendBroadcast(i,null,BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
    }

    private static volatile int lockVeil;
    private static final java.util.concurrent.Executor sampler=java.util.concurrent.Executors.newSingleThreadExecutor();

    static int lockVeil() { return lockVeil; }

    // Only read a reduced wallpaper on startup/change. Never sample the UI or
    // attach a foreground overlay over icons, widgets or notifications.
    private static int sampleVeil(WallpaperManager wm,int which) throws java.io.IOException {
        try(ParcelFileDescriptor file=wm.getWallpaperFile(which)){
            if(file==null) return 0;
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inSampleSize=32;
            Bitmap small=BitmapFactory.decodeFileDescriptor(file.getFileDescriptor(),null,opts);
            if(small==null) return 0;
            int w=small.getWidth(),h=small.getHeight();
            int[] px=new int[w*h];
            small.getPixels(px,0,w,0,0,w,h);
            return WallpaperTone.veil(WallpaperTone.amount(px,w));
        }
    }

    private static void sampleLock(Context c) {
        sampler.execute(()->{
            int color=0;
            try {
                WallpaperManager wm=WallpaperManager.getInstance(c);
                int which=wm.getWallpaperId(WallpaperManager.FLAG_LOCK)>0
                        ? WallpaperManager.FLAG_LOCK : WallpaperManager.FLAG_SYSTEM;
                color=sampleVeil(wm,which);
            } catch(Exception ignored) {}
            int result=color;
            c.getMainExecutor().execute(()->{
                lockVeil=result;
                LockGlass.wallpaperChanged();
                android.util.Log.i("PixelSoft","Lock veil "+Integer.toHexString(result));
            });
        });
    }

    static void start(Context c) {
        sampleLock(c);
        c.registerReceiver(new BroadcastReceiver(){
            public void onReceive(Context ctx,Intent i){sampleLock(c);}
        },new IntentFilter(Intent.ACTION_WALLPAPER_CHANGED),Context.RECEIVER_NOT_EXPORTED);
        c.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context ctx,Intent i) {
                if (!HOME.equals(getSentFromPackage())) return;
                rerender.set(true);
                if (!busy.compareAndSet(false,true)) return;
                rerender.set(false);
                PendingResult pending=goAsync();
                new Thread(()->{
                    try {
                        int n=Settings.Secure.getInt(c.getContentResolver(),KEY,0);
                        if (n<=0 || n>100) return;
                        WallpaperManager wm=WallpaperManager.getInstance(c);
                        int id=wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
                        if (wm.getWallpaperInfo()!=null) return;
                        if(n<10){
                            int veil=sampleVeil(wm,WallpaperManager.FLAG_SYSTEM);
                            send(c,new Intent(READY).setPackage(HOME).putExtra("value",n)
                                    .putExtra("veil",veil).putExtra("id",id));
                            return;
                        }
                        Bitmap result=render(wm,n,WallpaperManager.FLAG_SYSTEM);
                        if (result!=null && id==wm.getWallpaperId(WallpaperManager.FLAG_SYSTEM)) {
                            send(c,new Intent(READY).setPackage(HOME).putExtra("value",n)
                                    .putExtra("image",result).putExtra("id",id));
                            android.util.Log.i("PixelSoft","Processed home wallpaper at "+n);
                        }
                    } catch(Exception e) {
                        android.util.Log.w("PixelSoft","Using window blur",e);
                    } finally {
                        busy.set(false);
                        // If wallpaper or strength changed in flight, ask the launcher
                        // to retry only when its current backdrop is still waiting.
                        if(rerender.getAndSet(false)) send(c,new Intent(READY).setPackage(HOME));
                        pending.finish();
                    }
                },"HomeWallpaper").start();
            }
        },new IntentFilter(REQUEST),Context.RECEIVER_EXPORTED);
        send(c,new Intent(READY).setPackage(HOME).putExtra("restart",true));
    }

    static Bitmap render(WallpaperManager wm,int strength,int which) throws java.io.IOException {
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        try (ParcelFileDescriptor file=wm.getWallpaperFile(which)) {
            if (file==null) return null;
            BitmapFactory.decodeFileDescriptor(file.getFileDescriptor(),null,opts);
        }
        int w=opts.outWidth,h=opts.outHeight;
        if (w<=0 || h<=w || h>3L*w) return null;
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=Math.max(1,Integer.highestOneBit(w/216));
        Bitmap source;
        try (ParcelFileDescriptor file=wm.getWallpaperFile(which)) {
            if (file==null) return null;
            source=BitmapFactory.decodeFileDescriptor(file.getFileDescriptor(),null,opts);
        }
        if (source==null) return null;
        Bitmap scaled=Bitmap.createScaledBitmap(source,216,Math.round(216f*h/w),true);
        w=scaled.getWidth();
        h=scaled.getHeight();
        int[] pixels=new int[w*h],tmp=new int[w*h];
        scaled.getPixels(pixels,0,w,0,0,w,h);
        float sigma=w*strength/1900f;
        int r=(int)Math.ceil(3*sigma);
        float[] weights=new float[2*r+1];
        float total=0;
        for(int i=-r;i<=r;i++) total+=weights[i+r]=(float)Math.exp(-i*i/(2*sigma*sigma));
        for(int i=0;i<weights.length;i++) weights[i]/=total;
        pass(pixels,tmp,w,h,weights);
        pass(tmp,pixels,h,w,weights);
        Bitmap blurred=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
        Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        ColorMatrix color=new ColorMatrix();
        color.setSaturation(1.08f);
        float tone=WallpaperTone.amount(pixels,w);
        float k=.94f*(1-Math.abs(tone)), b=127.5f*.06f*(1-Math.abs(tone))+255*Math.max(0,tone);
        android.util.Log.i("PixelSoft","Home veil "+Integer.toHexString(WallpaperTone.veil(tone)));
        color.postConcat(new ColorMatrix(new float[]{k,0,0,0,b, 0,k,0,0,b, 0,0,k,0,b, 0,0,0,1,0}));
        Paint paint=new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(color));
        new Canvas(out).drawBitmap(blurred,0,0,paint);
        return out;
    }

    // Transpose each pass so the second pass convolves the other axis.
    static void pass(int[] src,int[] dst,int w,int h,float[] weights) {
        int radius=weights.length/2;
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            float red=0,green=0,blue=0;
            for(int j=0;j<weights.length;j++) {
                int p=src[y*w+Math.max(0,Math.min(w-1,x+j-radius))];
                red+=((p>>16)&255)*weights[j];
                green+=((p>>8)&255)*weights[j];
                blue+=(p&255)*weights[j];
            }
            dst[x*h+y]=0xff000000|(Math.round(red)<<16)|(Math.round(green)<<8)|Math.round(blue);
        }
    }
}
