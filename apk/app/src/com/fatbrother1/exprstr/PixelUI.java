package com.fatbrother1.exprstr;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * KLDA-style pixel widgets (palette, backdrop dots, panels, chips, text).
 * Colors and proportions mirror the KLDA 3.2.5 dashboard theme.
 */
public final class PixelUI {
    private PixelUI() {}

    public static final class Palette {
        public int bg, bgDot, paper, paperAlt, ink, muted, subtle, border, shadow;
        public int coral, teal, yellow, lilac, sky;
        public int heroText, heroSub, heroDevice;
        public int safety, safetyText, managerText, chainText;
        public int logInner, log, statusOffBg, statusOffFg, accent;
        public int runBg, runFg;
        public int tempLabel, tempValue, tempSub, kernLabel, kernValue, kernSub;
        public int okBg, okFg, warnBg, warnFg, selectBg;
        public boolean dark;
    }

    public static Palette darkPalette() {
        Palette p = new Palette();
        p.dark = true;
        p.bg = 0xff14111e; p.bgDot = 0xff1f1a2e; p.paper = 0xff211c33; p.paperAlt = 0xff2a2440;
        p.ink = 0xfff4ecd8; p.muted = 0xffb3a796; p.subtle = 0xff847a93;
        p.border = 0xff5b4f8c; p.shadow = 0xff060410;
        p.coral = 0xffe0604f; p.teal = 0xff2a9c87; p.yellow = 0xffd9a43a;
        p.lilac = 0xff4c3f7a; p.sky = 0xff274b66;
        p.heroText = 0xfffff3e0; p.heroSub = 0xffffd8cc; p.heroDevice = 0xfff0c0b2;
        p.safety = 0xff0d0a16; p.safetyText = 0xfff0e6d0;
        p.managerText = 0xffede4ff; p.chainText = 0xffd8ecff;
        p.logInner = 0xff0e0c17; p.log = 0xffa8f0b8;
        p.statusOffBg = 0xff3a3350; p.statusOffFg = 0xfffff6e3;
        p.accent = 0xffc9d4ff;
        p.runBg = 0xfff2e9d6; p.runFg = 0xff1a1428;
        p.tempLabel = 0xffbdebe3; p.tempValue = 0xfff0fffb; p.tempSub = 0xffcdede8;
        p.kernLabel = 0xffffe9a6; p.kernValue = 0xfffff4cf; p.kernSub = 0xffffe9a6;
        p.okBg = 0xff1f4d3c; p.okFg = 0xff9fe0bd;
        p.warnBg = 0xff5a4318; p.warnFg = 0xffffd98a;
        p.selectBg = 0xff463a72;
        return p;
    }

    public static Palette lightPalette() {
        Palette p = new Palette();
        p.dark = false;
        p.bg = 0xfff2e4c9; p.bgDot = 0xffdfccaa; p.paper = 0xfffff8e9; p.paperAlt = 0xfff5e9d0;
        p.ink = 0xff2b2136; p.muted = 0xff6e5c66; p.subtle = 0xff9a8874;
        p.border = 0xff2b2136; p.shadow = 0xff2b2136;
        p.coral = 0xffe85a4f; p.teal = 0xff2fa58f; p.yellow = 0xfff2b33d;
        p.lilac = 0xffcbb7f5; p.sky = 0xffa6d3f2;
        p.heroText = 0xfffff6e3; p.heroSub = 0xffffe1d3; p.heroDevice = 0xffffd2c2;
        p.safety = 0xff2b2136; p.safetyText = 0xfff5ead3;
        p.managerText = 0xff2c1e4a; p.chainText = 0xff10344a;
        p.logInner = 0xff1d1828; p.log = 0xffa8f0b8;
        p.statusOffBg = 0xff2b2136; p.statusOffFg = 0xfffff6e3;
        p.accent = 0xff4a5bc4;
        p.runBg = 0xff2b2136; p.runFg = 0xfffff6e3;
        p.tempLabel = 0xff0e4a41; p.tempValue = 0xff07332c; p.tempSub = 0xff1a6b5e;
        p.kernLabel = 0xff6b4a00; p.kernValue = 0xff3d2b00; p.kernSub = 0xff8a6400;
        p.okBg = 0xffcdeedf; p.okFg = 0xff1f6b4a;
        p.warnBg = 0xffffe4b0; p.warnFg = 0xff7a4b00;
        p.selectBg = 0xffe7ddfb;
        return p;
    }

    private static Typeface sFont;

    public static Typeface font(Context c) {
        if (sFont == null) {
            try {
                sFont = Typeface.createFromAsset(c.getAssets(), "ark_pixel.ttf");
            } catch (Throwable t) {
                sFont = Typeface.MONOSPACE;
            }
        }
        return sFont;
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static float dpf(Context c, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold, float letterEm) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTypeface(font(c), bold ? Typeface.BOLD : Typeface.NORMAL);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (letterEm != 0f) t.setLetterSpacing(letterEm);
        t.setLineSpacing(0f, 1.12f);
        return t;
    }

    public static GradientDrawable faceBg(int face, int border, float borderPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(face);
        if (borderPx > 0f) g.setStroke(Math.max(1, Math.round(borderPx)), border);
        return g;
    }

    public static TextView chip(Context c, String text, int face, int border, int textColor,
                                float sp, float borderDp) {
        TextView t = text(c, text, sp, textColor, false, 0f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 9), dp(c, 4), dp(c, 9), dp(c, 5));
        t.setBackground(faceBg(face, border, dpf(c, borderDp)));
        return t;
    }

    /** Pixel panel: hard drop shadow + flat face + 4-bar pixel border. */
    public static class Panel extends LinearLayout {
        public int face, border, shadow;
        public float shadowOffDp = 3f;
        public float borderDp = 2f;
        private final Paint paint = new Paint();

        public Panel(Context c, int face, int border, int shadow) {
            super(c);
            this.face = face;
            this.border = border;
            this.shadow = shadow;
            setWillNotDraw(false);
            setOrientation(VERTICAL);
        }

        public void setColors(int face, int border, int shadow) {
            this.face = face;
            this.border = border;
            this.shadow = shadow;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            float off = shadowOffDp * d;
            float bw = borderDp * d;
            float w = getWidth() - off;
            float h = getHeight() - off;
            if (w <= 0 || h <= 0) return;
            paint.setAntiAlias(false);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(shadow);
            canvas.drawRect(off, off, off + w, off + h, paint);
            paint.setColor(face);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setColor(border);
            canvas.drawRect(0, 0, w, bw, paint);
            canvas.drawRect(0, h - bw, w, h, paint);
            canvas.drawRect(0, 0, bw, h, paint);
            canvas.drawRect(w - bw, 0, w, h, paint);
        }
    }

    /** Staggered pixel-dot backdrop (3dp dots on a 24dp grid). */
    public static class BackdropDrawable extends Drawable {
        private final float density;
        private int bgColor, dotColor;
        private final Paint paint = new Paint();

        public BackdropDrawable(Context c, int bgColor, int dotColor) {
            this.density = c.getResources().getDisplayMetrics().density;
            this.bgColor = bgColor;
            this.dotColor = dotColor;
        }

        public void setColors(int bg, int dot) {
            bgColor = bg;
            dotColor = dot;
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            paint.setAntiAlias(false);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(bgColor);
            canvas.drawRect(b, paint);
            float step = 24f * density;
            float sq = 3f * density;
            paint.setColor(dotColor);
            int row = 0;
            for (float y = step * 0.25f; y < b.height(); y += step, row++) {
                float startX = (row % 2 == 0) ? 0f : step * 0.5f;
                for (float x = startX; x < b.width(); x += step) {
                    canvas.drawRect(b.left + x, b.top + y, b.left + x + sq, b.top + y + sq, paint);
                }
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) {}
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
