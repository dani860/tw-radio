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

    /** Takes the look of the theme the user chose (and day or night). */
    static synchronized void apply(Store st) {
        if (st == null) return;
        String id = st.theme == null ? Theme.BROADCAST : st.theme;
        boolean night = Theme.isNight(st);
        if (Theme.byId(id).id.equals(Theme.BROADCAST)) id = Theme.BROADCAST;
        userAccent = st.accentColor | 0xFF000000;
        Skin k = new Skin();
        k.id = id;
        if (Theme.BROADCAST.equals(id)) broadcast(k, night);
        else classic(k, Theme.byId(id).id, night);
        skin = k;
        faces.clear();
    }

    private static void colours(int ink, int dim, int acc, int accInk, int face0, int face1, int rim, int rimHi) {
        INK = ink; DIM = dim; CYAN = acc; ACC_INK = accInk;
        FACE_TOP = face0; FACE_BOTTOM = face1; RIM = rim; RIM_HI = rimHi;
        boolean dark = Color.luminance(face1) < 0.4f;
        FAINT = mix(dim, face1, 0.45f);
        SOFT = mix(ink, dim, 0.35f);
        LINE = dark ? 0x1AFFFFFF : 0x1F000000;
        WASH = dark ? 0x14FFFFFF : 0x0D000000;
    }

    private static void broadcast(Skin k, boolean night) {
        k.plex = true; k.family = "plex"; k.sheen = true; k.room = 1;
        if (night) {
            k.dark = true; k.bg0 = 0xFF1A2230; k.bg1 = 0xFF090D14;
            colours(0xFFF2F6FA, 0xFF9AA6B6, userAccent, 0xFF04121F, 0xFF222C39, 0xFF121921, 0x40AFCDEB, 0x73D2E6FF);
        } else {
            k.dark = false; k.bg0 = 0xFFF1F4F8; k.bg1 = 0xFFDCE3EC;
            int acc = Color.luminance(userAccent) > 0.5f ? darker(userAccent, 0.62f) : userAccent;
            colours(0xFF121826, 0xFF56607A, acc, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFEEF2F7, 0x33203040, 0x66FFFFFF);
        }
    }

    private static void classic(Skin k, String id, boolean night) {
        ClassicView.Pal p = ClassicView.Pal.of(id, night);
        k.plex = false; k.sheen = false; k.family = "heebo"; k.room = 0;
        k.bg0 = p.bg0; k.bg1 = p.bg1;
        k.dark = Color.luminance(p.bg1) < 0.4f;
        int ink = p.ink, dim = p.dim, acc = p.acc;
        int face0, face1, rim;
        switch (id) {
            case Theme.FUTURE_ID:
                k.room = 3; k.sheen = true; k.radius = 1.3f; k.family = "heebo";
                face0 = k.dark ? 0xE6201E46 : 0xF2FFFFFF; face1 = k.dark ? 0xE6121230 : 0xE6EEECFC; rim = p.chipLine;
                break;
            case Theme.RETRO:
                k.room = 2; k.radius = 0.6f; k.family = "frankruhl"; k.titleFamily = "suezone";
                k.grain0 = p.grainA; k.grain1 = p.grainB;
                // cream cards on the wood, dark brown writing; at night dark brown cards, cream writing
                face0 = night ? 0xFF3B2410 : p.cream; face1 = night ? 0xFF2A190C : mix(p.cream, p.chip, 0.6f);
                rim = p.brassLine; ink = night ? p.ink : 0xFF2A170A; dim = night ? p.dim : 0xFF6A4A20;
                acc = night ? p.brass : p.red;
                k.dark = night;
                break;
            case Theme.TUBES:
                k.room = 4; k.sheen = true; k.radius = 0.9f;
                face0 = p.keyOn; face1 = p.key; rim = p.chipLine;
                break;
            case Theme.LCD:
                k.radius = 0.5f; k.shadow = p.keyShadow;
                face0 = p.key; face1 = mix(p.key, p.keyOn, 0.5f); rim = p.brassLine;
                acc = p.lcd0;
                break;
            case Theme.TRANSISTOR:
                k.radius = 1.5f; k.family = "rubik"; k.shadow = p.keyShadow;
                face0 = p.key; face1 = p.card; rim = p.cardLine;
                break;
            case Theme.FLAP:
                k.radius = 0.5f;
                face0 = p.panel; face1 = p.panel; rim = p.panelLine;
                break;
            case Theme.BASE:
                k.radius = 1.3f; k.family = "rubik";
                face0 = p.chipOn; face1 = p.key; rim = p.chipLine;
                if (!k.dark) k.shadow = 0x1A142850;
                break;
            default:   // חדיש
                k.sheen = k.dark; k.radius = 1.15f;
                face0 = p.chip; face1 = p.key; rim = k.dark ? 0x26FFFFFF : 0x1F14284F;
                if (!k.dark) k.shadow = 0x1A142850;
        }
        if (rim == 0) rim = k.dark ? 0x33FFFFFF : 0x29000000;
        int accInk = Color.luminance(acc) > 0.5f ? (k.dark ? mix(face1, 0xFF000000, 0.4f) : 0xFF1A1A1A) : 0xFFFFFFFF;
        if (Theme.LCD.equals(id)) accInk = p.lcdInk;
        int rimHi = k.dark ? mix(rim, 0xFFFFFFFF, 0.25f) : rim;
        colours(ink, dim, acc, accInk, face0, face1, rim, rimHi);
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
            r.set(getBounds());
            float h = r.height();
            float rad = radius * skin.radius;
            if (skin.shadow != 0) {
                // a hard shadow under the key, like a real button
                p.setShader(null);
                p.setColor(skin.shadow);
                r.top += rim * 2;
                c.drawRoundRect(r, rad, rad, p);
                r.top -= rim * 2;
                r.bottom -= rim * 2;
            }
            // rim: light at the top, fading
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{RIM_HI, RIM, mix(RIM, 0, 0.5f)}, new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, rad, rad, p);
            r.inset(rim, rim);
            int f0 = FACE_TOP, f1 = FACE_BOTTOM;
            if (pressed) {
                int towards = skin.dark ? 0xFFFFFFFF : 0xFF000000;
                f0 = mix(f0, towards, 0.08f);
                f1 = mix(f1, towards, 0.08f);
            }
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom, f0, f1, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, Math.max(0, rad - rim), Math.max(0, rad - rim), p);
            if (skin.sheen) {
                // top inner sheen
                p.setShader(new LinearGradient(0, r.top, 0, r.top + Math.min(h * 0.5f, rad * 2.5f + 1),
                        skin.dark ? 0x14FFFFFF : 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawRoundRect(r, Math.max(0, rad - rim), Math.max(0, rad - rim), p);
            }
            p.setShader(null);
            if (glow != 0) {
                float w = r.width() * 0.5f;
                p.setColor(glow);
                if (skin.dark) p.setShadowLayer(Math.max(4, rad * 0.6f), 0, 0, glow);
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
        g.setCornerRadius(dp(c, 12) * skin.radius);
        g.setColor(on ? (accent & 0x00FFFFFF) | (skin.dark ? 0x26000000 : 0x1F000000) : WASH);
        g.setStroke(Math.max(1, dp(c, 1)), on ? accent : RIM);
        return g;
    }

    /** Full-screen background in the theme's own room: broadcast light, wood, a radial glow … */
    static final class Room extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int accent = CYAN;
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            Skin k = skin;
            if (k.room == 2) {   // wood with grain
                p.setShader(null);
                p.setColor(k.bg0);
                c.drawRect(getBounds(), p);
                float step = Math.max(6, w / 140f);
                p.setColor(k.grain0);
                for (float x = 0; x < w; x += step) c.drawRect(x, 0, x + step / 4.5f, h, p);
                p.setColor(k.grain1);
                for (float x = 0; x < w; x += step * 2.6f) c.drawRect(x, 0, x + Math.max(1, step / 9f), h, p);
                return;
            }
            if (k.room == 3) {
                p.setShader(new RadialGradient(w / 2f, h * 0.3f, Math.max(w, h) * 0.75f,
                        new int[]{k.bg0, mix(k.bg0, k.bg1, 0.6f), k.bg1}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                c.drawRect(getBounds(), p);
                p.setShader(null);
                return;
            }
            if (k.room == 1 && k.dark) {
                p.setShader(new LinearGradient(0, 0, 0, h, new int[]{0xFF1A2230, 0xFF111824, 0xFF090D14},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            } else {
                p.setShader(new LinearGradient(0, 0, 0, h, k.bg0, k.bg1, Shader.TileMode.CLAMP));
            }
            c.drawRect(getBounds(), p);
            if (k.room == 1) {
                int a = k.dark ? 0x33000000 : 0x1F000000;
                light(c, w * 0.1f, h * 0.45f, w * 0.3f, (AMBER & 0xFFFFFF) | a);
                light(c, w * 0.92f, h * 0.35f, w * 0.32f, (VIOLET & 0xFFFFFF) | a);
                light(c, w * 0.5f, h * 0.05f, w * 0.4f, (accent & 0xFFFFFF) | 0x1A000000);
            } else if (k.room == 4) {
                light(c, w * 0.5f, h * 0.15f, w * 0.5f, (CYAN & 0xFFFFFF) | 0x1F000000);
            }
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
                g.setColor(WASH);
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
            title.setTypeface(font(c, "bold"));
            title.setTextColor(INK);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        }
        if (msg != null) {
            msg.setTextColor(SOFT);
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
        lv.setDivider(new android.graphics.drawable.ColorDrawable(LINE));
        lv.setDividerHeight(Math.max(1, dp(c, 1)));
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
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
            t.setMinHeight(dp(c, 54));
            t.setTextColor(INK);
            t.setTextDirection(View.TEXT_DIRECTION_RTL);
        }
    }
}
