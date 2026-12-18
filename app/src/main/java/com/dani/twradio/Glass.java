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

    // ------------------------------------------------------------ the skin
    // The colours below follow the chosen theme (set by apply()): every pop-up, the
    // settings, the station list and the other screens take the look of the theme,
    // so "רטרו" is wood and cream everywhere, "LCD" grey with a green display, etc.
    static int INK = 0xFFF2F6FA, DIM = 0xFF9AA6B6, FAINT = 0xFF5F6B7A, SOFT = 0xFFD6E2F0;
    static int CYAN = 0xFF38E1FF;                 // the accent of the moment
    static int ACC_INK = 0xFF04121F;              // text on a solid accent
    static final int AMBER = 0xFFFF9A3C, VIOLET = 0xFFA64BFF;
    static int RIM = 0x40AFCDEB, RIM_HI = 0x73D2E6FF;
    static int FACE_TOP = 0xFF222C39, FACE_BOTTOM = 0xFF121921;
    static int LINE = 0x1AFFFFFF, WASH = 0x14FFFFFF;

    /** What a theme looks like around the main screen. */
    static final class Skin {
        String id = Theme.BROADCAST;
        boolean dark = true, sheen = true, plex = true;
        int bg0, bg1, room = 0;          // room: 0 plain, 1 broadcast lights, 2 wood grain, 3 radial, 4 warm glow
        int shadow = 0;                  // a hard drop shadow under panels (transistor, LCD)
        float radius = 1f;               // scales every corner
        String family = "plex", titleFamily = null;
        int grain0, grain1;
    }

    static Skin skin = new Skin();
    private static int userAccent = 0xFF38E1FF;

    /** Takes the look of the theme the user chose (and day or night).
     *  One clean line for every theme: one font (IBM Plex Sans Hebrew), flat panels, no rims,
     *  no textures. The theme gives only the hue; day / night gives the brightness. */
    static synchronized void apply(Store st) {
        if (st == null) return;
        String id = st.theme == null ? Theme.BROADCAST : st.theme;
        boolean night = Theme.isNight(st);
        if (Theme.byId(id).id.equals(Theme.BROADCAST)) id = Theme.BROADCAST;
        userAccent = st.accentColor | 0xFF000000;
        Skin k = new Skin();
        k.id = id;
        k.plex = true; k.family = "plex"; k.sheen = false; k.room = 0; k.shadow = 0; k.radius = 1f;
        k.dark = night;
        if (st.dialogColor != 0) byHue(k, st.dialogColor | 0xFF000000, night);   // the user's colour, any theme
        else if (Theme.BROADCAST.equals(id)) broadcast(k, night);
        else classic(k, Theme.byId(id).id, night);
        skin = k;
        faces.clear();
    }

    /** Sets the flat colours: page background, panel, writing, accent. */
    private static void flat(Skin k, int bg, int panel, int card, int ink, int dim, int acc) {
        k.bg0 = bg; k.bg1 = bg;
        INK = ink; DIM = dim; CYAN = acc;
        ACC_INK = Color.luminance(acc) > 0.45f ? mix(ink, 0xFF000000, k.dark ? 0.6f : 0.2f) : 0xFFFFFFFF;
        if (k.dark && Color.luminance(acc) > 0.45f) ACC_INK = mix(panel, 0xFF000000, 0.5f);
        FACE_TOP = panel; FACE_BOTTOM = panel;
        RIM = 0; RIM_HI = 0;
        FAINT = mix(dim, panel, 0.45f);
        SOFT = mix(ink, dim, 0.3f);
        LINE = k.dark ? 0x14FFFFFF : 0x12000000;
        WASH = card != 0 ? card : (k.dark ? 0x12FFFFFF : 0x0C000000);
    }

    private static void broadcast(Skin k, boolean night) {
        if (night) {
            flat(k, 0xFF0A0F17, 0xFF121A26, 0, 0xFFEEF3F8, 0xFF8FA0B4, userAccent);
        } else {
            int acc = userAccent == 0xFF38E1FF ? 0xFF0A86B0
                    : (Color.luminance(userAccent) > 0.4f ? darker(userAccent, 0.62f) : userAccent);
            flat(k, 0xFFE8EEF5, 0xFFF8FBFE, 0, 0xFF0F1B2A, 0xFF5A6B80, acc);
        }
    }

    private static int hsv(float h, float s, float v) {
        return Color.HSVToColor(new float[]{h, Math.max(0, Math.min(1, s)), Math.max(0, Math.min(1, v))});
    }

    private static void classic(Skin k, String id, boolean night) {
        if (Theme.RETRO.equals(id)) {
            if (night) flat(k, 0xFF1E140C, 0xFF2A1C12, 0, 0xFFF3E6CC, 0xFFB79E80, 0xFFE0913A);
            else flat(k, 0xFFF1E8DC, 0xFFFBF7F1, 0xFFF6EFE5, 0xFF2B1D12, 0xFF7A6A5A, 0xFFA0521A);
            return;
        }
        // the others: the hue of the theme's own accent
        ClassicView.Pal p = ClassicView.Pal.of(id, night);
        byHue(k, Theme.LCD.equals(id) ? p.lcd0 : p.acc, night);
    }

    /** Pages, panels and writing tinted by one colour; that colour (made readable) is the accent. */
    private static void byHue(Skin k, int a, boolean night) {
        float[] hv = new float[3];
        Color.colorToHSV(a | 0xFF000000, hv);
        float h = hv[0], sat = hv[1], val = hv[2];
        float t = sat < 0.12f ? 0f : 1f;   // a grey accent gives neutral greys
        if (night) {
            flat(k, hsv(h, 0.35f * t, 0.07f), hsv(h, 0.30f * t, 0.13f), 0, hsv(h, 0.06f * t, 0.96f), hsv(h, 0.15f * t, 0.68f),
                    hsv(h, Math.min(sat, 0.8f), Math.max(val, 0.85f)));
        } else {
            flat(k, hsv(h, 0.08f * t, 0.94f), hsv(h, 0.025f * t, 0.99f), 0, hsv(h, 0.45f * t, 0.14f), hsv(h, 0.18f * t, 0.45f),
                    hsv(h, Math.max(sat, t * 0.6f), Math.min(val, 0.68f)));
        }
    }

    static int mix(int a, int b, float t) {
        int aa = Color.alpha(a), ra = Color.red(a), ga = Color.green(a), ba = Color.blue(a);
        return Color.argb(Math.round(aa + (Color.alpha(b) - aa) * t), Math.round(ra + (Color.red(b) - ra) * t),
                Math.round(ga + (Color.green(b) - ga) * t), Math.round(ba + (Color.blue(b) - ba) * t));
    }

    static int darker(int c, float f) {
        return Color.argb(Color.alpha(c), (int) (Color.red(c) * f), (int) (Color.green(c) * f), (int) (Color.blue(c) * f));
    }

    private static final Map<String, Typeface> faces = new HashMap<>();

    /** The theme's face at a weight: extralight, light, regular, medium, semibold, bold.
     *  "שידור" uses IBM Plex Sans Hebrew; the others their own (Heebo, Frank Ruhl, Rubik). */
    static synchronized Typeface font(Context c, String weight) {
        Typeface t = faces.get(weight);
        if (t != null) return t;
        if (skin.plex) {
            try {
                t = Typeface.createFromAsset(c.getAssets(), "fonts/plexhe_" + weight + ".ttf");
            } catch (Exception e) {
                t = weight.equals("semibold") || weight.equals("bold") ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
            }
        } else {
            int w;
            switch (weight) {
                case "extralight": w = 200; break;
                case "light": w = 300; break;
                case "medium": w = 500; break;
                case "semibold": w = 700; break;
                case "bold": w = 800; break;
                default: w = 400;
            }
            String fam = skin.titleFamily != null && "bold".equals(weight) ? skin.titleFamily : skin.family;
            t = Fonts.get(fam, w);
        }
        faces.put(weight, t);
        return t;
    }

    /** The accent: the user's colour in "שידור", the theme's own in the others. */
    static int accent(Store st) { return CYAN; }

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
            // flat: one fill in the panel colour, no rim, no sheen
            r.set(getBounds());
            float rad = radius * skin.radius;
            int f = FACE_TOP;
            if (pressed) f = mix(f, skin.dark ? 0xFFFFFFFF : 0xFF000000, 0.07f);
            p.setShader(null);
            p.setColor(f);
            c.drawRoundRect(r, rad, rad, p);
            if (glow != 0) {
                // a lit button: filled with the accent
                p.setColor(glow);
                c.drawRoundRect(r, rad, rad, p);
                if (pressed) { p.setColor(0x26000000); c.drawRoundRect(r, rad, rad, p); }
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

    /** A text-only button: nothing until pressed, then a faint wash. */
    static Drawable textButton(Context c) {
        GradientDrawable down = new GradientDrawable();
        down.setCornerRadius(dp(c, 12));
        down.setColor(skin.dark ? 0x1AFFFFFF : 0x12000000);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, down);
        s.addState(new int[]{}, new android.graphics.drawable.ColorDrawable(0));
        return s;
    }

    /** A round close button "✕" on a faint wash. */
    static TextView closeButton(Context c) {
        TextView x = text(c, "✕", 20, "medium", INK);
        x.setGravity(android.view.Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(skin.dark ? 0x1AFFFFFF : 0x12000000);
        x.setBackground(g);
        x.setContentDescription("סגור");
        return x;
    }

    /** A selected tab / chip: filled with a little accent, accent rim. */
    static Drawable chip(Context c, int accent, boolean on) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, 12) * skin.radius);
        g.setColor(on ? (accent & 0x00FFFFFF) | (skin.dark ? 0x33000000 : 0x24000000) : 0);
        return g;
    }

    /** Full-screen background in the theme's own room: broadcast light, wood, a radial glow … */
    static final class Room extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int accent = CYAN;
        @Override public void draw(Canvas c) {
            p.setShader(null);
            p.setColor(skin.bg0);
            c.drawRect(getBounds(), p);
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
        r.accent = CYAN;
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
            float lum = Color.luminance(col);
            // text the system coloured for the other kind of background becomes the theme's ink
            if (Color.alpha(col) > 0 && (skin.dark ? lum < 0.35f : lum > 0.65f)) t.setTextColor(INK);
            if (v instanceof EditText) {
                EditText e = (EditText) v;
                e.setTextColor(INK);
                e.setHintTextColor(FAINT);
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(c, 10) * skin.radius);
                g.setColor(skin.dark ? 0x14FFFFFF : 0x0F000000);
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
        Builder(Context c) {
            super(c, skin.dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                    : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert);
        }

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
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
                    t.setTextColor(INK);
                    t.setGravity(android.view.Gravity.CENTER_VERTICAL);
                    t.setTextDirection(View.TEXT_DIRECTION_RTL);
                    t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                    t.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                    t.setMinHeight(dp(c, 52));
                    t.setPadding(dp(c, 24), dp(c, 6), dp(c, 24), dp(c, 6));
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
        w.setDimAmount(skin.dark ? 0.65f : 0.45f);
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
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        }
        if (msg != null) {
            msg.setTextColor(SOFT);
            msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            msg.setLineSpacing(dp(c, 4), 1f);
        }
        // buttons: the main one filled with the accent, the others text only
        int[] which = {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL};
        for (int k : which) {
            Button b = d.getButton(k);
            if (b == null || b.getVisibility() != View.VISIBLE) continue;
            boolean main = k == AlertDialog.BUTTON_POSITIVE;
            b.setBackground(main ? button(c, 12, CYAN) : textButton(c));
            b.setTextColor(main ? ACC_INK : SOFT);
            b.setTypeface(font(c, main ? "semibold" : "medium"));
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            b.setAllCaps(false);
            b.setMinHeight(dp(c, 52));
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
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setSelector(new android.graphics.drawable.ColorDrawable((CYAN & 0x00FFFFFF) | 0x1F000000));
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
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            t.setMinHeight(dp(c, 52));
            t.setTextColor(INK);
            t.setTextDirection(View.TEXT_DIRECTION_RTL);
        }
    }
}
