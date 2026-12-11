package app.glass.wallpaper;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.appwidget.AppWidgetManager;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

public class MainActivity extends Activity {
    private static final int PICK_IMAGES = 1;
    private static final int PICK_LOCK_IMAGE = 2;
    private static final String[] TYPES =
            {"Nothing", "Поперёк", "Наискось", "Волна", "Матовое", "Кубики", "Капли"};

    // order matches the Prefs.WHERE_ values
    private static final String[] PLACES = {"Везде", "Рабочий стол", "Блокировка"};

    private final List<TextView> typeButtons = new ArrayList<>();
    private final List<TextView> placeButtons = new ArrayList<>();
    private final List<Runnable> sliderResets = new ArrayList<>();
    private SharedPreferences prefs;
    private GlassRenderer renderer;
    private Ui.Toggle effect;
    private LinearLayout thumbnails;
    private TextView intervalValue;
    private TextView updateButton;
    private Update update;
    // kept in a field: SharedPreferences holds listeners weakly
    private SharedPreferences.OnSharedPreferenceChangeListener listener;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = Prefs.get(this);
        renderer = new GlassRenderer(this);
        listener = (p, key) -> {
            // the effect can be switched from the widget or the tile while we are open
            if (Prefs.ENABLED.equals(key)) effect.setChecked(Prefs.enabled(this));
            if (Prefs.IMAGE.equals(key)) showPictures();
        };

        getWindow().setStatusBarColor(Ui.BLACK);
        getWindow().setNavigationBarColor(Ui.BLACK);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BLACK);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(18), dp(14), dp(24));
        scroll.addView(page);

        Ui.DotTitle title = new Ui.DotTitle(this);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-2, -2);
        titleParams.setMargins(dp(6), 0, 0, dp(16));
        page.addView(title, titleParams);

        // appears only when GitHub has a newer version
        updateButton = Ui.button(this, "", true, this::installUpdate);
        updateButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams updateParams = new LinearLayout.LayoutParams(-1, -2);
        updateParams.bottomMargin = dp(10);
        page.addView(updateButton, updateParams);

        addPreview(page);
        addEffect(page);
        addSliders(page);
        addPictures(page);
        addSlideshow(page);
        addLockScreen(page);
        addGestures(page);

        Ui.add(page, Ui.button(this, "Поставить обои", true, this::setWallpaper), 6);
        Ui.add(page, Ui.row(
                Ui.button(this, "Кнопка в шторку", false, this::addTile),
                Ui.button(this, "Виджет на стол", false, this::addWidget)), 8);

        TextView version = Ui.label(this, "Версия " + Update.installedVersion(this) + " · проверить обновления");
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, dp(14), 0, dp(6));
        version.setOnClickListener(v -> checkForUpdate(true));
        Ui.add(page, version, 6);

        setContentView(scroll);
        checkForUpdate(false);
    }

    /** @param asked true if the user tapped "check", so an answer is expected either way */
    private void checkForUpdate(boolean asked) {
        new Thread(() -> {
            try {
                Update found = Update.check(this);
                runOnUiThread(() -> {
                    update = found;
                    if (found != null) {
                        updateButton.setText("Обновить до версии " + found.version);
                        updateButton.setVisibility(View.VISIBLE);
                    } else if (asked) {
                        toast("У вас последняя версия");
                    }
                });
            } catch (Exception e) {
                if (asked) runOnUiThread(() -> toast("Не получилось связаться с GitHub"));
            }
        }).start();
    }

    private void installUpdate() {
        Update chosen = update;
        if (chosen == null) return;
        updateButton.setEnabled(false);
        updateButton.setText("Скачиваю…");
        new Thread(() -> {
            String error = null;
            try {
                chosen.install(getApplicationContext());
            } catch (Exception e) {
                error = "Не получилось скачать обновление";
            }
            String message = error;
            runOnUiThread(() -> {
                updateButton.setEnabled(true);
                updateButton.setText("Обновить до версии " + chosen.version);
                if (message != null) toast(message);
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs.registerOnSharedPreferenceChangeListener(listener);
        effect.setChecked(Prefs.enabled(this));
        showPictures();
    }

    @Override
    protected void onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        renderer.destroy();
        super.onDestroy();
    }

    // ---- sections ----

    /** Live preview with the same proportions as the screen. */
    private void addPreview(LinearLayout page) {
        Rect screen = getWindowManager().getMaximumWindowMetrics().getBounds();
        int height = dp(400);
        int width = Math.round((float) height * screen.width() / screen.height());

        TextureView view = new TextureView(this);
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(20));
            }
        });
        view.setClipToOutline(true);
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            private Surface surface;

            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
                surface = new Surface(texture);
                renderer.setSurface(surface, w, h);
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {
                renderer.setSurface(surface, w, h);
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
                renderer.releaseSurface();
                surface.release();
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture texture) {
            }
        });

        FrameLayout box = new FrameLayout(this);
        box.addView(view, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        LinearLayout card = Ui.card(page);
        card.addView(box, new LinearLayout.LayoutParams(-1, height));
    }

    private void addEffect(LinearLayout page) {
        LinearLayout card = Ui.card(page);
        effect = Ui.toggle(card, "Эффект стекла", null);
        effect.setChecked(Prefs.enabled(this));
        effect.setOnCheckedChangeListener((v, on) -> Prefs.setEnabled(this, on));

        Ui.add(card, Ui.label(this, "Тип стекла"), 18);
        for (int start = 0; start < TYPES.length; start += 4) {
            View[] cells = new View[4];
            for (int i = 0; i < 4; i++) {
                int type = start + i;
                if (type < TYPES.length) {
                    TextView b = Ui.button(this, TYPES[type], false, () -> chooseType(type));
                    b.setTextSize(13);
                    b.setPadding(dp(2), 0, dp(2), 0);
                    typeButtons.add(b);
                    cells[i] = b;
                } else {
                    cells[i] = new View(this);
                }
            }
            Ui.add(card, Ui.row(cells), 8);
        }
        showType();

        Ui.add(card, Ui.label(this, "Где показывать стекло"), 18);
        View[] places = new View[PLACES.length];
        for (int i = 0; i < PLACES.length; i++) {
            int where = i;
            TextView b = Ui.button(this, PLACES[i], false, () -> {
                prefs.edit().putInt(Prefs.WHERE, where).apply();
                showPlace();
            });
            b.setTextSize(13);
            b.setPadding(dp(2), 0, dp(2), 0);
            placeButtons.add(b);
            places[i] = b;
        }
        Ui.add(card, Ui.row(places), 8);
        showPlace();
    }

    private void showPlace() {
        int chosen = prefs.getInt(Prefs.WHERE, Prefs.WHERE_EVERYWHERE);
        for (int i = 0; i < placeButtons.size(); i++) Ui.style(placeButtons.get(i), i == chosen);
    }

    private void chooseType(int type) {
        prefs.edit().putInt(Prefs.TYPE, type).apply();
        showType();
    }

    private void showType() {
        int chosen = prefs.getInt(Prefs.TYPE, 0);
        for (int i = 0; i < typeButtons.size(); i++) Ui.style(typeButtons.get(i), i == chosen);
    }

    private void addSliders(LinearLayout page) {
        LinearLayout card = Ui.card(page);
        slider(card, "Частота", Prefs.RIBS, 8f, 80f, Prefs.DEFAULT_RIBS, 10,
                v -> String.format(Locale.US, "%.1f", v));
        slider(card, "Преломление", Prefs.REFRACTION, 0f, 2f, Prefs.DEFAULT_REFRACTION, 100,
                v -> Math.round(v * 100) + "%");
        slider(card, "Блики и тени", Prefs.LIGHT, 0f, 2f, Prefs.DEFAULT_LIGHT, 100,
                v -> Math.round(v * 100) + "%");
        Ui.add(card, Ui.button(this, "Сбросить", false,
                () -> sliderResets.forEach(Runnable::run)), 6);
    }

    private void slider(LinearLayout parent, String title, String key, float min, float max,
                        float def, int steps, Function<Float, String> format) {
        TextView value = Ui.label(this, "");
        LinearLayout header = new LinearLayout(this);
        header.addView(Ui.label(this, title), new LinearLayout.LayoutParams(0, -2, 1f));
        header.addView(value);

        Ui.DotSlider bar = new Ui.DotSlider(this);
        bar.setContentDescription(title);
        bar.setMax(Math.round((max - min) * steps));
        float current = prefs.getFloat(key, def);
        bar.setProgress(Math.round((current - min) * steps));
        value.setText(format.apply(current));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (!fromUser) return;
                float v = min + (float) progress / steps;
                value.setText(format.apply(v));
                prefs.edit().putFloat(key, v).apply();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        sliderResets.add(() -> {
            bar.setProgress(Math.round((def - min) * steps));
            value.setText(format.apply(def));
            prefs.edit().putFloat(key, def).apply();
        });
        Ui.add(parent, header, 4);
        Ui.add(parent, bar, 0);
    }

    private void addPictures(LinearLayout page) {
        LinearLayout card = Ui.card(page);
        card.addView(Ui.label(this, "Картинки"));
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        thumbnails = new LinearLayout(this);
        strip.addView(thumbnails);
        Ui.add(card, strip, 10);
        Ui.add(card, Ui.row(
                Ui.button(this, "Кадрировать", false, this::editCrop),
                Ui.button(this, "Удалить", false, this::deleteCurrent)), 12);
    }

    private void showPictures() {
        thumbnails.removeAllViews();
        Rect screen = getWindowManager().getMaximumWindowMetrics().getBounds();
        int height = dp(112);
        int width = Math.round((float) height * screen.width() / screen.height());
        String current = Library.current(this);

        List<ImageView> views = new ArrayList<>();
        List<String> ids = Library.ids(this);
        for (String id : ids) {
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(Ui.shape(Ui.LINE, dp(12)));
            image.setClipToOutline(true);
            if (id.equals(current)) {
                GradientDrawable border = Ui.shape(0, dp(12));
                border.setStroke(dp(3), Ui.RED);
                image.setForeground(border);
            }
            image.setContentDescription("Картинка");
            image.setOnClickListener(v -> Library.select(this, id));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
            p.rightMargin = dp(8);
            thumbnails.addView(image, p);
            views.add(image);
        }

        TextView add = Ui.text(this, "+", 28, Ui.TEXT);
        add.setGravity(Gravity.CENTER);
        GradientDrawable outline = Ui.shape(0, dp(12));
        outline.setStroke(dp(1), Ui.DIM, dp(4), dp(4));
        add.setBackground(outline);
        add.setContentDescription("Добавить картинки");
        add.setOnClickListener(v -> pickImages());
        thumbnails.addView(add, new LinearLayout.LayoutParams(width, height));

        new Thread(() -> {
            for (int i = 0; i < ids.size(); i++) {
                ImageView view = views.get(i);
                Bitmap small = thumbnail(ids.get(i), height);
                if (small != null) runOnUiThread(() -> view.setImageBitmap(small));
            }
        }).start();
    }

    private Bitmap thumbnail(String id, int height) {
        try {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(Library.shown(this, id)),
                    (decoder, info, source) -> {
                        float scale = (float) height / info.getSize().getHeight();
                        if (scale < 1f) {
                            decoder.setTargetSize(
                                    Math.max(1, Math.round(info.getSize().getWidth() * scale)), height);
                        }
                    });
        } catch (Exception e) {
            return null;
        }
    }

    private void addSlideshow(LinearLayout page) {
        LinearLayout card = Ui.card(page);
        LinearLayout header = new LinearLayout(this);
        header.addView(Ui.label(this, "Смена картинок"), new LinearLayout.LayoutParams(0, -2, 1f));
        intervalValue = Ui.label(this, "");
        header.addView(intervalValue);
        card.addView(header);

        Ui.DotSlider bar = new Ui.DotSlider(this);
        bar.setContentDescription("Как часто менять картинку");
        bar.setMax(Library.INTERVALS.length - 1);
        int minutes = prefs.getInt(Prefs.INTERVAL, 0);
        int index = 0;
        for (int i = 0; i < Library.INTERVALS.length; i++) {
            if (Library.INTERVALS[i] == minutes) index = i;
        }
        bar.setProgress(index);
        intervalValue.setText(intervalName(minutes));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (fromUser) intervalValue.setText(intervalName(Library.INTERVALS[progress]));
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            // saved on release, so that dragging past short values changes nothing
            @Override
            public void onStopTrackingTouch(SeekBar s) {
                prefs.edit()
                        .putInt(Prefs.INTERVAL, Library.INTERVALS[s.getProgress()])
                        .putLong(Prefs.SHOWN_SINCE, System.currentTimeMillis())
                        .apply();
                if (Library.ids(MainActivity.this).size() < 2) toast("Добавьте хотя бы две картинки");
            }
        });
        Ui.add(card, bar, 6);
        Ui.add(card, Ui.button(this, "Следующая сейчас", false, () -> {
            if (Library.ids(this).size() < 2) {
                toast("Добавьте хотя бы две картинки");
            } else {
                Library.next(this);
            }
        }), 8);
    }

    private void addLockScreen(LinearLayout page) {
        LinearLayout card = Ui.card(page);
        card.addView(Ui.label(this, "Экран блокировки"));
        Ui.add(card, Ui.text(this,
                "Можно поставить отдельную обычную картинку, без стекла", 12, Ui.DIM), 6);
        Ui.add(card, Ui.row(
                Ui.button(this, "Своя картинка", false, this::pickLockImage),
                // applying the live wallpaper to both screens brings the glass back
                Ui.button(this, "Вернуть стекло", false, this::setWallpaper)), 10);
    }

    private void pickLockImage() {
        Intent pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
        pick.setType("image/*");
        startActivityForResult(pick, PICK_LOCK_IMAGE);
    }

    private static String intervalName(int minutes) {
        if (minutes == 0) return "выкл";
        if (minutes < 60) return minutes + " мин";
        if (minutes < 1440) return minutes / 60 + " ч";
        return minutes / 1440 + " дн";
    }

    private void addGestures(LinearLayout page) {
        LinearLayout card = Ui.card(page);
        setting(card, "Двойной тап по обоям", "Включает и выключает стекло", Prefs.DOUBLE_TAP);
        View gap = new View(this);
        card.addView(gap, new LinearLayout.LayoutParams(-1, dp(16)));
        setting(card, "Движение при перелистывании", "Стекло плывёт вслед за рабочими столами", Prefs.SCROLL);
    }

    private void setting(LinearLayout card, String title, String subtitle, String key) {
        Ui.Toggle toggle = Ui.toggle(card, title, subtitle);
        toggle.setChecked(prefs.getBoolean(key, true));
        toggle.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean(key, on).apply());
    }

    // ---- actions ----

    private void pickImages() {
        Intent pick = new Intent(MediaStore.ACTION_PICK_IMAGES);
        pick.setType("image/*");
        pick.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, Math.min(30, MediaStore.getPickImagesMaxLimit()));
        startActivityForResult(pick, PICK_IMAGES);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == PICK_LOCK_IMAGE) {
            Uri uri = data.getData();
            if (uri != null) new Thread(() -> importOne(uri, true)).start();
            return;
        }
        if (request != PICK_IMAGES) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.size() == 1) {
            new Thread(() -> importOne(uris.get(0), false)).start();
        } else if (!uris.isEmpty()) {
            new Thread(() -> importMany(uris)).start();
        }
    }

    /** A single picture goes straight to the crop screen. */
    private void importOne(Uri uri, boolean forLock) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            Files.copy(in, Prefs.pickedFile(this).toPath(), StandardCopyOption.REPLACE_EXISTING);
            runOnUiThread(() -> startActivity(
                    new Intent(this, CropActivity.class).putExtra(CropActivity.EXTRA_LOCK, forLock)));
        } catch (Exception e) {
            runOnUiThread(() -> toast("Не получилось открыть картинку"));
        }
    }

    /** Several pictures are added centred; each can be cropped later. */
    private void importMany(List<Uri> uris) {
        // we keep our own copies: access to the picked files does not survive a reboot
        String first = null;
        int added = 0;
        for (Uri uri : uris) {
            String id = Library.newId(this);
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                Files.copy(in, Library.source(this, id).toPath());
                if (first == null) first = id;
                added++;
            } catch (Exception e) {
                Library.source(this, id).delete();
            }
        }
        String show = first;
        int count = added;
        runOnUiThread(() -> {
            if (show != null) Library.select(this, show);
            showPictures();
            toast("Добавлено: " + count);
        });
    }

    private void editCrop() {
        String id = Library.current(this);
        if (id == null) {
            toast("Сначала добавьте картинку");
        } else {
            startActivity(new Intent(this, CropActivity.class).putExtra(CropActivity.EXTRA_ID, id));
        }
    }

    private void deleteCurrent() {
        String id = Library.current(this);
        if (id == null) return;
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setMessage("Удалить выбранную картинку из приложения? В галерее она останется.")
                .setPositiveButton("Удалить", (d, w) -> {
                    Library.remove(this, id);
                    showPictures();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    /**
     * Android asks "home screen or lock screen too" only when the wallpaper is being
     * replaced. If ours is already set, reset it first so the question comes up again.
     */
    private void setWallpaper() {
        WallpaperManager manager = WallpaperManager.getInstance(this);
        WallpaperInfo current = manager.getWallpaperInfo();
        if (current == null || !getPackageName().equals(current.getPackageName())) {
            openWallpaperPreview();
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setMessage("«Стекло» уже стоит обоями. Чтобы Android снова спросил, где их применить, "
                        + "обои сначала сбросятся на стандартные, в том числе на экране блокировки.")
                .setPositiveButton("Продолжить", (d, w) -> {
                    try {
                        manager.clear(WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK);
                        openWallpaperPreview();
                    } catch (IOException e) {
                        toast("Не получилось сбросить обои");
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void openWallpaperPreview() {
        startActivity(new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        new ComponentName(this, GlassWallpaperService.class)));
    }

    private void addTile() {
        getSystemService(StatusBarManager.class).requestAddTileService(
                new ComponentName(this, GlassTileService.class),
                getString(R.string.app_name),
                Icon.createWithResource(this, R.drawable.ic_tile),
                getMainExecutor(),
                result -> {
                    if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                        toast("Кнопка уже в шторке");
                    } else if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                        toast("Кнопка добавлена");
                    }
                });
    }

    private void addWidget() {
        AppWidgetManager manager = getSystemService(AppWidgetManager.class);
        if (!manager.isRequestPinAppWidgetSupported()
                || !manager.requestPinAppWidget(new ComponentName(this, GlassWidget.class), null, null)) {
            toast("Добавьте виджет «Стекло» вручную: долгое нажатие на рабочем столе");
        }
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private int dp(float value) {
        return Ui.dp(this, value);
    }
}
