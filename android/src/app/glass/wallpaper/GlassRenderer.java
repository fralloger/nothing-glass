package app.glass.wallpaper;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.Surface;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Draws the picture with the glass effect into a Surface, on its own GL thread.
 * Frames are produced only when something changes, so an idle wallpaper costs nothing.
 * The shader lives in res/raw/glass.glsl.
 */
final class GlassRenderer {
    private static final String TAG = "Glass";
    private static final float TRANSITION_MS = 550f;
    private static final float FADE_MS = 700f;
    /** How far the glass travels across all home screens, in screen widths. */
    private static final float SCROLL_TRAVEL = 0.6f;

    private static final String VERTEX = "#version 300 es\n"
            + "void main() {\n"
            + "  vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);\n"
            + "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
            + "}\n";

    private final Context context;
    private final SharedPreferences prefs;
    private final HandlerThread thread = new HandlerThread("glass-gl");
    private final Handler handler;
    // SharedPreferences keeps only a weak reference, so the field is required
    private final SharedPreferences.OnSharedPreferenceChangeListener listener;

    // everything below is touched only on the GL thread
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLConfig config;
    private EGLContext eglContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface target = EGL14.EGL_NO_SURFACE;
    private int program;
    // two slots, so that a new picture can fade in over the old one
    private final int[] textures = new int[2];
    private final float[] aspects = {1f, 1f};
    private int front;
    private int width, height;
    private boolean imageStale = true;
    private boolean visible = true;
    private float scroll;
    private float tiltX, tiltY;
    /** Whether the lock screen is showing; null in previews, which ignore the "where" setting. */
    private Boolean locked;

    private boolean animating;
    private float amount;
    private float amountFrom;
    private long transitionStart;
    private float fade;
    private long fadeStart;

    private final Choreographer.FrameCallback frame = nanos -> step();
    private final Runnable drawTask = this::draw;

    GlassRenderer(Context c) {
        context = c.getApplicationContext();
        prefs = Prefs.get(context);
        amount = goal();
        thread.start();
        handler = new Handler(thread.getLooper());
        listener = (p, key) -> handler.post(() -> onSettingChanged(key));
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    void setSurface(Surface surface, int w, int h) {
        runAndWait(() -> {
            releaseTarget();
            if (!initEgl()) return;
            target = EGL14.eglCreateWindowSurface(display, config, surface, new int[]{EGL14.EGL_NONE}, 0);
            if (target == EGL14.EGL_NO_SURFACE || !makeCurrent()) {
                Log.e(TAG, "no EGL surface: " + EGL14.eglGetError());
                return;
            }
            if (program == 0) {
                program = buildProgram();
                GLES30.glGenTextures(2, textures, 0);
            }
            if (w != width || h != height) imageStale = true;
            width = w;
            height = h;
            draw();
        });
        handler.post(this::startTransition);
    }

    void redraw() {
        runAndWait(this::draw);
    }

    /** @param position 0 on the first home screen, 1 on the last */
    void setScroll(float position) {
        handler.post(() -> {
            if (scroll == position) return;
            scroll = position;
            if (visible && prefs.getBoolean(Prefs.SCROLL, true)) requestDraw();
        });
    }

    void setVisible(boolean value) {
        handler.post(() -> {
            visible = value;
            if (value) {
                draw();
                // the effect may have been switched while we were hidden
                startTransition();
            } else {
                stopAnimation();
            }
        });
    }

    void setLocked(boolean value) {
        handler.post(() -> {
            if (locked != null && locked == value) return;
            locked = value;
            if (visible && !prefs.getBoolean(Prefs.INSTANT_UNLOCK, false)) {
                startTransition();
            } else {
                // with the screen off, or when asked not to animate, switch at once
                transitionStart = 0;
                amount = goal();
                draw();
            }
        });
    }

    /** How the phone is held, each value -1..1. */
    void setTilt(float x, float y) {
        handler.post(() -> {
            // ignore the sensor's noise, so that a phone lying still costs nothing
            if (Math.abs(x - tiltX) < 0.008f && Math.abs(y - tiltY) < 0.008f) return;
            tiltX = x;
            tiltY = y;
            if (visible && amount > 0f && prefs.getBoolean(Prefs.GLINT, true)) requestDraw();
        });
    }

    void releaseSurface() {
        runAndWait(this::releaseTarget);
    }

    void destroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        runAndWait(() -> {
            releaseTarget();
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(display, eglContext);
                eglContext = EGL14.EGL_NO_CONTEXT;
            }
            EGL14.eglReleaseThread();
        });
        thread.quitSafely();
    }

    private void runAndWait(Runnable r) {
        CountDownLatch done = new CountDownLatch(1);
        boolean posted = handler.post(() -> {
            try {
                r.run();
            } finally {
                done.countDown();
            }
        });
        // the preview surface can go away after destroy(), when the thread has already quit
        if (!posted) return;
        try {
            done.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private float goal() {
        if (!prefs.getBoolean(Prefs.ENABLED, true)) return 0f;
        if (locked == null) return 1f;
        int where = prefs.getInt(Prefs.WHERE, Prefs.WHERE_EVERYWHERE);
        if (where == Prefs.WHERE_HOME && locked) return 0f;
        if (where == Prefs.WHERE_LOCK && !locked) return 0f;
        return 1f;
    }

    private void onSettingChanged(String key) {
        if (Prefs.IMAGE.equals(key)) {
            changePicture();
        } else if (Prefs.ENABLED.equals(key) || Prefs.WHERE.equals(key)) {
            startTransition();
        } else {
            requestDraw();
        }
    }

    /** Coalesces redraws, so that fast swiping does not queue up old frames. */
    private void requestDraw() {
        handler.removeCallbacks(drawTask);
        handler.post(drawTask);
    }

    private void changePicture() {
        if (!visible || imageStale || target == EGL14.EGL_NO_SURFACE || !makeCurrent()) {
            imageStale = true;
            draw();
            return;
        }
        front = 1 - front;
        loadImage();
        fade = 1f;
        fadeStart = SystemClock.uptimeMillis();
        draw();
        animate();
    }

    private void startTransition() {
        transitionStart = 0;
        if (!visible || target == EGL14.EGL_NO_SURFACE || amount == goal()) return;
        amountFrom = amount;
        transitionStart = SystemClock.uptimeMillis();
        animate();
    }

    private void animate() {
        if (animating) return;
        animating = true;
        Choreographer.getInstance().postFrameCallback(frame);
    }

    private void stopAnimation() {
        if (animating) Choreographer.getInstance().removeFrameCallback(frame);
        animating = false;
        transitionStart = 0;
        fadeStart = 0;
        fade = 0f;
    }

    private void step() {
        if (!animating) return;
        long now = SystemClock.uptimeMillis();
        if (transitionStart != 0) {
            float t = Math.min(1f, (now - transitionStart) / TRANSITION_MS);
            amount = t >= 1f ? goal() : amountFrom + (goal() - amountFrom) * ease(t);
            if (t >= 1f) transitionStart = 0;
        }
        if (fadeStart != 0) {
            float t = Math.min(1f, (now - fadeStart) / FADE_MS);
            fade = 1f - ease(t);
            if (t >= 1f) fadeStart = 0;
        }
        draw();
        if (transitionStart != 0 || fadeStart != 0) {
            Choreographer.getInstance().postFrameCallback(frame);
        } else {
            animating = false;
        }
    }

    private static float ease(float t) {
        return t * t * (3f - 2f * t);
    }

    private boolean initEgl() {
        if (eglContext != EGL14.EGL_NO_CONTEXT) return true;
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return false;
        int[] wanted = {
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE};
        EGLConfig[] found = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) || count[0] == 0) return false;
        config = found[0];
        eglContext = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        return eglContext != EGL14.EGL_NO_CONTEXT;
    }

    private boolean makeCurrent() {
        return EGL14.eglMakeCurrent(display, target, target, eglContext);
    }

    private void releaseTarget() {
        stopAnimation();
        if (target == EGL14.EGL_NO_SURFACE) return;
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        EGL14.eglDestroySurface(display, target);
        target = EGL14.EGL_NO_SURFACE;
    }

    private void draw() {
        if (target == EGL14.EGL_NO_SURFACE || program == 0 || !makeCurrent()) return;
        if (imageStale) {
            loadImage();
            imageStale = false;
            fade = 0f;
            fadeStart = 0;
        }
        int back = 1 - front;

        GLES30.glViewport(0, 0, width, height);
        GLES30.glUseProgram(program);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[back]);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[front]);
        GLES30.glUniform1i(uniform("uImg"), 0);
        GLES30.glUniform1i(uniform("uOld"), 1);
        GLES30.glUniform2f(uniform("uRes"), width, height);
        cropUniform("uCrop", aspects[front]);
        cropUniform("uOldCrop", aspects[back]);
        GLES30.glUniform1f(uniform("uRib"),
                Math.min(width, height) / prefs.getFloat(Prefs.RIBS, Prefs.DEFAULT_RIBS));
        GLES30.glUniform1f(uniform("uRefr"), prefs.getFloat(Prefs.REFRACTION, Prefs.DEFAULT_REFRACTION));
        GLES30.glUniform1f(uniform("uLight"), prefs.getFloat(Prefs.LIGHT, Prefs.DEFAULT_LIGHT));
        GLES30.glUniform1f(uniform("uAmount"), amount);
        GLES30.glUniform1f(uniform("uFade"), fade);
        GLES30.glUniform1f(uniform("uShift"),
                prefs.getBoolean(Prefs.SCROLL, true) ? scroll * width * SCROLL_TRAVEL : 0f);
        GLES30.glUniform1i(uniform("uType"), prefs.getInt(Prefs.TYPE, 0));
        GLES30.glUniform2f(uniform("uTilt"), tiltX, tiltY);
        GLES30.glUniform1f(uniform("uGlint"), prefs.getBoolean(Prefs.GLINT, true) ? 1f : 0f);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        EGL14.eglSwapBuffers(display, target);
    }

    private void cropUniform(String name, float image) {
        float screen = (float) width / height;
        GLES30.glUniform2f(uniform(name),
                image > screen ? screen / image : 1f,
                image > screen ? 1f : image / screen);
    }

    private int uniform(String name) {
        return GLES30.glGetUniformLocation(program, name);
    }

    private static int compile(int type, String source) {
        int shader = GLES30.glCreateShader(type);
        GLES30.glShaderSource(shader, source);
        GLES30.glCompileShader(shader);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) Log.e(TAG, "shader: " + GLES30.glGetShaderInfoLog(shader));
        return shader;
    }

    private int buildProgram() {
        String fragment;
        try (InputStream in = context.getResources().openRawResource(R.raw.glass)) {
            fragment = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, compile(GLES30.GL_VERTEX_SHADER, VERTEX));
        GLES30.glAttachShader(p, compile(GLES30.GL_FRAGMENT_SHADER, fragment));
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) Log.e(TAG, "link: " + GLES30.glGetProgramInfoLog(p));
        return p;
    }

    /** Loads the current picture into the front slot. */
    private void loadImage() {
        String id = Library.current(context);
        Bitmap bitmap = id == null ? null : decode(Library.shown(context, id));
        if (bitmap == null) bitmap = placeholder(width, height);
        aspects[front] = (float) bitmap.getWidth() / bitmap.getHeight();
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[front]);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0);
        bitmap.recycle();
    }

    /** Decodes a picture, no larger than needed to cover the surface. */
    private Bitmap decode(File file) {
        if (!file.exists()) return null;
        try {
            Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                int w = info.getSize().getWidth();
                int h = info.getSize().getHeight();
                float scale = Math.max((float) width / w, (float) height / h);
                scale = Math.min(scale, 4096f / Math.max(w, h));
                if (scale < 1f) {
                    decoder.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
                }
            });
            return b.getConfig() == Bitmap.Config.ARGB_8888 ? b : b.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Exception e) {
            Log.e(TAG, "cannot decode picture", e);
            return null;
        }
    }

    /** Shown until a picture is chosen. */
    private static Bitmap placeholder(int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF0D1B3D, 0xFFD9566B, 0xFFFFB45E, 0xFF241A45},
                new float[]{0f, 0.55f, 0.72f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setColor(0xFFFFF1C9);
        c.drawCircle(w * 0.55f, h * 0.5f, w * 0.28f, p);
        return b;
    }
}
