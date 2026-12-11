package app.glass.wallpaper;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Widgets in the Nothing OS style: black, white, one red accent, dots. */
final class Ui {
    static final int BLACK = 0xFF000000;
    static final int CARD = 0xFF1B1B1D;
    static final int LINE = 0xFF3A3A3D;
    static final int TEXT = 0xFFF2F2F2;
    static final int DIM = 0xFF8E8E93;
    static final int RED = 0xFFD71921;

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable shape(int fill, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(radius);
        return d;
    }

    static TextView text(Context c, String value, float size, int color) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    /** Small spaced capitals used as section headers. */
    static TextView label(Context c, String value) {
        TextView t = text(c, value, 12, DIM);
        t.setTypeface(Typeface.MONOSPACE);
        t.setAllCaps(true);
        t.setLetterSpacing(0.12f);
        return t;
    }

    static LinearLayout card(LinearLayout parent) {
        Context c = parent.getContext();
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(CARD, dp(c, 24)));
        card.setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(c, 10);
        parent.addView(card, p);
        return card;
    }

    /** Pill button: filled white when primary, outlined otherwise. */
    static TextView button(Context c, String value, boolean primary, Runnable action) {
        TextView b = text(c, value, 14, primary ? BLACK : TEXT);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        style(b, primary);
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    static void style(TextView b, boolean filled) {
        Context c = b.getContext();
        GradientDrawable pill = shape(filled ? TEXT : 0x00000000, dp(c, 100));
        if (!filled) pill.setStroke(dp(c, 1), LINE);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55888888), pill,
                shape(0xFFFFFFFF, dp(c, 100))));
        b.setTextColor(filled ? BLACK : TEXT);
    }

    /** Buttons of equal width side by side. */
    static LinearLayout row(View... views) {
        Context c = views[0].getContext();
        LinearLayout row = new LinearLayout(c);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) p.leftMargin = dp(c, 8);
            row.addView(views[i], p);
        }
        return row;
    }

    static void add(LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(parent.getContext(), topDp);
        parent.addView(child, p);
    }

    /** Title with a switch on the right; the whole row is clickable. */
    static Toggle toggle(LinearLayout parent, String title, String subtitle) {
        Context c = parent.getContext();
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(c, title, 16, TEXT));
        if (subtitle != null) texts.addView(text(c, subtitle, 12, DIM));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        Toggle toggle = new Toggle(c);
        toggle.setContentDescription(title);
        row.addView(toggle, new LinearLayout.LayoutParams(dp(c, 52), dp(c, 30)));
        row.setOnClickListener(v -> toggle.toggle());
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return toggle;
    }

    static final class Toggle extends CompoundButton {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Toggle(Context c) {
            super(c);
        }

        @Override
        public void setChecked(boolean checked) {
            super.setChecked(checked);
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(dp(getContext(), 52), dp(getContext(), 30));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float h = getHeight();
            paint.setColor(isChecked() ? RED : LINE);
            canvas.drawRoundRect(0, 0, getWidth(), h, h / 2, h / 2, paint);
            paint.setColor(TEXT);
            canvas.drawCircle(isChecked() ? getWidth() - h / 2 : h / 2, h / 2, h / 2 - dp(getContext(), 4), paint);
        }
    }

    /** Slider drawn as a row of dots with a red knob. */
    static final class DotSlider extends SeekBar {
        private static final int DOTS = 30;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        DotSlider(Context c) {
            super(c);
            setThumb(null);
            setBackground(null);
            setPadding(dp(c, 10), 0, dp(c, 10), 0);
        }

        @Override
        public synchronized void setProgress(int progress) {
            super.setProgress(progress);
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            boolean handled = super.onTouchEvent(e);
            invalidate();
            return handled;
        }

        @Override
        protected synchronized void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), dp(getContext(), 36));
        }

        @Override
        protected synchronized void onDraw(Canvas canvas) {
            float left = getPaddingLeft();
            float span = getWidth() - getPaddingRight() - left;
            float y = getHeight() / 2f;
            float done = getMax() == 0 ? 0 : (float) getProgress() / getMax();
            for (int i = 0; i < DOTS; i++) {
                float at = (float) i / (DOTS - 1);
                paint.setColor(at <= done ? TEXT : LINE);
                canvas.drawCircle(left + span * at, y, dp(getContext(), 2.5f), paint);
            }
            paint.setColor(RED);
            canvas.drawCircle(left + span * done, y, dp(getContext(), 9), paint);
        }
    }

    /** The app name in a dot matrix font. */
    static final class DotTitle extends View {
        // С Т Е К Л О, 5 x 7 dots each
        private static final String[][] GLYPHS = {
                {".###.", "#...#", "#....", "#....", "#....", "#...#", ".###."},
                {"#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."},
                {"#####", "#....", "#....", "####.", "#....", "#....", "#####"},
                {"#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"},
                {"..###", ".#..#", ".#..#", ".#..#", ".#..#", ".#..#", "#...#"},
                {".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
        };
        private static final float CELL = 5f; // dp
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        DotTitle(Context c) {
            super(c);
            setContentDescription("Стекло");
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(dp(getContext(), CELL * (GLYPHS.length * 6 + 2)), dp(getContext(), CELL * 7));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cell = getHeight() / 7f;
            paint.setColor(TEXT);
            for (int g = 0; g < GLYPHS.length; g++) {
                for (int y = 0; y < 7; y++) {
                    for (int x = 0; x < 5; x++) {
                        if (GLYPHS[g][y].charAt(x) == '#') {
                            canvas.drawCircle((g * 6 + x + 0.5f) * cell, (y + 0.5f) * cell, cell * 0.42f, paint);
                        }
                    }
                }
            }
            paint.setColor(RED);
            canvas.drawCircle((GLYPHS.length * 6 + 0.8f) * cell, 6.2f * cell, cell * 0.8f, paint);
        }
    }
}
