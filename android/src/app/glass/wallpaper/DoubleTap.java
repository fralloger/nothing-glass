package app.glass.wallpaper;

/** Recognises a double tap in one stream of taps. Plain Java, so it can be tested on a PC. */
final class DoubleTap {
    /** Longest time between releasing the first tap and releasing the second. */
    static final long WINDOW_MS = 500;

    private final float maxDistance;
    private boolean waiting;
    private long time;
    private float x, y;

    DoubleTap(float maxDistance) {
        this.maxDistance = maxDistance;
    }

    /** @return true if this tap completes a double tap */
    boolean tap(long now, float tapX, float tapY) {
        boolean second = waiting && now - time <= WINDOW_MS
                && Math.hypot(tapX - x, tapY - y) <= maxDistance;
        waiting = !second;
        time = now;
        x = tapX;
        y = tapY;
        return second;
    }
}
