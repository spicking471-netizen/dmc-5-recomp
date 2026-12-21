package com.osiris.emu.nativeport;

/**
 * Saved layout of the four shoulder buttons of {@link PadView} (LB, RB, LT, RT, in that order).
 *
 * {@code values} holds, in this order:
 *   [0..7]   x and y of each button's centre as a fraction of the view's width and height (two floats per button),
 *   [8..11]  size of each button in percent of its default size.
 * A negative value means "not set": the button stays at its default position or size (100 %).
 */
final class ShoulderLayout {
    static final int BUTTONS = 4;
    static final int SIZE_OFFSET = BUTTONS * 2;
    static final int COUNT = BUTTONS * 3;
    static final int MIN = 60, MAX = 160;
    static final int DEFAULT_PERCENT = 100;

    final float[] values = new float[COUNT];

    ShoulderLayout(float[] saved) {
        java.util.Arrays.fill(values, -1f);
        if (saved != null) System.arraycopy(saved, 0, values, 0, Math.min(saved.length, COUNT));
    }

    /** Size of shoulder button {@code button} (0..3) in percent; 100 when it was never resized. */
    int percent(int button) {
        if (button < 0 || button >= BUTTONS) return DEFAULT_PERCENT;
        float v = values[SIZE_OFFSET + button];
        if (v < 0) return DEFAULT_PERCENT;
        return Math.max(MIN, Math.min(MAX, Math.round(v)));
    }

    void setSize(int button, int percent) {
        if (button < 0 || button >= BUTTONS) return;
        values[SIZE_OFFSET + button] = Math.max(MIN, Math.min(MAX, percent));
    }

    /** Back to the default positions and sizes. */
    void reset() {
        java.util.Arrays.fill(values, -1f);
    }
}
