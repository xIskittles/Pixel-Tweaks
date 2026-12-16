package dev.pixelmods.tweaks;

import android.graphics.Bitmap;
import android.graphics.Picture;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.BitmapShader;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.PorterDuff;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.graphics.BlendMode;

/** Reveal the live notification shade from top to bottom. Only the outgoing
 * QS frame is held in memory. The shared header stays live and stationary. */
final class ShadeReveal {
    private final View window;
    private final ViewGroup stack;
    private final Matrix slide = new Matrix();
    private final Matrix priorMatrix, priorScrim;
    private final Matrix scrimSlide = new Matrix();
    private final Matrix fadePosition = new Matrix();
    private final LinearGradient fade;
    private final RenderEffect source = RenderEffect.createOffsetEffect(0, 0);
    private final Paint tiles = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final float listAlpha, scrimAlpha, feather;
    private final ViewTreeObserver.OnDrawListener drawing = this::alignList;
    private float fraction;
    boolean owns(View child) {
        return !done && stack != null && child.getParent() == stack;
    }

    private void alignList() {
        if (done || layers[1] == null) return;
        float density = window.getResources().getDisplayMetrics().density;
        // The finger controls a single top-down reveal. No spring or reverse travel.
        float offset = -88 * density * (1 - smooth(fraction / .66f));
        View list = layers[1];
        slide.set(priorMatrix);
        slide.postTranslate(0, offset);
        if (!slide.equals(list.getAnimationMatrix())) list.setAnimationMatrix(slide);
        float opacity = smooth((fraction - .04f) / .46f);
        list.setTransitionAlpha(listAlpha * opacity);
        View scrim = layers[2];
        if (scrim != null) {
            scrimSlide.set(priorScrim);
            scrimSlide.postTranslate(0, offset);
            if (!scrimSlide.equals(scrim.getAnimationMatrix())) scrim.setAnimationMatrix(scrimSlide);
            scrim.setTransitionAlpha(scrimAlpha * opacity);
        }
    }
    private final View[] layers;
    private final BitmapDrawable outgoing;
    private final int[] location = new int[2];
    private final int header, height, destination;
    private final Rect playerBounds = new Rect();
    private final android.graphics.Paint playerPaint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
    private final long started = android.os.SystemClock.uptimeMillis();
    private final float frameAlpha, playerAlpha;
    private final View player;
    private final android.graphics.Path playerClip = new android.graphics.Path();

    static ShadeReveal start(View window, View frame) {
        if (frame == null || !frame.isAttachedToWindow() || frame.getWidth() == 0) return null;
        try {
            Picture picture = new Picture();
            int w = frame.getWidth(), h = frame.getHeight();
            android.graphics.Canvas c = picture.beginRecording(w, h);
            try { frame.draw(c); } finally { picture.endRecording(); }
            return new ShadeReveal(window, frame, Bitmap.createBitmap(picture));
        } catch (RuntimeException | OutOfMemoryError unavailable) {
            return null;
        }
    }

    private ShadeReveal(View root, View frame, Bitmap image) {
        window = root;
        frameAlpha = frame.getTransitionAlpha();
        height = root.getHeight();
        header = Math.round(104 * root.getResources().getDisplayMetrics().density);
        player = frame.findViewById(root.getResources().getIdentifier(
                "media_carousel_scroller", "id", "com.android.systemui"));
        playerAlpha = player == null ? 1 : player.getTransitionAlpha();
        destination = header + Math.round(17 * root.getResources().getDisplayMetrics().density);
        if (player != null && player.isShown()) {
            player.getLocationInWindow(location);
            if (location[1] > destination && location[1] + player.getHeight() <= height)
                playerBounds.set(location[0], location[1], location[0] + player.getWidth(),
                        location[1] + player.getHeight());
        }
        float radius = Math.min(playerBounds.height() / 2f, 28 * root.getResources().getDisplayMetrics().density);
        playerClip.addRoundRect(new android.graphics.RectF(playerBounds), radius, radius,
                android.graphics.Path.Direction.CW);
        layers = new View[]{frame, find("shared_notification_container"), find("scrim_notifications")};
        stack = (ViewGroup)find("notification_stack_scroller");
        Matrix existing = layers[1] == null ? null : layers[1].getAnimationMatrix();
        priorMatrix = existing == null ? null : new Matrix(existing);
        Matrix backdrop = layers[2] == null ? null : layers[2].getAnimationMatrix();
        priorScrim = backdrop == null ? null : new Matrix(backdrop);
        listAlpha = layers[1] == null ? 1 : layers[1].getTransitionAlpha();
        scrimAlpha = layers[2] == null ? 1 : layers[2].getTransitionAlpha();
        feather = height * .32f;
        fade = new LinearGradient(0, 0, 0, feather, 0, 0xff000000, Shader.TileMode.CLAMP);
        Shader content = new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        tiles.setShader(new ComposeShader(content, fade, PorterDuff.Mode.DST_IN));
        outgoing = new BitmapDrawable(root.getResources(), image) {
            @Override public void draw(android.graphics.Canvas c) {
                int save = c.save();
                // Fade the outgoing tiles progressively without clipping through a row.
                if (!playerBounds.isEmpty()) c.clipOutRect(playerBounds);
                c.drawRect(0, 0, image.getWidth(), image.getHeight(), tiles);
                c.restoreToCount(save);
                if (playerBounds.isEmpty()) return;
                save = c.save();
                c.clipPath(playerClip);
                c.drawBitmap(image, playerBounds, playerBounds, playerPaint);
                c.restoreToCount(save);
            }
        };
        outgoing.setBounds(0, 0, root.getWidth(), height);
        root.getOverlay().add(outgoing);
        root.getViewTreeObserver().addOnDrawListener(drawing);
        root.postDelayed(timeout, 15000);
        root.addOnAttachStateChangeListener(detachListener);
        // MediaHierarchyManager temporarily moves the live carousel outside QS.
        if (player != null) player.setTransitionAlpha(0);
    }

    private final View.OnAttachStateChangeListener detachListener = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { finish(); }
    };
    private final Runnable timeout = this::finish;
    private boolean done;
    private View find(String id) {
        return window.findViewById(window.getResources().getIdentifier(id, "id", "com.android.systemui"));
    }

    void move(float f) {
        if (done) return;
        fraction = f;
        // Let the tiles clear just before the incoming text becomes legible.
        float travel = Math.min(1f, 1.65f * f);
        float front = (height + feather) * travel;
        fadePosition.setTranslate(0, front - feather);
        // Apply the inverse soft edge to the entire notification surface. Its
        // rounded top travels with the list, independently of the card count.
        View background = layers[2];
        if (background != null) {
            if (travel <= 0 || travel >= 1) background.setRenderEffect(null);
            else {
                float y = front + 88 * window.getResources().getDisplayMetrics().density
                        * (1 - smooth(f / .66f));
                Shader mask = new LinearGradient(0, y - feather, 0, y,
                        0xff000000, 0, Shader.TileMode.CLAMP);
                background.setRenderEffect(RenderEffect.createBlendModeEffect(source,
                        RenderEffect.createShaderEffect(mask), BlendMode.DST_IN));
            }
        }
        fade.setLocalMatrix(fadePosition);
        // Keep both hosts stationary. Wait for QS to reparent the carousel.
        playerPaint.setAlpha(Math.round(255 * (1 - smooth(f / .34f))));
        float elapsed = (android.os.SystemClock.uptimeMillis() - started) / 1000f;
        if (player != null) player.setTransitionAlpha(playerAlpha * smooth((f - .34f) / .48f)
                * smooth((elapsed - .11f) / .15f));
        layers[0].setTransitionAlpha(frameAlpha * smooth(f / .28f));
        tiles.setAlpha(Math.round(255 * (1 - smooth(f / .55f))));
        outgoing.invalidateSelf();
    }

    private static float smooth(float f) {
        f = Math.max(0, Math.min(1, f));
        return f * f * (3 - 2 * f);
    }

    void finish() {
        if (done) return;
        done = true;
        if (player != null) player.setTransitionAlpha(playerAlpha);
        layers[0].setTransitionAlpha(frameAlpha);
        if (window.getViewTreeObserver().isAlive())
            window.getViewTreeObserver().removeOnDrawListener(drawing);
        if (layers[1] != null) {
            layers[1].setAnimationMatrix(priorMatrix);
            layers[1].setTransitionAlpha(listAlpha);
        }
        if (layers[2] != null) {
            layers[2].setRenderEffect(null);
            layers[2].setAnimationMatrix(priorScrim);
            layers[2].setTransitionAlpha(scrimAlpha);
        }
        window.removeCallbacks(timeout);
        window.removeOnAttachStateChangeListener(detachListener);
        window.getOverlay().remove(outgoing);
    }
}
