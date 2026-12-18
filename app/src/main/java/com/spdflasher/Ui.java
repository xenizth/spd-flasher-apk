package com.spdflasher;

import androidx.appcompat.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * View factory for the Material 3 screens. Cards, chips, text fields, switches, checkboxes,
 * buttons and dialogs are real Material components, painted with this app's palette.
 */
final class Ui {
    private Ui() {}

    // Colour roles (see applyTheme). Dark keeps the original palettes; light uses M3-style light surfaces.
    static int BG = 0xFF0B141A;
    static int CARD = 0xFF101E26;
    static int CARD_DARK = 0xFF0C171E;
    static int CHIP_SEL = 0xFF10374B;
    static int OUTLINE = 0xFF43566A;
    static int TEXT = 0xFFE9F0F7;
    static int MUTED = 0xFF9CAFC5;
    static int ACCENT = 0xFF64D8F0;
    static int ON_ACCENT = 0xFF00344A;
    static int BLUE_BANNER = 0xFF14283A;
    static int RED_BANNER = 0xFF3A101E;
    static int RED_TEXT = 0xFFFFB2C1;
    static int GREEN = 0xFF7DDBA8;
    static int GREEN_BG = 0xFF10362A;
    static int RED = 0xFFE6557A;
    static int RED_BG = 0xFF3A101E;
    static int AMBER = 0xFFF5C563;
    static int AMBER_BG = 0xFF382A15;
    static int ICON_BG = 0xFF10374B;

    // theme-dependent extras (see applyTheme)
    static int ACCENT2 = 0xFF9E8CFF, BG_MID = 0xFF0E1920, HERO = 0xFF122733, CHIP_TOP = 0xFF10374B, CHIP_BOT = 0xFF10374B;
    static boolean DARK = true;

    // The last entry ("Dynamic") takes its colours from the wallpaper (Material You); it exists on Android 12+ only.
    static final String[] THEME_NAMES = {"Neon", "Synthwave", "Toxic", "Inferno", "Frost", "Dynamic"};
    static final int THEME_DYNAMIC = 5;

    static boolean dynamicAvailable() { return Build.VERSION.SDK_INT >= 31; }
    //                          accent      accent2     bgTop       bgMid       hero        chipTop     chipBot     card        cardDark    onAccent
    private static final int[][] THEMES = {
            {0xFF64D8F0, 0xFF9E8CFF, 0xFF0B141A, 0xFF0E1920, 0xFF122733, 0xFF10374B, 0xFF0D2C3D, 0xFF101E26, 0xFF0C171E, 0xFF00344A},
            {0xFFF273E3, 0xFFB98FF8, 0xFF130C19, 0xFF171122, 0xFF251537, 0xFF3B1E42, 0xFF2C1634, 0xFF1B1425, 0xFF110C18, 0xFF41103B},
            {0xFF7ADC96, 0xFFC3E86B, 0xFF0B1210, 0xFF0E1713, 0xFF122A1D, 0xFF14382A, 0xFF0F2C21, 0xFF122018, 0xFF0C1611, 0xFF00391E},
            {0xFFFF8A5A, 0xFFF4C063, 0xFF130C0B, 0xFF171010, 0xFF2B130C, 0xFF442011, 0xFF33170D, 0xFF1E1614, 0xFF130D0C, 0xFF4A1704},
            {0xFF9FD2F0, 0xFF8CB8E8, 0xFF0C1218, 0xFF0F161E, 0xFF15293B, 0xFF1C3B52, 0xFF162E42, 0xFF14202B, 0xFF0E1820, 0xFF0D344D},
    };

    /** Switches every colour for accent theme {@code i} and light/dark mode. Call before the views are built. */
    static void applyTheme(int i, boolean dark) {
        DARK = dark;
        int[] t = THEMES[Math.max(0, Math.min(THEMES.length - 1, i))];
        if (dark) {
            ACCENT = t[0]; ACCENT2 = t[1]; BG = t[2]; BG_MID = t[3]; HERO = t[4]; CHIP_TOP = t[5]; CHIP_BOT = t[6];
            CARD = t[7]; CARD_DARK = t[8]; ON_ACCENT = t[9];
            TEXT = 0xFFE9F0F7; MUTED = 0xFF9CAFC5; OUTLINE = 0xFF43566A;
            RED_BANNER = 0xFF3A101E; RED_TEXT = 0xFFFFB2C1; GREEN = 0xFF7DDBA8; GREEN_BG = 0xFF10362A;
            RED = 0xFFE6557A; RED_BG = 0xFF3A101E; AMBER = 0xFFF5C563; AMBER_BG = 0xFF382A15;
            CHIP_SEL = mix(t[5], 0xFFFFFFFF, 0.08f);
        } else {
            ACCENT = mix(t[0], 0xFF000000, 0.30f); ACCENT2 = mix(t[1], 0xFF000000, 0.25f);
            BG = 0xFFF7FAFC; BG_MID = 0xFFEEF3F7; HERO = 0xFFE3EDF6;
            CHIP_TOP = mix(0xFFFFFFFF, t[0], 0.28f); CHIP_BOT = CHIP_TOP;
            CARD = 0xFFFFFFFF; CARD_DARK = 0xFFEAF0F5; ON_ACCENT = 0xFFFFFFFF;
            TEXT = 0xFF14202A; MUTED = 0xFF53657A; OUTLINE = 0xFFBFCBD8;
            RED_BANNER = 0xFFFCE4E9; RED_TEXT = 0xFFB3261E; GREEN = 0xFF1B6B43; GREEN_BG = 0xFFDDF3E6;
            RED = 0xFFB3263F; RED_BG = 0xFFFCE4E9; AMBER = 0xFF8A5A00; AMBER_BG = 0xFFFFF1D6;
            CHIP_SEL = mix(CHIP_TOP, 0xFF000000, 0.06f);
        }
        ICON_BG = CHIP_TOP;
        BLUE_BANNER = mix(BG, HERO, 0.5f);
    }

    /** Like applyTheme(i, dark), but theme THEME_DYNAMIC reads the wallpaper colours when the phone supports it. */
    static void applyTheme(Context c, int i, boolean dark) {
        applyTheme(i, dark);   // also fills the red/green/amber status colours, which Dynamic keeps
        if (i == THEME_DYNAMIC && dynamicAvailable()) applyDynamic(c, dark);
    }

    /** Material You palette from the system colour resources (Android 12+). Call only when dynamicAvailable(). */
    private static void applyDynamic(Context c, boolean dark) {
        if (Build.VERSION.SDK_INT < 31) return;
        if (dark) {
            ACCENT = c.getColor(android.R.color.system_accent1_200);
            ACCENT2 = c.getColor(android.R.color.system_accent3_200);
            ON_ACCENT = c.getColor(android.R.color.system_accent1_800);
            BG = c.getColor(android.R.color.system_neutral1_900);
            CARD = c.getColor(android.R.color.system_neutral1_800);
            CARD_DARK = mix(BG, 0xFF000000, 0.25f);
            BG_MID = mix(BG, CARD, 0.5f);
            HERO = c.getColor(android.R.color.system_accent1_800);
            CHIP_TOP = c.getColor(android.R.color.system_accent1_700);
            TEXT = c.getColor(android.R.color.system_neutral1_100);
            MUTED = c.getColor(android.R.color.system_neutral2_300);
            OUTLINE = c.getColor(android.R.color.system_neutral2_500);
            CHIP_SEL = mix(CHIP_TOP, 0xFFFFFFFF, 0.08f);
        } else {
            ACCENT = c.getColor(android.R.color.system_accent1_600);
            ACCENT2 = c.getColor(android.R.color.system_accent3_600);
            ON_ACCENT = 0xFFFFFFFF;
            BG = c.getColor(android.R.color.system_neutral1_10);
            CARD = 0xFFFFFFFF;
            CARD_DARK = c.getColor(android.R.color.system_neutral1_100);
            BG_MID = c.getColor(android.R.color.system_neutral1_50);
            HERO = c.getColor(android.R.color.system_accent1_100);
            CHIP_TOP = c.getColor(android.R.color.system_accent1_100);
            TEXT = c.getColor(android.R.color.system_neutral1_900);
            MUTED = c.getColor(android.R.color.system_neutral2_700);
            OUTLINE = c.getColor(android.R.color.system_neutral2_300);
            CHIP_SEL = mix(CHIP_TOP, 0xFF000000, 0.06f);
        }
        CHIP_BOT = CHIP_TOP;
        ICON_BG = CHIP_TOP;
        BLUE_BANNER = mix(BG, HERO, 0.5f);
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static Drawable panel(Context c, int color, float radiusDp) {
        return round(c, color, radiusDp);
    }

    static LinearLayout.LayoutParams lp(Context c, int w, int h, float l, float t, float r, float b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    static LinearLayout.LayoutParams wrapLp(Context c, float l, float t, float r, float b) {
        return lp(c, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, l, t, r, b);
    }

    static LinearLayout.LayoutParams fullLp(Context c, float t, float b) {
        return lp(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, t, 0, b);
    }

    static LinearLayout.LayoutParams matchWrapLp() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** Colour that depends on the checked state (checked first, then the other colour). */
    static ColorStateList stateList(int whenChecked, int otherwise) {
        return new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{whenChecked, otherwise});
    }

    /**
     * Material 3 card: a MaterialCardView (rounded container, hairline outline, ripple).
     * Children go into {@link #body}, a vertical box with the card padding.
     */
    static final class Card extends MaterialCardView {
        final LinearLayout body;

        Card(Context c, int color, float radiusDp, float padDp) {
            super(c);
            body = vbox(c);
            int p = dp(c, padDp);
            body.setPadding(p, p, p, p);
            super.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            setCardElevation(0f);
            setRadius(dp(c, radiusDp));
            setCardBackgroundColor(color);
            setStrokeWidth(dp(c, 1));
            setStrokeColor(DARK ? mix(color, 0xFFFFFFFF, 0.07f) : mix(color, 0xFF000000, 0.05f));
            setRippleColor(ColorStateList.valueOf(alpha(TEXT, 0.10f)));
        }

        private void add(View child, int index) {
            ViewGroup.LayoutParams p = child.getLayoutParams();
            body.addView(child, index, p != null ? p : matchWrapLp());
        }

        @Override public void addView(View child) { add(child, -1); }

        @Override public void addView(View child, int index) { add(child, index); }

        @Override public void addView(View child, ViewGroup.LayoutParams params) {
            if (child == body) super.addView(child, params);
            else body.addView(child, params);
        }

        @Override public void addView(View child, int index, ViewGroup.LayoutParams params) {
            if (child == body) super.addView(child, index, params);
            else body.addView(child, index, params);
        }
    }

    static Card card(Context c, int color) {
        return new Card(c, color, 28, 14);
    }

    static Card card(Context c, int color, float radiusDp, float padDp) {
        return new Card(c, color, radiusDp, padDp);
    }

    /** Material 3 dialog builder. Its dialogs are painted with this app's palette once shown. */
    static final class Dialog extends MaterialAlertDialogBuilder {
        Dialog(Context c) {
            super(c);
        }

        @Override
        public AlertDialog show() {
            AlertDialog d = super.show();
            styleDialog(d);
            return d;
        }
    }

    static Dialog dialog(Context c) {
        return new Dialog(c);
    }

    /** Window surface and button colours of an already-created dialog. Call after show(). */
    static void styleDialog(AlertDialog d) {
        if (d == null) return;
        if (d.getWindow() != null) d.getWindow().setBackgroundDrawable(round(d.getContext(), CARD, 28));
        android.widget.Button pos = d.getButton(AlertDialog.BUTTON_POSITIVE);
        if (pos != null) pos.setTextColor(ACCENT);
        android.widget.Button neg = d.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (neg != null) neg.setTextColor(MUTED);
    }

    /** Material 3 filter chip. {@code icon} is a glyph from {@link Icons}, or 0 for none. */
    static Chip chip(Context c, CharSequence label, int icon, boolean selected, View.OnClickListener l) {
        Chip ch = new Chip(c);
        ch.setText(label);
        ch.setCheckable(true);
        ch.setChecked(selected);
        ch.setCheckedIconVisible(false);
        ch.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        ch.setTextColor(stateList(TEXT, MUTED));
        ch.setChipBackgroundColor(stateList(CHIP_TOP, Color.TRANSPARENT));
        ch.setChipStrokeColor(stateList(CHIP_TOP, OUTLINE));
        ch.setChipStrokeWidth(dp(c, 1));
        ch.setRippleColor(ColorStateList.valueOf(alpha(TEXT, 0.10f)));
        if (icon != 0) {
            ch.setChipIcon(new Icons(icon, selected ? TEXT : MUTED));
            ch.setChipIconVisible(true);
        }
        ch.setOnClickListener(l);
        return ch;
    }

    static Chip chip(Context c, CharSequence label, boolean selected, View.OnClickListener l) {
        return chip(c, label, 0, selected, l);
    }

    /** Wrapping row of single-select chips. */
    static ChipGroup chipGroup(Context c) {
        ChipGroup g = new ChipGroup(c);
        g.setSingleSelection(true);
        g.setChipSpacing(dp(c, 8));
        return g;
    }

    /** Material 3 button: pill shape, filled with {@code fill} or outlined when {@code outlined}. */
    static MaterialButton button(Context c, String label, int fill, int fg, boolean outlined, boolean compact,
                                 View.OnClickListener l) {
        MaterialButton b = new MaterialButton(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 14 : 15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        if (outlined) {
            b.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
            b.setStrokeColor(ColorStateList.valueOf(OUTLINE));
            b.setStrokeWidth(dp(c, 1));
        } else {
            b.setBackgroundTintList(ColorStateList.valueOf(fill));
        }
        b.setRippleColor(ColorStateList.valueOf(alpha(fg, 0.12f)));
        b.setCornerRadius(dp(c, 100));
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setMinHeight(dp(c, compact ? 36 : 48));
        int ph = dp(c, compact ? 16 : 24), pv = dp(c, compact ? 6 : 12);
        b.setPadding(ph, pv, ph, pv);
        b.setOnClickListener(l);
        return b;
    }

    /** M3 filled button (primary). */
    static TextView primaryButton(Context c, String label, View.OnClickListener l) {
        return button(c, label, ACCENT, ON_ACCENT, false, false, l);
    }

    /** M3 outlined button. */
    static TextView outlineButton(Context c, String label, View.OnClickListener l) {
        return button(c, label, Color.TRANSPARENT, TEXT, true, false, l);
    }

    /** M3 filled tonal button (secondary). */
    static TextView tonalButton(Context c, String label, View.OnClickListener l) {
        return button(c, label, CHIP_SEL, TEXT, false, false, l);
    }

    /** Round icon-only button in the given colour. */
    static View iconButton(Context c, int kind, int color, View.OnClickListener l) {
        MaterialButton b = new MaterialButton(c);
        b.setText("");
        b.setIcon(new Icons(kind, color));
        b.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_START);
        b.setIconPadding(0);
        b.setIconSize(dp(c, 20));
        b.setBackgroundTintList(ColorStateList.valueOf(CARD));
        b.setCornerRadius(dp(c, 20));
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setMinHeight(dp(c, 48));      // 48 dp: the usual minimum touch target
        b.setMinimumWidth(dp(c, 48));
        b.setPadding(0, 0, 0, 0);
        b.setContentDescription(iconLabel(kind));   // read aloud by screen readers
        b.setOnClickListener(l);
        return b;
    }

    /** Screen-reader name for an icon-only button. */
    static String iconLabel(int kind) {
        switch (kind) {
            case Icons.INFO: return "About";
            case Icons.REFRESH: return "Refresh";
            case Icons.SETTINGS: return "Settings";
            case Icons.PHONE: return "Device";
            case Icons.CHIP: return "Chip";
            case Icons.FOLDER: return "Folder";
            case Icons.TERMINAL: return "Console";
            case Icons.PLUG: return "USB";
            case Icons.WARNING: return "Warning";
            case Icons.KEY: return "Key";
            case Icons.SAVE: return "Save";
            case Icons.CHECK: return "Check";
            case Icons.BOLT: return "Flash";
            case Icons.CLIPBOARD: return "Partition table";
            case Icons.BOX: return "Backup";
            case Icons.SIGNAL: return "IMEI and NV";
            case Icons.TRASH: return "Delete";
            case Icons.LOCK: return "Lock";
            case Icons.UNLOCK: return "Unlock";
            case Icons.SHIELD: return "Shield";
            case Icons.ERASER: return "Erase";
            case Icons.GRID: return "Grid";
            case Icons.WRENCH: return "Tools";
            case Icons.POWER: return "Power";
            case Icons.DOWNLOAD: return "Download";
            case Icons.DOC: return "Document";
            case Icons.A: return "Slot A";
            case Icons.B: return "Slot B";
            case Icons.CLOSE: return "Close";
            default: return "Button";
        }
    }

    /** One segment of a MaterialButtonToggleGroup (connection mode). */
    static MaterialButton segment(Context c, String label, int id) {
        MaterialButton b = new MaterialButton(c);
        b.setId(id);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(stateList(TEXT, MUTED));
        b.setBackgroundTintList(stateList(CHIP_TOP, Color.TRANSPARENT));
        b.setStrokeColor(ColorStateList.valueOf(OUTLINE));
        b.setStrokeWidth(dp(c, 1));
        b.setRippleColor(ColorStateList.valueOf(alpha(TEXT, 0.10f)));
        return b;
    }

    /** Material 3 outlined text field with a new text input inside. */
    static TextInputLayout field(Context c, CharSequence hint, boolean mono) {
        TextInputEditText e = new TextInputEditText(c);
        e.setSingleLine(true);
        if (mono) e.setTypeface(Typeface.MONOSPACE);
        return wrapEdit(e, hint);
    }

    /** Puts an existing EditText into a Material 3 outlined text field. A null hint keeps the EditText's own. */
    static TextInputLayout wrapEdit(EditText e, CharSequence hint) {
        TextInputLayout til = new TextInputLayout(e.getContext());
        til.setBoxBackgroundMode(2); // BOX_BACKGROUND_OUTLINED
        float r = dp(e.getContext(), 18);
        til.setBoxCornerRadii(r, r, r, r);
        til.setBoxStrokeColor(ACCENT);
        til.setDefaultHintTextColor(ColorStateList.valueOf(MUTED));
        til.setHint(hint != null ? hint : e.getHint());
        e.setHint(null);
        e.setTextColor(TEXT);
        e.setTextSize(14);
        til.addView(e);
        return til;
    }

    /** Material 3 checkbox. */
    static CheckBox checkBox(Context c, CharSequence text, boolean checked) {
        MaterialCheckBox b = new MaterialCheckBox(c);
        b.setText(text);
        b.setTextColor(TEXT);
        b.setTextSize(14);
        b.setChecked(checked);
        b.setButtonTintList(ColorStateList.valueOf(ACCENT));
        return b;
    }

    /** Material 3 switch with its label. */
    static CompoundButton switchRow(Context c, CharSequence text, boolean on) {
        MaterialSwitch s = new MaterialSwitch(c);
        s.setText(text);
        s.setTextColor(TEXT);
        s.setTextSize(14);
        s.setChecked(on);
        s.setTrackTintList(stateList(ACCENT, OUTLINE));
        s.setThumbTintList(stateList(ON_ACCENT, MUTED));
        return s;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(alpha(OUTLINE, 0.6f));
        return v;
    }

    static TextView badge(Context c, String label, int fg, int bg) {
        TextView t = text(c, label, 11, fg, true);
        t.setLetterSpacing(0.05f);
        t.setSingleLine(true);
        t.setBackground(round(c, bg, 8));
        t.setPadding(dp(c, 10), dp(c, 5), dp(c, 10), dp(c, 5));
        return t;
    }

    /** Inline banner: a tonal card with a leading icon. */
    static View banner(Context c, int kind, CharSequence msg, int bg, int fg) {
        Card card = new Card(c, bg, 16, 13);
        card.setStrokeWidth(0);
        LinearLayout l = hbox(c);
        if (kind != 0) l.addView(icon(c, kind, 17, fg), wrapLp(c, 0, 0, 11, 0));
        TextView m = text(c, msg, 13, fg, false);
        m.setLineSpacing(0, 1.2f);
        l.addView(m, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(l);
        return card;
    }

    static TextView mono(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color, false);
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    static TextView ellipsized(TextView t, int maxLines) {
        t.setMaxLines(maxLines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    static int alpha(int color, float a) {
        return Color.argb(Math.round(a * 255), Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Widest the content column gets, so tablets and big screens do not stretch everything edge to edge. */
    static final int MAX_CONTENT_DP = 640;

    /** Vertical box that never grows wider than {@link #MAX_CONTENT_DP}. */
    static class Capped extends LinearLayout {
        private final int maxPx;
        Capped(Context c) {
            super(c);
            setOrientation(VERTICAL);
            maxPx = dp(c, MAX_CONTENT_DP);
        }
        @Override
        protected void onMeasure(int w, int h) {
            int size = MeasureSpec.getSize(w);
            if (size > maxPx) w = MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.EXACTLY);
            super.onMeasure(w, h);
        }
    }

    /** Horizontal variant of {@link Capped}. */
    static class CappedRow extends LinearLayout {
        private final int maxPx;
        CappedRow(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            maxPx = dp(c, MAX_CONTENT_DP);
        }
        @Override
        protected void onMeasure(int w, int h) {
            int size = MeasureSpec.getSize(w);
            if (size > maxPx) w = MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.EXACTLY);
            super.onMeasure(w, h);
        }
    }

    /** Tile columns for the current window: 2 on phones, 3 on wide screens, 4 on very wide ones. */
    static int tileColumns(Context c) {
        float wdp = c.getResources().getConfiguration().screenWidthDp;
        float avail = Math.min(wdp, MAX_CONTENT_DP) - 24;
        return avail >= 620 ? 4 : avail >= 460 ? 3 : 2;
    }

    /** Tile / card background: flat container lightly tinted with the accent tile colour. */
    static int tinted(int accent) {
        return mix(CARD, accent, 0.18f);
    }

    /** Rounded square holding one glyph, used as the icon of tiles and cards. */
    static TextView iconBox(Context c, String glyph, int bg, int fg, int sizeDp) {
        TextView t = new TextView(c);
        t.setText(glyph);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp * 0.42f);
        t.setTextColor(fg);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(c, bg, sizeDp * 0.32f));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return t;
    }

    /** A tinted vector icon from {@link Icons} inside a rounded square. */
    static View iconBox(Context c, int kind, int bg, int fg, int sizeDp) {
        FrameLayout box = new FrameLayout(c);
        box.setBackground(round(c, bg, sizeDp * 0.32f));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        box.addView(icon(c, kind, sizeDp * 0.52f, fg), new FrameLayout.LayoutParams(
                dp(c, sizeDp), dp(c, sizeDp), Gravity.CENTER));
        return box;
    }

    /** Standalone tinted icon view; icons are pre-scaled, so the view must not scale them. */
    static ImageView icon(Context c, int kind, float sizeDp, int color) {
        int px = dp(c, sizeDp);
        ImageView v = new ImageView(c);
        Icons d = new Icons(kind, color);
        d.setBounds(0, 0, px, px);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setImageDrawable(d);
        return v;
    }

    /** Small uppercase section label. */
    static TextView section(Context c, String label, int accent) {
        TextView t = text(c, label.toUpperCase(java.util.Locale.US), 11, accent, true);
        t.setLetterSpacing(0.12f);
        return t;
    }
}
