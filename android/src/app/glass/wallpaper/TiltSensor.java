package app.glass.wallpaper;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/** Tells the renderer how the phone is held. Switched on only while somebody is looking. */
final class TiltSensor implements SensorEventListener {
    private static final float GRAVITY = 9.81f;

    private final SensorManager manager;
    private final Sensor sensor;
    private final GlassRenderer renderer;
    private boolean running;
    private boolean first;
    private float x, y;

    TiltSensor(Context context, GlassRenderer renderer) {
        this.renderer = renderer;
        manager = context.getSystemService(SensorManager.class);
        Sensor gravity = manager.getDefaultSensor(Sensor.TYPE_GRAVITY);
        sensor = gravity != null ? gravity : manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    }

    void set(boolean on) {
        if (on == running || sensor == null) return;
        running = on;
        if (on) {
            first = true;
            manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
        } else {
            manager.unregisterListener(this);
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        // the neutral position is a phone held upright and leaned back a little
        float toX = clamp(event.values[0] / GRAVITY * 1.8f);
        float toY = clamp((event.values[1] / GRAVITY - 0.7f) * 1.6f);
        float step = first ? 1f : 0.18f; // smooths out shaky hands
        first = false;
        x += (toX - x) * step;
        y += (toY - y) * step;
        renderer.setTilt(x, y);
    }

    @Override
    public void onAccuracyChanged(Sensor s, int accuracy) {
    }

    private static float clamp(float v) {
        return Math.max(-1f, Math.min(1f, v));
    }
}
