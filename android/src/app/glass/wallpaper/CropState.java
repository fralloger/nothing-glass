package app.glass.wallpaper;

/**
 * Where the picture sits under the crop frame. Plain Java, so it can be tested on a PC.
 * The picture always covers the whole frame, at any rotation.
 */
final class CropState {
    static final float MAX_ZOOM = 8f;

    float imageWidth, imageHeight;
    float frameWidth, frameHeight;

    /** Number of quarter turns, 0..3. */
    int quarter;
    /** Straightening angle in degrees, -45..45. */
    float fine;
    /** 1 = the smallest scale that still covers the frame. */
    float zoom = 1f;
    /** Point of the picture shown in the middle of the frame, in picture pixels. */
    float cx, cy;

    float angle() {
        return quarter * 90f + fine;
    }

    /** Screen pixels per picture pixel. */
    float scale() {
        double a = Math.toRadians(angle());
        double c = Math.abs(Math.cos(a));
        double s = Math.abs(Math.sin(a));
        double cover = Math.max(
                (frameWidth * c + frameHeight * s) / imageWidth,
                (frameWidth * s + frameHeight * c) / imageHeight);
        return (float) (cover * zoom);
    }

    /** Picture point shown at offset (x, y) from the middle of the frame. */
    float[] toImage(float x, float y) {
        double a = Math.toRadians(angle());
        double c = Math.cos(a);
        double s = Math.sin(a);
        float k = scale();
        return new float[]{
                cx + (float) ((c * x + s * y) / k),
                cy + (float) ((c * y - s * x) / k)};
    }

    /** Pulls the picture back so that no part of the frame is left empty. */
    void clamp() {
        zoom = Math.max(1f, Math.min(MAX_ZOOM, zoom));
        double a = Math.toRadians(angle());
        double c = Math.abs(Math.cos(a));
        double s = Math.abs(Math.sin(a));
        float k = scale();
        float halfWidth = (float) ((frameWidth * c + frameHeight * s) / (2 * k));
        float halfHeight = (float) ((frameWidth * s + frameHeight * c) / (2 * k));
        cx = limit(cx, halfWidth, imageWidth - halfWidth);
        cy = limit(cy, halfHeight, imageHeight - halfHeight);
    }

    /** Moves the picture by a finger movement in screen pixels. */
    void pan(float dx, float dy) {
        float[] p = toImage(-dx, -dy);
        cx = p[0];
        cy = p[1];
        clamp();
    }

    /** Zooms while keeping the picture point at (x, y) from the frame middle in place. */
    void zoomAt(float factor, float x, float y) {
        float[] before = toImage(x, y);
        zoom = Math.max(1f, Math.min(MAX_ZOOM, zoom * factor));
        float[] after = toImage(x, y);
        cx += before[0] - after[0];
        cy += before[1] - after[1];
        clamp();
    }

    void turn() {
        quarter = (quarter + 1) % 4;
        clamp();
    }

    void reset() {
        quarter = 0;
        fine = 0f;
        zoom = 1f;
        cx = imageWidth / 2f;
        cy = imageHeight / 2f;
        clamp();
    }

    private static float limit(float value, float low, float high) {
        return low > high ? (low + high) / 2f : Math.max(low, Math.min(high, value));
    }
}
