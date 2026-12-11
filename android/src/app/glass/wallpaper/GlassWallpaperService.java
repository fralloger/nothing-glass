package app.glass.wallpaper;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.ViewConfiguration;

public class GlassWallpaperService extends WallpaperService {
    private static final long DOUBLE_TAP_MS = 350;
    private static final long TAP_MS = 250;

    @Override
    public Engine onCreateEngine() {
        return new GlassEngine();
    }

    private class GlassEngine extends Engine {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Runnable slideshow = this::tick;
        private GlassRenderer renderer;
        private SharedPreferences.OnSharedPreferenceChangeListener listener;

        private boolean launcherSendsTaps;
        private long lastTap;
        private float lastX, lastY;
        private long downTime;
        private float downX, downY;

        @Override
        public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            setTouchEventsEnabled(true);
            Context context = GlassWallpaperService.this;
            renderer = new GlassRenderer(context);
            listener = (prefs, key) -> {
                if (Prefs.INTERVAL.equals(key) || Prefs.SHOWN_SINCE.equals(key)) {
                    main.removeCallbacks(slideshow);
                    main.post(slideshow);
                }
            };
            Prefs.get(context).registerOnSharedPreferenceChangeListener(listener);
        }

        /** Changes the picture when it is due. Runs only while the wallpaper is on screen. */
        private void tick() {
            main.removeCallbacks(slideshow);
            if (!isVisible() || isPreview()) return;
            Library.advanceIfDue(GlassWallpaperService.this);
            long wait = Library.millisUntilNext(GlassWallpaperService.this);
            if (wait >= 0) main.postDelayed(slideshow, Math.max(1000, wait));
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            renderer.setSurface(holder.getSurface(), width, height);
        }

        @Override
        public void onSurfaceRedrawNeeded(SurfaceHolder holder) {
            renderer.redraw();
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            renderer.setVisible(visible);
            main.removeCallbacks(slideshow);
            if (visible) main.post(slideshow);
        }

        @Override
        public void onOffsetsChanged(float x, float y, float xStep, float yStep, int xPixels, int yPixels) {
            renderer.setScroll(x);
        }

        // Launchers report taps on empty space with this command. It is the better source,
        // because taps on icons and widgets are not included.
        @Override
        public Bundle onCommand(String action, int x, int y, int z, Bundle extras, boolean resultRequested) {
            if (WallpaperManager.COMMAND_TAP.equals(action)) {
                if (!launcherSendsTaps) {
                    launcherSendsTaps = true;
                    lastTap = 0; // the same tap may already have come in as a touch
                }
                tap(x, y);
            }
            return super.onCommand(action, x, y, z, extras, resultRequested);
        }

        // Fallback for launchers that do not send the command.
        @Override
        public void onTouchEvent(MotionEvent e) {
            if (launcherSendsTaps) return;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downTime = e.getEventTime();
                    downX = e.getX();
                    downY = e.getY();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    downTime = 0;
                    break;
                case MotionEvent.ACTION_UP:
                    int slop = ViewConfiguration.get(GlassWallpaperService.this).getScaledTouchSlop();
                    if (downTime != 0 && e.getEventTime() - downTime < TAP_MS
                            && Math.hypot(e.getX() - downX, e.getY() - downY) < slop) {
                        tap(e.getX(), e.getY());
                    }
                    break;
                default:
                    break;
            }
        }

        private void tap(float x, float y) {
            Context context = GlassWallpaperService.this;
            if (!Prefs.get(context).getBoolean(Prefs.DOUBLE_TAP, true)) return;
            long now = SystemClock.uptimeMillis();
            float near = 80 * getResources().getDisplayMetrics().density;
            if (now - lastTap < DOUBLE_TAP_MS && Math.hypot(x - lastX, y - lastY) < near) {
                lastTap = 0;
                Prefs.setEnabled(context, !Prefs.enabled(context));
            } else {
                lastTap = now;
                lastX = x;
                lastY = y;
            }
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            renderer.releaseSurface();
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onDestroy() {
            main.removeCallbacks(slideshow);
            Prefs.get(GlassWallpaperService.this).unregisterOnSharedPreferenceChangeListener(listener);
            renderer.destroy();
            super.onDestroy();
        }
    }
}
