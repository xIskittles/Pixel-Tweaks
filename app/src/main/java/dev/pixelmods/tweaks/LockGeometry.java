package dev.pixelmods.tweaks;

/** Pixel distances. Keep the notification shelf and the sensor clearance in the budget. */
final class LockGeometry {
    float rowTop, clockTop, cardTop, stackTop, bottom, scale;
    static float clamp(float x, float min, float max) {
        return Float.isFinite(x) ? Math.max(min, Math.min(x, max)) : min;
    }

    boolean fit(float dp, float inset, float sensor, float offset, float row, float clock,
                float card, float media, float shelf, float dateGap, float cardGap, float listGap) {
        bottom = sensor - 16 * dp;
        float start = inset + 8 * dp;
        float reserve = shelf + (media > 0 ? media + 12 * dp : 0);
        float a = row > 0 ? clamp(11 * dp + dateGap, 8 * dp, 24 * dp) : 0;
        float b = card > 0 ? clamp(14 * dp + cardGap, 6 * dp, 32 * dp) : 0;
        float c = clamp(12 * dp + listGap, 8 * dp, 36 * dp);
        float available = bottom - start - reserve - a - b - c;
        float wanted = row + clock + card;
        if (available <= 0 || wanted <= 0) return false;
        scale = Math.min(1, available / wanted);
        rowTop = start + clamp(16 * dp + offset, 0, Math.max(0, available - wanted));
        clockTop = rowTop + row * scale + a;
        cardTop = clockTop + clock * scale + b;
        stackTop = cardTop + card * scale + c;
        return true;
    }

    boolean fitLarge(float dp, float top, float sensor, float row, float height, float desired, float extra) {
        bottom = sensor - 24 * dp;
        float gap = row > 0 ? clamp(11 * dp + extra, 8 * dp, 24 * dp) : 0;
        float room = bottom - top - row - gap;
        if (height <= 0 || room <= 0) return false;
        scale = Math.min(desired, room / height);
        rowTop = top + (room - height * scale) * .5f;
        clockTop = rowTop + row + gap;
        return true;
    }

    // Opposite faces share the system opacity timeline. No independent animator
    // needs to finish if an incoming notification reverses a transition.
    static float faceOffset(float dp, float opacity, boolean large) {
        float t = 1 - clamp(opacity, 0, 1);
        return (large ? -10 : 10) * dp * t * t * (3 - 2 * t);
    }

    void blendHeader(LockGeometry target, float fraction) {
        rowTop += (target.rowTop - rowTop) * fraction;
        clockTop += (target.clockTop - clockTop) * fraction;
        cardTop += (target.cardTop - cardTop) * fraction;
        scale += (target.scale - scale) * fraction;
    }

    static float translation(float center, float left, float pivot, float contentCenter, float scale) {
        return center - left - pivot - (contentCenter - pivot) * scale;
    }
}
