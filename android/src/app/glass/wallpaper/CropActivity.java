package app.glass.wallpaper;

import android.app.Activity;
import android.app.WallpaperManager;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.Rect;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Locale;

/** Crop, zoom and rotate a picture before it becomes the wallpaper. */
public class CropActivity extends Activity {
    /** Id of the picture to re-edit; absent for a freshly picked one. */
    static final String EXTRA_ID = "id";
    /** True when the picture is for the lock screen only: set as it is, without glass. */
    static final String EXTRA_LOCK = "lock";
    private static final int MAX_SIDE = 4096;
    private static final int ANGLE_RANGE = 450; // tenths of a degree each way

    private CropView crop;
    private Ui.DotSlider angle;
    private TextView angleValue;
    private TextView done;
    private String id;
    private boolean forLock;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        id = getIntent().getStringExtra(EXTRA_ID);
        forLock = getIntent().getBooleanExtra(EXTRA_LOCK, false);
        Rect screen = getWindowManager().getMaximumWindowMetrics().getBounds();
        getWindow().setStatusBarColor(Ui.BLACK);
        getWindow().setNavigationBarColor(Ui.BLACK);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BLACK);
        int pad = Ui.dp(this, 14);
        root.setPadding(pad, pad / 2, pad, pad);

        crop = new CropView(this, (float) screen.width() / screen.height());
        root.addView(crop, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout header = new LinearLayout(this);
        header.addView(Ui.label(this, "Наклон"), new LinearLayout.LayoutParams(0, -2, 1f));
        angleValue = Ui.label(this, "");
        header.addView(angleValue);
        Ui.add(root, header, 8);

        angle = new Ui.DotSlider(this);
        angle.setContentDescription("Наклон");
        angle.setMax(ANGLE_RANGE * 2);
        showAngle(0f);
        angle.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (!fromUser || !crop.ready()) return;
                crop.state.fine = (progress - ANGLE_RANGE) / 10f;
                crop.state.clamp();
                angleValue.setText(angleName(crop.state.fine));
                crop.invalidate();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        Ui.add(root, angle, 0);

        Ui.add(root, Ui.row(
                Ui.button(this, "Повернуть на 90°", false, () -> {
                    if (!crop.ready()) return;
                    crop.state.turn();
                    crop.invalidate();
                }),
                Ui.button(this, "Сбросить", false, () -> {
                    if (!crop.ready()) return;
                    crop.state.reset();
                    showAngle(0f);
                    crop.invalidate();
                })), 8);
        done = Ui.button(this, forLock ? "На блокировку" : "Готово", true, this::save);
        Ui.add(root, Ui.row(Ui.button(this, "Отмена", false, this::finish), done), 8);
        setContentView(root);

        File source = id == null ? Prefs.pickedFile(this) : Library.source(this, id);
        new Thread(() -> load(source)).start();
    }

    private void load(File file) {
        try {
            Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, src) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                int w = info.getSize().getWidth();
                int h = info.getSize().getHeight();
                float scale = (float) MAX_SIDE / Math.max(w, h);
                if (scale < 1f) {
                    decoder.setTargetSize(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)));
                }
            });
            runOnUiThread(() -> crop.setImage(bitmap, this::restore));
        } catch (Exception e) {
            runOnUiThread(() -> {
                Toast.makeText(this, "Не получилось открыть картинку", Toast.LENGTH_SHORT).show();
                finish();
            });
        }
    }

    /** Puts the picture where it was last time. */
    private void restore() {
        crop.state.reset();
        if (id == null) return;
        Library.restoreCrop(this, id, crop.state);
        showAngle(crop.state.fine);
    }

    private void showAngle(float degrees) {
        angle.setProgress(Math.round(degrees * 10) + ANGLE_RANGE);
        angleValue.setText(angleName(degrees));
    }

    private static String angleName(float degrees) {
        return String.format(Locale.US, "%.1f°", degrees);
    }

    private void save() {
        if (!crop.ready()) return;
        done.setEnabled(false);
        Rect screen = getWindowManager().getMaximumWindowMetrics().getBounds();
        Bitmap result = crop.render(screen.width(), screen.height());
        if (forLock) {
            setLockScreen(result);
            return;
        }
        CropState state = crop.state;
        new Thread(() -> {
            try {
                String target = id != null ? id : Library.newId(this);
                File file = Library.cropped(this, target);
                File temp = new File(file.getPath() + ".tmp");
                try (OutputStream out = new FileOutputStream(temp)) {
                    result.compress(Bitmap.CompressFormat.PNG, 100, out);
                }
                if (!temp.renameTo(file)) throw new IllegalStateException("rename failed");
                if (id == null && !Prefs.pickedFile(this).renameTo(Library.source(this, target))) {
                    throw new IllegalStateException("rename failed");
                }
                Library.saveCrop(this, target, state);
                Library.select(this, target);
                runOnUiThread(this::finish);
            } catch (Exception e) {
                runOnUiThread(this::saveFailed);
            }
        }).start();
    }

    /** An ordinary system wallpaper for the lock screen; the home screen keeps the glass. */
    private void setLockScreen(Bitmap picture) {
        new Thread(() -> {
            try {
                WallpaperManager.getInstance(this)
                        .setBitmap(picture, null, true, WallpaperManager.FLAG_LOCK);
                runOnUiThread(() -> {
                    Toast.makeText(this, "Картинка поставлена на экран блокировки", Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(this::saveFailed);
            }
        }).start();
    }

    private void saveFailed() {
        Toast.makeText(this, "Не получилось сохранить", Toast.LENGTH_SHORT).show();
        done.setEnabled(true);
    }
}
