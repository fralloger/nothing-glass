package app.glass.wallpaper;

import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
    /** Longest press that still counts as a tap. */
    private static final long TAP_MS = 300;
    private static final long TOGGLE_PAUSE_MS = 400;

    // Shared by all engines: Android can run several at once (home screen, lock screen),
    // and each of them receives the same taps. Without this the effect toggles twice.
    private static long lastToggle;

    @Override
    public Engine onCreateEngine() {
        return new GlassEngine();
    }

    private class GlassEngine extends Engine {
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Runnable slideshow = this::tick;
        private GlassRenderer renderer;
        private SharedPreferences.OnSharedPreferenceChangeListener listener;
        private final BroadcastReceiver screen = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                // right after the screen goes off the keyguard may not report itself yet
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    if (!isPreview()) renderer.setLocked(true);
                } else if (Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
                    if (!isPreview()) renderer.setLocked(false);
                } else {
                    checkLock();
                }
            }
        };

        private DoubleTap commandTaps;
        private DoubleTap touchTaps;
        private long downTime;
        private float downX, downY;

        @Override
        public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            setTouchEventsEnabled(true);
            float near = 80 * getResources().getDisplayMetrics().density;
            commandTaps = new DoubleTap(near);
            touchTaps = new DoubleTap(near);
            Context context = GlassWallpaperService.this;
            renderer = new GlassRenderer(context);
            listener = (prefs, key) -> {
                if (Prefs.INTERVAL.equals(key) || Prefs.SHOWN_SINCE.equals(key)) {
                    main.removeCallbacks(slideshow);
                    main.post(slideshow);
                }
            };
            Prefs.get(context).registerOnSharedPreferenceChangeListener(listener);

            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED);
            checkLock();
        }

        private void checkLock() {
            if (isPreview()) return;
            renderer.setLocked(getSystemService(KeyguardManager.class).isKeyguardLocked());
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
            if (visible) checkLock();
            renderer.setVisible(visible);
            main.removeCallbacks(slideshow);
            if (visible) main.post(slideshow);
        }

        @Override
        public void onOffsetsChanged(float x, float y, float xStep, float yStep, int xPixels, int yPixels) {
            renderer.setScroll(x);
        }

        // Taps arrive two ways: as a command from the launcher and as raw touches. Which one
        // works depends on the launcher, so each has its own detector and either may toggle.
        @Override
        public Bundle onCommand(String action, int x, int y, int z, Bundle extras, boolean resultRequested) {
            if (WallpaperManager.COMMAND_TAP.equals(action)) {
                tap(commandTaps, x, y);
            }
            return super.onCommand(action, x, y, z, extras, resultRequested);
        }

        @Override
        public void onTouchEvent(MotionEvent e) {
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
                            && Math.hypot(e.getX() - downX, e.getY() - downY) < 2 * slop) {
                        tap(touchTaps, e.getX(), e.getY());
                    }
                    break;
                default:
                    break;
            }
        }

        private void tap(DoubleTap detector, float x, float y) {
            Context context = GlassWallpaperService.this;
            if (!Prefs.get(context).getBoolean(Prefs.DOUBLE_TAP, true)) return;
            long now = SystemClock.uptimeMillis();
            if (!detector.tap(now, x, y)) return;
            // both detectors, in every engine, see the same double tap: act only once
            if (now - lastToggle < TOGGLE_PAUSE_MS) return;
            lastToggle = now;
            Prefs.setEnabled(context, !Prefs.enabled(context));
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            renderer.releaseSurface();
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onDestroy() {
            main.removeCallbacks(slideshow);
            unregisterReceiver(screen);
            Prefs.get(GlassWallpaperService.this).unregisterOnSharedPreferenceChangeListener(listener);
            renderer.destroy();
            super.onDestroy();
        }
    }
}
