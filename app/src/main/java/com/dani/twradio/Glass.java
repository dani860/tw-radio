package com.dani.twradio;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;

/**
 * The look of everything around the main screen, in the line of theme "שידור":
 * dark glass panels with a thin light rim, IBM Plex Sans Hebrew, one cyan accent,
 * amber and violet only as light. Every pop-up goes through {@link Builder}, so all
 * of them look the same; full screens use {@link #screenBackground}.
 */
final class Glass {
    private Glass() { }

    static final int INK = 0xFFF2F6FA, DIM = 0xFF9AA6B6, FAINT = 0xFF5F6B7A;
    static final int CYAN = 0xFF38E1FF, AMBER = 0xFFFF9A3C, VIOLET = 0xFFA64BFF;
    static final int RIM = 0x40AFCDEB, RIM_HI = 0x73D2E6FF;
    static final int FACE_TOP = 0xFF222C39, FACE_BOTTOM = 0xFF121921;

    private static final Map<String, Typeface> faces = new HashMap<>();

    /** IBM Plex Sans Hebrew: extralight, light, regular, medium, semibold, bold. */
    static synchronized Typeface font(Context c, String weight) {
        Typeface t = faces.get(weight);
        if (t != null) return t;
        try {
            t = Typeface.createFromAsset(c.getAssets(), "fonts/plexhe_" + weight + ".ttf");
        } catch (Exception e) {
            t = weight.equals("semibold") || weight.equals("bold") ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
        }
        faces.put(weight, t);
        return t;
    }

    static int accent(Store st) { return st == null ? CYAN : st.accentColor; }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    // ------------------------------------------------------------ drawables
    /** A glass card: dark graded face, a light rim brighter on top, a soft inner highlight. */
    static final class Panel extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        final float radius, rim;
        int glow = 0;      // optional coloured glow line along the bottom
        boolean pressed;

        Panel(float radius, float rim) { this.radius = radius; this.rim = rim; }

        @Override public void draw(Canvas c) {
            r.set(getBounds());
            float h = r.height();
            // rim: light at the top, fading
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{RIM_HI, RIM, 0x1FAFCDEB}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, radius, radius, p);
            r.inset(rim, rim);
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    pressed ? new int[]{0xFF2C3A4B, 0xFF18212C} : new int[]{FACE_TOP, FACE_BOTTOM}, null, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, radius - rim, radius - rim, p);
            // top inner sheen
            p.setShader(new LinearGradient(0, r.top, 0, r.top + Math.min(h * 0.5f, radius * 2.5f),
                    0x14FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, radius - rim, radius - rim, p);
            p.setShader(null);
            if (glow != 0) {
                float w = r.width() * 0.5f;
                p.setColor(glow);
                p.setShadowLayer(radius * 0.6f, 0, 0, glow);
                c.drawRoundRect(r.centerX() - w / 2, r.bottom - rim * 1.5f, r.centerX() + w / 2, r.bottom, rim, rim, p);
                p.clearShadowLayer();
            }
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static Drawable panel(Context c, float radiusDp) {
        return new Panel(dp(c, radiusDp), Math.max(1, dp(c, 1)));
    }

    /** A glass button, a little brighter when pressed; {@code lit} gives it a cyan rim and glow line. */
    static Drawable button(Context c, float radiusDp, int lit) {
        Panel up = new Panel(dp(c, radiusDp), Math.max(1, dp(c, 1)));
        Panel down = new Panel(dp(c, radiusDp), Math.max(1, dp(c, 1)));
        down.pressed = true;
        if (lit != 0) { up.glow = lit; down.glow = lit; }
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, down);
        s.addState(new int[]{}, up);
        return s;
    }

    /** A selected tab / chip: filled with a little accent, accent rim. */
    static Drawable chip(Context c, int accent, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, 12));
        g.setColor(on ? (accent & 0x00FFFFFF) | 0x26000000 : 0x0AFFFFFF);
        g.setStroke(Math.max(1, dp(c, 1)), on ? accent : RIM);
        return g;
    }

    /** Full-screen background: the broadcast room, still (dark gradient, amber and violet light). */
    static final class Room extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int accent = CYAN;
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF1A2230, 0xFF111824, 0xFF090D14},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(getBounds(), p);
            light(c, w * 0.1f, h * 0.45f, w * 0.3f, (AMBER & 0xFFFFFF) | 0x33000000);
            light(c, w * 0.92f, h * 0.35f, w * 0.32f, (VIOLET & 0xFFFFFF) | 0x33000000);
            light(c, w * 0.5f, h * 0.05f, w * 0.4f, (accent & 0xFFFFFF) | 0x1A000000);
            p.setShader(null);
        }
        private void light(Canvas c, float x, float y, float r, int col) {
            p.setShader(new RadialGradient(x, y, r, new int[]{col, 0}, null, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, p);
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    static Drawable screenBackground(Store st) {
        Room r = new Room();
        r.accent = accent(st);
        return r;
    }

    // ------------------------------------------------------------ text
    static TextView text(Context c, String s, float sp, String weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(font(c, weight));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Gives every text in a view tree the Plex face, keeping bold as bold; dark text becomes light. */
    static void restyle(View v) {
        Context c = v.getContext();
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            Typeface cur = t.getTypeface();
            boolean bold = cur != null && cur.isBold();
            if (!(t.getTag() instanceof String && "keep".equals(t.getTag())))
                t.setTypeface(font(c, bold ? "semibold" : "regular"));
            int col = t.getCurrentTextColor();
            if (Color.luminance(col) < 0.35f && Color.alpha(col) > 0) t.setTextColor(INK);
            if (v instanceof EditText) {
                EditText e = (EditText) v;
                e.setTextColor(INK);
                e.setHintTextColor(FAINT);
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(c, 10));
                g.setColor(0x14FFFFFF);
                g.setStroke(Math.max(1, dp(c, 1)), RIM);
                e.setBackground(g);
                int p = dp(c, 12);
                e.setPadding(p, p, p, p);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) restyle(g.getChildAt(i));
        }
    }

    // ------------------------------------------------------------ dialogs
    /** Every pop-up: the AlertDialog builder, dressed in glass once it is laid out. */
    static final class Builder extends AlertDialog.Builder {
        private boolean list;
        Builder(Context c) { super(c, android.R.style.Theme_DeviceDefault_Dialog_Alert); }

        /** Lists are built styled from the start (the size is right on the first layout: no
         *  rows cut off, no scroll bar) and the window is a compact column, not half the screen. */
        @Override public Builder setItems(CharSequence[] items, android.content.DialogInterface.OnClickListener l) {
            list = true;
            final Context c = getContext();
            setAdapter(new android.widget.ArrayAdapter<CharSequence>(c, 0, items) {
                @Override public View getView(int i, View cv, ViewGroup parent) {
                    TextView t = cv instanceof TextView ? (TextView) cv : new TextView(c);
                    t.setText(getItem(i));
                    t.setTypeface(font(c, "regular"));
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
                    t.setTextColor(INK);
                    t.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    t.setTextDirection(View.TEXT_DIRECTION_RTL);
                    t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                    t.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                    t.setMinHeight(dp(c, 54));
                    t.setPadding(dp(c, 26), dp(c, 6), dp(c, 26), dp(c, 6));
                    return t;
                }
            }, l);
            return this;
        }

        @Override public AlertDialog create() {
            AlertDialog d = super.create();
            dress(d);
            if (list) {
                d.setOnShowListener(x -> {
                    Window w = d.getWindow();
                    if (w == null) return;
                    int sw = getContext().getResources().getDisplayMetrics().widthPixels;
                    w.setLayout(Math.min(dp(getContext(), 500), (int) (sw * 0.9f)), ViewGroup.LayoutParams.WRAP_CONTENT);
                    ListView lv = d.getListView();
                    if (lv != null) {
                        lv.setVerticalScrollBarEnabled(false);
                        lv.setOverScrollMode(View.OVER_SCROLL_NEVER);
                    }
                });
            }
            return d;
        }
    }

    static void dress(final AlertDialog d) {
        final Window w = d.getWindow();
        if (w == null) return;
        final Context c = d.getContext();
        w.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(panel(c, 22), dp(c, 6)));
        w.setDimAmount(0.65f);
        final View decor = w.getDecorView();
        decor.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            boolean done;
            @Override public void onGlobalLayout() {
                if (done || !d.isShowing()) return;
                done = true;
                style(d, c);
            }
        });
    }

    private static void style(AlertDialog d, Context c) {
        View root = d.getWindow().getDecorView();
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        // title
        int titleId = c.getResources().getIdentifier("alertTitle", "id", "android");
        TextView title = titleId != 0 ? root.findViewById(titleId) : null;
        // message
        TextView msg = root.findViewById(android.R.id.message);
        restyle(root);
        if (title != null) {
            title.setTypeface(font(c, "semibold"));
            title.setTextColor(INK);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        }
        if (msg != null) {
            msg.setTextColor(0xFFD6E2F0);
            msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            msg.setLineSpacing(dp(c, 4), 1f);
        }
        // buttons: glass capsules; the main one with a cyan rim
        int[] which = {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL};
        for (int k : which) {
            Button b = d.getButton(k);
            if (b == null || b.getVisibility() != View.VISIBLE) continue;
            boolean main = k == AlertDialog.BUTTON_POSITIVE;
            b.setBackground(button(c, 12, main ? CYAN : 0));
            b.setTextColor(main ? CYAN : INK);
            b.setTypeface(font(c, main ? "semibold" : "medium"));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            b.setAllCaps(false);
            b.setMinHeight(dp(c, 56));
            b.setPadding(dp(c, 22), 0, dp(c, 22), 0);
            ViewGroup.LayoutParams lp = b.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ((ViewGroup.MarginLayoutParams) lp).setMargins(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
                b.setLayoutParams(lp);
            }
        }
        // lists: no dividers, roomy rows, light text
        ListView lv = d.getListView();
        if (lv != null) dressList(lv);
    }

    static void dressList(final ListView lv) {
        final Context c = lv.getContext();
        lv.setDivider(new android.graphics.drawable.ColorDrawable(0x14FFFFFF));
        lv.setDividerHeight(Math.max(1, dp(c, 1)));
        lv.setSelector(new android.graphics.drawable.ColorDrawable(0x1A38E1FF));
        lv.setCacheColorHint(0);
        for (int i = 0; i < lv.getChildCount(); i++) row(lv.getChildAt(i));
        lv.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
            @Override public void onChildViewAdded(View parent, View child) { row(child); }
            @Override public void onChildViewRemoved(View parent, View child) { }
        });
        lv.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int s) { }
            @Override public void onScroll(AbsListView v, int first, int count, int total) {
                for (int i = 0; i < v.getChildCount(); i++) row(v.getChildAt(i));
            }
        });
    }

    private static void row(View v) {
        Context c = v.getContext();
        restyle(v);
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            t.setMinHeight(dp(c, 54));
            t.setTextColor(INK);
            t.setTextDirection(View.TEXT_DIRECTION_RTL);
        }
    }
}
