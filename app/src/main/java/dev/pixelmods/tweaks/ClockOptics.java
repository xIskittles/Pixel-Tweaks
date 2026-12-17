package dev.pixelmods.tweaks;

/** Coordinates are local to the unscaled two-line Flex clock. */
final class ClockOptics {
    static float shift(float width, float left, float leftEnd, float right, float rightEnd,
                       boolean second) {
        float gap = right - leftEnd;
        float close = Math.max(0, gap - width * .045f) * .68f;
        float imbalance = (rightEnd - right) - (leftEnd - left);
        float center = (width - left - rightEnd) * .5f - imbalance * .045f;
        float limit = width * .09f;
        return Math.max(-limit, Math.min(limit, center + (second ? -.5f : .5f) * close));
    }
}
