package com.dani.twradio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;

import java.io.InputStream;

/**
 * The home-screen widget's face as one picture, in the line of theme "שידור": a glass
 * slab with amber and violet light, the seek blades at both ends, the antenna, the
 * frequency large and thin, the station's name under it. Drawn at 960 × 240 and
 * stretched by the launcher to the widget's size.
 */
final class WidgetArt {
    private WidgetArt() { }

    static final int W = 960, H = 240;
    private static Bitmap seekL, seekR, antenna;

    static Bitmap draw(Context c, String title, int raw, String sub) {
        load(c);
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        RectF r = new RectF(4, 4, W - 4, H - 4);
        float rad = 40;
        int acc = Controller.get(c).store.accentColor | 0xFF000000;

        // rim, face, light
        p.setShader(new LinearGradient(0, 0, 0, H, new int[]{0x80D2E6FF, 0x40AFCDEB, 0x1FAFCDEB},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRoundRect(r, rad, rad, p);
        r.inset(2, 2);
        p.setShader(new LinearGradient(0, 0, 0, H, new int[]{0xF21E2835, 0xF20D131B}, null, Shader.TileMode.CLAMP));
        cv.drawRoundRect(r, rad - 2, rad - 2, p);
        cv.save();
        cv.clipRect(r);
        p.setShader(new RadialGradient(150, H * 0.55f, 260, new int[]{0x47FF9A3C, 0}, null, Shader.TileMode.CLAMP));
        cv.drawCircle(150, H * 0.55f, 260, p);
        p.setShader(new RadialGradient(W - 150, H * 0.45f, 280, new int[]{0x47A64BFF, 0}, null, Shader.TileMode.CLAMP));
        cv.drawCircle(W - 150, H * 0.45f, 280, p);
        p.setShader(new RadialGradient(W / 2f, H * 0.3f, 300, new int[]{(acc & 0xFFFFFF) | 0x24000000, 0}, null, Shader.TileMode.CLAMP));
        cv.drawCircle(W / 2f, H * 0.3f, 300, p);
        p.setShader(new LinearGradient(0, 0, 0, H * 0.45f, 0x17FFFFFF, 0, Shader.TileMode.CLAMP));
        cv.drawRect(r, p);
        cv.restore();
        p.setShader(null);

        // seek blades at both ends
        if (seekL != null) cv.drawBitmap(seekL, null, new RectF(34, H / 2f - 54, 34 + 124, H / 2f + 54), p);
        if (seekR != null) cv.drawBitmap(seekR, null, new RectF(W - 34 - 124, H / 2f - 54, W - 34, H / 2f + 54), p);

        // antenna + frequency, centred; name under them
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(Glass.font(c, "extralight"));
        tp.setTextSize(108);
        String fq = raw > 0 ? RadioCore.formatFreq(raw) : "רדיו";
        float fw = tp.measureText(fq);
        float aw = antenna != null ? 78 : 0, gap = antenna != null ? 18 : 0;
        float x0 = (W - (aw + gap + fw)) / 2f;
        if (antenna != null) cv.drawBitmap(antenna, null, new RectF(x0, 40, x0 + aw, 40 + 80), p);
        tp.setColor(0xFFF5F9FD);
        tp.setShadowLayer(18, 0, 0, 0x33FFFFFF);
        cv.drawText(fq, x0 + aw + gap, 122, tp);
        tp.clearShadowLayer();

        // light line under the frequency
        p.setShader(new LinearGradient(W / 2f - 200, 0, W / 2f + 200, 0, new int[]{0, 0xFFFF9A3C, acc, 0xFFA64BFF, 0},
                null, Shader.TileMode.CLAMP));
        cv.drawRoundRect(W / 2f - 200, 145, W / 2f + 200, 147, 1, 1, p);
        p.setShader(null);

        String name = title == null ? "" : title;
        if (raw > 0 && name.equals(RadioCore.formatFreq(raw) + " " + RadioCore.unit(raw))) name = "";
        tp.setTypeface(Glass.font(c, "semibold"));
        tp.setTextSize(40);
        tp.setColor(0xFFFFFFFF);
        tp.setTextAlign(Paint.Align.CENTER);
        String n = TextUtils.ellipsize(name, tp, 560, TextUtils.TruncateAt.END).toString();
        cv.drawText(n, W / 2f, 198, tp);
        return b;
    }

    private static synchronized void load(Context c) {
        if (antenna != null) return;
        seekL = bmp(c, "seek_left");
        seekR = bmp(c, "seek_right");
        antenna = bmp(c, "antenna");
    }

    private static Bitmap bmp(Context c, String name) {
        try (InputStream in = c.getAssets().open("broadcast/" + name + ".png")) {
            return BitmapFactory.decodeStream(in);
        } catch (Exception e) {
            return null;
        }
    }
}
