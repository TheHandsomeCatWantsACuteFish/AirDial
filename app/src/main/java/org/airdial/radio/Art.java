package org.airdial.radio;

import android.content.Context;
import android.graphics.*;
import android.view.View;

import java.util.Random;

/** Resolution-independent artwork and controls. Everything here is drawn locally. */
final class Art {
    static final int PAPER = 0xfffaf9f4,
            INK = 0xff152f30,
            MUTED = 0xff667777,
            ORANGE = 0xffff7843,
            ACCENT = 0xffc84820,
            CREAM = 0xfffff9e9;

    enum Glyph {
        BRAND,
        SEARCH,
        TIMER,
        PLUS,
        PLAY,
        PAUSE,
        PREV,
        NEXT,
        LIKE,
        STARRED,
        SWITCH_STREAM,
        GLOBE,
        HISTORY,
        RADIO,
        LIST,
        SHUFFLE,
        BACK,
        CLOSE,
        DOWN,
        MORE,
        WAVE
    }

    static final class Icon extends View {
        Glyph glyph;
        int color, size;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path a = new Path();

        Icon(Context context) {
            this(context, Glyph.RADIO, INK, 24);
        }

        Icon(Context context, Glyph glyph, int color, int dp) {
            super(context);
            this.glyph = glyph;
            this.color = color;
            this.size = Math.round(dp * getResources().getDisplayMetrics().density);
        }

        void set(Glyph shape, int tint) {
            if (glyph == shape && color == tint) return;
            glyph = shape;
            color = tint;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float f = size / 24f;
            c.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
            c.scale(f, f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(1.9f);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            a.rewind();
            switch (glyph) {
                case BRAND:
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(ORANGE);
                    c.drawCircle(12, 3, 2.65f, p);
                    p.setColor(color);
                    p.setStrokeWidth(2.8f);
                    for (int i = 0; i < 5; i++) {
                        int d = Math.abs(i - 2);
                        c.drawLine(2 + i * 5, d == 1 ? 8 : 11, 2 + i * 5, 22 - d * 3.5f, p);
                    }
                    break;
                case SEARCH:
                    c.drawCircle(10.7f, 10.5f, 7.6f, p);
                    c.drawLine(16.2f, 16, 21, 21, p);
                    break;
                case TIMER:
                    a.moveTo(20.8f, 14.8f);
                    a.cubicTo(17.6f, 24.8f, 2.8f, 22.2f, 2.8f, 12.1f);
                    a.cubicTo(2.8f, 7.5f, 6, 4, 10, 3.2f);
                    a.cubicTo(6.8f, 10.7f, 13, 17.8f, 20.8f, 14.8f);
                    a.close();
                    c.drawPath(a, p);
                    c.drawLine(17.8f, 3, 17.8f, 9, p);
                    c.drawLine(14.8f, 6, 20.8f, 6, p);
                    break;
                case PLUS:
                    c.drawLine(12, 4, 12, 20, p);
                    c.drawLine(4, 12, 20, 12, p);
                    break;
                case PLAY:
                    p.setStyle(Paint.Style.FILL_AND_STROKE);
                    a.moveTo(6.5f, 4);
                    a.lineTo(19.5f, 12);
                    a.lineTo(6.5f, 20);
                    a.close();
                    c.drawPath(a, p);
                    break;
                case PAUSE:
                    p.setStrokeWidth(4.5f);
                    c.drawLine(8, 5.5f, 8, 18.5f, p);
                    c.drawLine(16, 5.5f, 16, 18.5f, p);
                    break;
                case PREV:
                case NEXT:
                    if (glyph == Glyph.PREV) {
                        c.translate(24, 0);
                        c.scale(-1, 1);
                    }
                    p.setStyle(Paint.Style.FILL_AND_STROKE);
                    a.moveTo(5.3f, 5);
                    a.lineTo(15.7f, 12);
                    a.lineTo(5.3f, 19);
                    a.close();
                    c.drawPath(a, p);
                    p.setStrokeWidth(2.8f);
                    c.drawLine(19, 5, 19, 19, p);
                    break;
                case LIKE:
                case STARRED:
                    if (glyph == Glyph.STARRED) p.setStyle(Paint.Style.FILL_AND_STROKE);
                    a.moveTo(12, 20.3f);
                    a.cubicTo(8, 17.1f, 2.5f, 13.3f, 2.5f, 8.8f);
                    a.cubicTo(2.5f, 3.1f, 9.2f, 1.6f, 12, 6.7f);
                    a.cubicTo(14.8f, 1.6f, 21.5f, 3.1f, 21.5f, 8.8f);
                    a.cubicTo(21.5f, 13.3f, 16, 17.1f, 12, 20.3f);
                    c.drawPath(a, p);
                    break;
                case SWITCH_STREAM:
                    a.moveTo(3, 7.5f);
                    a.lineTo(20.5f, 7.5f);
                    a.moveTo(17, 4);
                    a.lineTo(20.5f, 7.5f);
                    a.lineTo(17, 11);
                    a.moveTo(21, 16.5f);
                    a.lineTo(3.5f, 16.5f);
                    a.moveTo(7, 13);
                    a.lineTo(3.5f, 16.5f);
                    a.lineTo(7, 20);
                    c.drawPath(a, p);
                    break;
                case GLOBE:
                    c.drawCircle(12, 12, 9.4f, p);
                    c.drawOval(8, 2.6f, 16, 21.4f, p);
                    c.drawLine(3, 12, 21, 12, p);
                    break;
                case HISTORY:
                    c.drawArc(3, 3, 21, 21, 185, 325, false, p);
                    c.drawLine(2.5f, 5.5f, 2.5f, 11, p);
                    c.drawLine(2.5f, 11, 7.7f, 11, p);
                    c.drawLine(12, 7.5f, 12, 12, p);
                    c.drawLine(12, 12, 15.6f, 14, p);
                    break;
                case RADIO:
                    c.drawRoundRect(2.5f, 7, 21.5f, 20.5f, 3, 3, p);
                    c.drawLine(4, 7, 18, 2, p);
                    c.drawCircle(9, 14, 3.1f, p);
                    c.drawLine(15.5f, 12, 18, 12, p);
                    c.drawLine(15.5f, 16, 18, 16, p);
                    break;
                case LIST:
                    for (int j = 5; j <= 19; j += 7) {
                        c.drawLine(3, j, 4, j, p);
                        c.drawLine(9, j, 21, j, p);
                    }
                    break;
                case SHUFFLE:
                    a.moveTo(3, 6);
                    a.cubicTo(12, 6, 11, 18, 20, 18);
                    a.moveTo(17, 15);
                    a.lineTo(20, 18);
                    a.lineTo(17, 21);
                    a.moveTo(3, 18);
                    a.quadTo(7, 18, 9, 14.5f);
                    a.moveTo(13, 9);
                    a.quadTo(15, 6, 20, 6);
                    a.moveTo(17, 3);
                    a.lineTo(20, 6);
                    a.lineTo(17, 9);
                    c.drawPath(a, p);
                    break;
                case BACK:
                    a.moveTo(15, 5);
                    a.lineTo(8, 12);
                    a.lineTo(15, 19);
                    c.drawPath(a, p);
                    break;
                case DOWN:
                    a.moveTo(6, 9);
                    a.lineTo(12, 15);
                    a.lineTo(18, 9);
                    c.drawPath(a, p);
                    break;
                case CLOSE:
                    c.drawLine(6, 6, 18, 18, p);
                    c.drawLine(6, 18, 18, 6, p);
                    break;
                case MORE:
                    p.setStyle(Paint.Style.FILL);
                    for (int x = 4; x <= 20; x += 8) c.drawCircle(x, 12, 1.75f, p);
                    break;
                case WAVE:
                    p.setStrokeWidth(2.8f);
                    for (int i = 0; i < 5; i++) {
                        float h =
                                2.5f
                                        + 6
                                                * (float)
                                                        Math.pow(
                                                                Math.sin(
                                                                        i * 2
                                                                                + android.os
                                                                                                .SystemClock
                                                                                                .uptimeMillis()
                                                                                        / 350.0),
                                                                2);
                        c.drawLine(3 + 4.5f * i, 12 - h, 3 + 4.5f * i, 12 + h, p);
                    }
                    postInvalidateDelayed(70);
                    break;
            }
        }
    }

    /** Vintage landscape print behind the tuner. Cache at the actual screen size. */
    static final class Landscape extends View {
        private Bitmap print;

        Landscape(Context context) {
            super(context);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            if (w == 0 || h == 0) return;
            print = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(print);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            c.scale(w / 360f, h / 192f);
            Path clip = new Path();
            clip.addRoundRect(0, 0, 360, 192, 23, 23, Path.Direction.CW);
            c.clipPath(clip);
            p.setShader(
                    new LinearGradient(
                            0,
                            0,
                            0,
                            164,
                            new int[] {0xff397777, 0xffffd49c, 0xffed9060},
                            null,
                            Shader.TileMode.CLAMP));
            c.drawRect(0, 0, 360, 192, p);
            p.setShader(null);
            Random r = new Random(49);
            p.setColor(0xffff864b);
            c.drawCircle(292, 68, 39, p);
            p.setColor(0xffffc085);
            for (int k = 0; k < 7; k++) c.drawRect(249, 70 + k * 5, 337, 71 + k * 5 + k * .28f, p);
            for (int i = 0; i < 25; i++) {
                float x = r.nextFloat() * 360, y = 20 + r.nextFloat() * 72;
                p.setColor(0x2cfff2cd);
                c.drawOval(x, y, x + 5 + r.nextFloat() * 82, y + .5f + r.nextFloat() * 1.4f, p);
            }
            int[] colors = {0xff86a093, 0xff4d8181, 0xff226068, 0xff12484d, 0xff0e383b};
            for (int i = 0; i < 5; i++) {
                Path m = new Path();
                m.moveTo(0, 193);
                for (int x = 0; x <= 360; x += 2) {
                    float y =
                            (float)
                                    (82
                                            + i * 17
                                            + 11 * Math.sin(x / 26. + i * 2)
                                            + 5 * Math.sin(x / 13. + i)
                                            + 3 * Math.sin(x / 7.2 + i * 4)
                                            + r.nextFloat() * 3);
                    if (i >= 3) y -= Math.max(0, x - 230) * .27f;
                    m.lineTo(x, y);
                }
                m.lineTo(360, 193);
                m.close();
                p.setColor(colors[i]);
                c.drawPath(m, p);
            }
            for (int j = 0; j < 88; j++) {
                float x = 216 + r.nextFloat() * 150;
                float y =
                        (float)
                                (155
                                        - (x - 220) * .25
                                        + 10 * Math.sin(x / 26. + 8)
                                        + 3 * Math.sin(x / 8.));
                float height = 3 + r.nextFloat() * 20;
                Path tree = new Path();
                tree.moveTo(x, y - height);
                tree.lineTo(x - height * .19f, y + 6);
                tree.lineTo(x + height * .19f, y + 6);
                p.setColor(0xff0d383b);
                c.drawPath(tree, p);
            }
            p.setColor(0xff143f41);
            p.setStrokeWidth(1.3f);
            for (int side = -1; side <= 1; side += 2) {
                c.drawLine(288, 47, 288 + side * 13, 132, p);
                c.drawLine(288, 47, 288 + side * 3, 136, p);
                for (int y = 58; y <= 116; y += 12) {
                    c.drawLine(
                            288 + (y - 47) * .15f * side,
                            y,
                            288 - (y - 35) * .15f * side,
                            y + 12,
                            p);
                }
            }
            c.drawLine(288, 36, 288, 66, p);
            c.drawLine(282, 66, 294, 66, p);
            p.setColor(CREAM);
            c.drawCircle(288, 37, 2.6f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.1f);
            p.setColor(0xaafff9da);
            for (int radius = 9; radius < 35; radius += 7)
                for (int start : new int[] {-45, 135})
                    c.drawArc(
                            288 - radius,
                            37 - radius,
                            288 + radius,
                            37 + radius,
                            start,
                            90,
                            false,
                            p);
            p.setColor(0xff1e4645);
            for (int i = 0; i < 3; i++) {
                float x = 321 + i * 9, y = i == 1 ? 45 : i == 2 ? 51 : 55;
                Path bird = new Path();
                bird.moveTo(x - 4, y - 1.5f);
                bird.quadTo(x - 2, y - 1, x, y + 1);
                bird.quadTo(x + 1, y - 1, x + 4, y - 2);
                c.drawPath(bird, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setShader(
                    new LinearGradient(
                            20,
                            0,
                            315,
                            0,
                            new int[] {0xff0c3437, 0xf3103a3d, 0x00153f42},
                            new float[] {0, .34f, 1},
                            Shader.TileMode.CLAMP));
            c.drawRect(0, 0, 360, 192, p);
            p.setShader(
                    new LinearGradient(
                            0, 100, 0, 180, 0x000a2f32, 0xff0a3033, Shader.TileMode.CLAMP));
            c.drawRect(0, 100, 360, 192, p);
            p.setShader(null);
            for (int i = 0; i < 15500; i++) {
                p.setColor(r.nextBoolean() ? 0x10fff3d4 : 0x0e051d1b);
                c.drawPoint(r.nextFloat() * 360, r.nextFloat() * 192, p);
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            if (print != null) c.drawBitmap(print, 0, 0, null);
        }
    }

    static final class Cover extends View {
        private static final int[][] PALETTES = {
            {0xfff6ac67, 0xffec572c, 0xff162f37}, {0xff85c9c0, 0xfffef1c6, 0xff144a57},
            {0xff46657a, 0xffed9463, 0xffffedae}, {0xfff3cb63, 0xffc85134, 0xff493434},
            {0xff9fabc9, 0xffe4dac6, 0xff313355}, {0xffd66f4d, 0xffffdda2, 0xff482f39}
        };
        int seed;
        private final Path clip = new Path(), hills = new Path();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Cover(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas c) {
            c.scale(getWidth() / 48f, getHeight() / 48f);
            clip.rewind();
            clip.addRoundRect(0, 0, 48, 48, 11, 11, Path.Direction.CW);
            c.clipPath(clip);
            int[] palette = PALETTES[seed % 6];
            p.reset();
            p.setAntiAlias(true);
            c.drawColor(palette[0]);
            p.setColor(palette[1]);
            c.drawCircle(34, 13, 9, p);
            switch ((seed / 6) % 5) {
                case 0:
                    c.drawCircle(24, 24, 25, p);
                    p.setColor(palette[2]);
                    c.drawCircle(24, 24, 20, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(0x6affefcf);
                    p.setStrokeWidth(.55f);
                    for (int j = 10; j < 20; j += 3)
                        c.drawArc(24 - j, 24 - j, 24 + j, 24 + j, 190, 93, false, p);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(palette[0]);
                    c.drawCircle(24, 24, 8, p);
                    p.setColor(palette[2]);
                    c.drawCircle(24, 24, 2, p);
                    break;
                case 1:
                    for (int i = 0; i < 2; i++) {
                        hills.rewind();
                        hills.moveTo(-1, 49);
                        for (int x = 0; x <= 50; x += 2)
                            hills.lineTo(
                                    x,
                                    (float)
                                            (23
                                                    + 11 * i
                                                    + 6 * Math.sin(x / 8. + i * 3)
                                                    + 2 * Math.sin(x / 3.)));
                        hills.lineTo(50, 49);
                        hills.close();
                        p.setColor(palette[i + 1]);
                        c.drawPath(hills, p);
                    }
                    break;
                case 2:
                    c.drawColor(palette[0]);
                    p.setColor(palette[1]);
                    c.drawCircle(24, 24, 19, p);
                    p.setColor(palette[2]);
                    p.setStrokeWidth(3.1f);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    for (int j = 0; j < 7; j++) {
                        float h = (float) (3 + Math.pow(Math.sin((j + 1) * 1.2), 2) * 9);
                        c.drawLine(9 + j * 5, 24 - h, 9 + j * 5, 24 + h, p);
                    }
                    break;
                case 3:
                    p.setColor(palette[2]);
                    p.setStrokeWidth(2.5f);
                    p.setStyle(Paint.Style.STROKE);
                    for (int i = 0; i < 7; i++) c.drawCircle(7, 44, 6 + i * 6, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(34, 13, 4, p);
                    break;
                default:
                    p.setColor(palette[2]);
                    for (int j = 0; j < 8; j++) {
                        float h = (float) (15 + 9 * Math.sin((seed % 15 + j) * 3.7));
                        c.drawRect(j * 6, h + 7, j * 6 + 6, 48, p);
                        p.setColor(palette[1]);
                        for (int y = 0; y < 4; y++)
                            c.drawRect(j * 6 + 2, h + 10 + y * 6, j * 6 + 4, h + 12 + y * 6, p);
                        p.setColor(palette[2]);
                    }
            }
        }
    }
}
