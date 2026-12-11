package app.glass.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Picture under a screen-shaped frame: drag to move, pinch to zoom. */
final class CropView extends View {
    final CropState state = new CropState();

    private final float aspect;
    private final RectF frame = new RectF();
    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint();
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap image;
    private Runnable pendingSetup;
    private float lastX, lastY, lastSpan;
    private int lastCount;

    CropView(Context context, float aspect) {
        super(context);
        this.aspect = aspect;
        shade.setColor(0xB0000000);
        line.setStyle(Paint.Style.STROKE);
    }

    /** @param setup restores a saved position; runs once the frame size is known */
    void setImage(Bitmap bitmap, Runnable setup) {
        image = bitmap;
        state.imageWidth = bitmap.getWidth();
        state.imageHeight = bitmap.getHeight();
        pendingSetup = setup;
        applySetup();
        invalidate();
    }

    boolean ready() {
        return image != null && pendingSetup == null;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float margin = 12 * getResources().getDisplayMetrics().density;
        float width = Math.min(w - 2 * margin, (h - 2 * margin) * aspect);
        float height = width / aspect;
        frame.set((w - width) / 2f, (h - height) / 2f, (w + width) / 2f, (h + height) / 2f);
        // keep the same part of the picture when the frame is resized
        state.frameWidth = width;
        state.frameHeight = height;
        applySetup();
    }

    private void applySetup() {
        if (image == null || frame.isEmpty()) return;
        if (pendingSetup != null) {
            pendingSetup.run();
            pendingSetup = null;
        }
        state.clamp();
    }

    private Matrix matrix(float centerX, float centerY, float upscale) {
        Matrix m = new Matrix();
        m.postTranslate(-state.cx, -state.cy);
        m.postRotate(state.angle());
        float k = state.scale() * upscale;
        m.postScale(k, k);
        m.postTranslate(centerX, centerY);
        return m;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!ready()) return;
        canvas.drawBitmap(image, matrix(frame.centerX(), frame.centerY(), 1f), picture);

        canvas.drawRect(0, 0, getWidth(), frame.top, shade);
        canvas.drawRect(0, frame.bottom, getWidth(), getHeight(), shade);
        canvas.drawRect(0, frame.top, frame.left, frame.bottom, shade);
        canvas.drawRect(frame.right, frame.top, getWidth(), frame.bottom, shade);

        line.setColor(0x60FFFFFF);
        line.setStrokeWidth(1f);
        for (int i = 1; i < 3; i++) {
            float x = frame.left + frame.width() * i / 3f;
            float y = frame.top + frame.height() * i / 3f;
            canvas.drawLine(x, frame.top, x, frame.bottom, line);
            canvas.drawLine(frame.left, y, frame.right, y, line);
        }
        line.setColor(0xFFFFFFFF);
        line.setStrokeWidth(2 * getResources().getDisplayMetrics().density);
        canvas.drawRect(frame, line);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!ready()) return false;
        int action = e.getActionMasked();
        int lifted = action == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        float x = 0, y = 0;
        int count = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == lifted) continue;
            x += e.getX(i);
            y += e.getY(i);
            count++;
        }
        x /= count;
        y /= count;
        float span = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i != lifted) span += (float) Math.hypot(e.getX(i) - x, e.getY(i) - y);
        }
        span /= count;

        if (action == MotionEvent.ACTION_MOVE && count == lastCount) {
            if (count > 1 && lastSpan > 0 && span > 0) {
                state.zoomAt(span / lastSpan, x - frame.centerX(), y - frame.centerY());
            }
            state.pan(x - lastX, y - lastY);
            invalidate();
        }
        lastX = x;
        lastY = y;
        lastSpan = span;
        lastCount = count;
        return true;
    }

    /** Cuts out what is inside the frame, at the given size. */
    Bitmap render(int width, int height) {
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(image,
                matrix(width / 2f, height / 2f, width / frame.width()), picture);
        return out;
    }
}
