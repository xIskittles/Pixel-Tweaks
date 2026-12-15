package dev.pixelmods.tweaks;

import android.graphics.Bitmap;
import android.graphics.Picture;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.graphics.Matrix;
import static de.robv.android.xposed.XposedHelpers.*;

/** Reveal the live notification shade from top to bottom. Only the outgoing
 * QS frame is held in memory. The shared header stays live and stationary. */
final class ShadeReveal {
    private final View window;
    private final ViewGroup stack;
    private final Matrix slide = new Matrix();
    private final Matrix priorMatrix;
    private final ViewTreeObserver.OnDrawListener drawing = this::alignList;
    private float fraction;
    private boolean trackRows = true;

    private void alignList() {
        if (done || layers[1] == null) return;
        float delta = 0;
        // The native QS collapse springs the rows from the shelf toward their
        // target. Compensate on the container without touching row animators.
        if (stack != null && trackRows) {
            for (int i = 0; i < stack.getChildCount(); i++) {
                View row = stack.getChildAt(i);
                if (row.getVisibility() != View.VISIBLE ||
                        !row.getClass().getName().endsWith(".ExpandableNotificationRow")) continue;
                try {
                    Object state = getObjectField(row, "mViewState");
                    if (state != null) delta = getFloatField(state, "mYTranslation") - row.getTranslationY();
                } catch (RuntimeException | LinkageError unsupported) { trackRows = false; }
                break;
            }
        }
        float density = window.getResources().getDisplayMetrics().density;
        float entry = 1 - smooth(fraction / .56f);
        float offset = delta - 74 * density * entry;
        View list = layers[1];
        slide.set(priorMatrix);
        slide.postTranslate(0, offset);
        if (!slide.equals(list.getAnimationMatrix())) list.setAnimationMatrix(slide);
        // Keep clipping in window coordinates as the live list slides down.
        int top = list.getTop() + Math.round(list.getTranslationY() + offset);
        bounds.set(0, Math.max(0, header - top), list.getWidth(), Math.min(list.getHeight(), edge - top));
        if (original[1] != null && !bounds.intersect(original[1])) bounds.setEmpty();
        list.setClipBounds(bounds);
    }
    private final View[] layers;
    private final Rect[] original;
    private final Rect bounds = new Rect();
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
        original = new Rect[layers.length];
        for (int i = 0; i < layers.length; i++)
            if (layers[i] != null) original[i] = layers[i].getClipBounds();
        outgoing = new BitmapDrawable(root.getResources(), image) {
            @Override public void draw(android.graphics.Canvas c) {
                int save = c.save();
                // Leave the old tiles fixed below the advancing edge.
                c.clipRect(0, edge, window.getWidth(), height);
                if (!playerBounds.isEmpty()) c.clipOutRect(playerBounds);
                super.draw(c);
                c.restoreToCount(save);
                if (playerBounds.isEmpty()) return;
                save = c.save();
                c.clipRect(0, edge, window.getWidth(), height);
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
    private int edge;
    private boolean done;
    private View find(String id) {
        return window.findViewById(window.getResources().getIdentifier(id, "id", "com.android.systemui"));
    }

    long settleDuration(long requested) {
        // Fast flicks can finish before the native stack spring. Keep the
        // compensating matrix for that tail without slowing the reveal edge.
        return Math.max(requested, 450 - (android.os.SystemClock.uptimeMillis() - started));
    }

    void move(float f) {
        if (done) return;
        fraction = f;
        edge = header + Math.round((height - header) * f);
        // Keep both hosts stationary. Wait for QS to reparent the carousel.
        playerPaint.setAlpha(Math.round(255 * (1 - smooth(f / .34f))));
        float elapsed = (android.os.SystemClock.uptimeMillis() - started) / 1000f;
        if (player != null) player.setTransitionAlpha(playerAlpha * smooth((f - .34f) / .48f)
                * smooth((elapsed - .11f) / .15f));
        layers[0].setTransitionAlpha(frameAlpha * smooth(f / .28f));
        outgoing.setAlpha(255);
        outgoing.invalidateSelf();
        for (int i = 0; i < layers.length; i++) {
            View v = layers[i];
            if (v == null || i == 1) continue;
            v.getLocationInWindow(location);
            if (original[i] == null) bounds.set(0, 0, v.getWidth(), v.getHeight());
            else bounds.set(original[i]);
            bounds.bottom = Math.max(0, Math.min(bounds.bottom, edge - location[1]));
            v.setClipBounds(bounds);
        }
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
        if (layers[1] != null) layers[1].setAnimationMatrix(priorMatrix);
        window.removeCallbacks(timeout);
        window.removeOnAttachStateChangeListener(detachListener);
        window.getOverlay().remove(outgoing);
        for (int i = 0; i < layers.length; i++)
            if (layers[i] != null) layers[i].setClipBounds(original[i]);
    }
}
