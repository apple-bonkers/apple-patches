package app.applepatches.extension.applemusic.appearance;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Clean, Apple Music–styled frosted-glass modal dialog matching {@link SettingsPage}'s palette,
 * typography, rounded card surface, and subtle dividers so popup menus blend seamlessly into the app
 * while staying crisp and legible.
 */
public final class SettingsDialog {
    public final Activity activity;
    public final Dialog dialog;
    public final boolean dark;
    public final int surface;
    public final int fieldFill;
    public final int primary;
    public final int secondary;
    public final int accent;
    public final int separator;
    public final Typeface regular;
    public final Typeface semibold;

    private final LinearLayout card;
    private final LinearLayout body;
    private final LinearLayout buttons;
    private final View buttonDivider;
    private final List<TextView> choiceChecks = new ArrayList<>();
    private final List<TextView> choiceLabels = new ArrayList<>();

    public SettingsDialog(Activity activity, String title) {
        this.activity = activity;
        int baseBg = resolveColor("background_color", 0xFF1C1C1E);
        // Never use tertiary_fill_color directly as a modal background (it is very transparent in Apple Music).
        this.dark = Color.luminance(baseBg) < 0.5;
        boolean blurSupported = isCrossWindowBlurEnabled(activity);

        // High-opacity frosted tint over the opaque base color so text never bleeds through.
        int rgbBase = dark ? 0x222225 : 0xF7F7FA;
        int alpha = blurSupported ? (dark ? 0xDA : 0xDC) : (dark ? 0xF5 : 0xF8);
        this.surface = (alpha << 24) | rgbBase;
        this.fieldFill = dark ? 0x29FFFFFF : 0x14000000;
        this.primary = resolveColor("label_color", dark ? Color.WHITE : 0xFF000000);
        this.secondary = resolveColor("secondary_label_color", dark ? 0xFFB0B0B6 : 0xFF636366);
        this.accent = resolveColor("key_color", 0xFFFA2D48);
        this.separator = dark ? 0x2EFFFFFF : 0x1F000000;
        int rimBorder = dark ? 0x42FFFFFF : 0x26000000;
        this.regular = resolveFont("regular", Typeface.DEFAULT);
        this.semibold = resolveFont("semibold", Typeface.DEFAULT_BOLD);

        dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(surface);
        bg.setCornerRadius(dp(20));
        bg.setStroke(Math.max(1, dp(1)), rimBorder);
        card.setBackground(bg);
        card.setClipToOutline(true);
        if (Build.VERSION.SDK_INT >= 29) card.setForceDarkAllowed(false);

        TextView heading = new TextView(activity);
        heading.setText(title);
        heading.setTextSize(17f);
        heading.setTypeface(semibold);
        heading.setTextColor(primary);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(dp(20), dp(18), dp(20), dp(14));
        heading.setSingleLine(true);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        card.addView(divider(), new LinearLayout.LayoutParams(-1, 1));

        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        card.addView(body, new LinearLayout.LayoutParams(-1, -2));

        buttonDivider = divider();
        buttonDivider.setVisibility(View.GONE);
        card.addView(buttonDivider, new LinearLayout.LayoutParams(-1, 1));

        buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        buttons.setPadding(dp(10), dp(6), dp(10), dp(8));
        buttons.setVisibility(View.GONE);
        card.addView(buttons, new LinearLayout.LayoutParams(-1, -2));

        dialog.setContentView(card);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(dark ? 0.55f : 0.35f);
            if (Build.VERSION.SDK_INT >= 31 && blurSupported) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.setBlurBehindRadius(dp(28));
                window.setAttributes(lp);
            }
            DisplayMetrics dm = activity.getResources().getDisplayMetrics();
            int maxWidth = Math.min(dm.widthPixels - dp(48), dp(420));
            window.setLayout(maxWidth, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private static boolean isCrossWindowBlurEnabled(Activity activity) {
        if (Build.VERSION.SDK_INT < 31 || activity == null) return false;
        try {
            WindowManager wm = activity.getWindowManager();
            return wm != null && wm.isCrossWindowBlurEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public SettingsDialog setBody(View view) {
        body.removeAllViews();
        body.addView(view, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    public SettingsDialog setSingleChoiceItems(String[] items, int checkedIndex, boolean dismissOnSelect,
                                               IntConsumer onSelect) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        choiceChecks.clear();
        choiceLabels.clear();

        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(-1, 1);
                sepLp.setMarginStart(dp(20));
                sepLp.setMarginEnd(dp(20));
                list.addView(divider(), sepLp);
            }
            final int idx = i;
            boolean selected = i == checkedIndex;

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(50));
            row.setPadding(dp(20), dp(12), dp(20), dp(12));
            row.setBackground(ripple());
            row.setFocusable(true);
            row.setClickable(true);

            TextView label = new TextView(activity);
            label.setText(items[i]);
            label.setTextSize(15.5f);
            label.setTypeface(selected ? semibold : regular);
            label.setTextColor(selected ? accent : primary);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView check = new TextView(activity);
            check.setText("✓");
            check.setTextSize(16f);
            check.setTypeface(semibold);
            check.setTextColor(accent);
            check.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(-2, -2);
            checkLp.setMarginStart(dp(12));
            row.addView(check, checkLp);

            choiceLabels.add(label);
            choiceChecks.add(check);

            row.setOnClickListener(v -> {
                updateCheckedVisual(idx);
                if (onSelect != null) onSelect.accept(idx);
                if (dismissOnSelect) dismiss();
            });
            list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        scroll.addView(list, new LinearLayout.LayoutParams(-1, -2));
        return setBody(scroll);
    }

    private void updateCheckedVisual(int checkedIndex) {
        for (int i = 0; i < choiceChecks.size(); i++) {
            boolean selected = i == checkedIndex;
            choiceChecks.get(i).setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
            choiceLabels.get(i).setTextColor(selected ? accent : primary);
            choiceLabels.get(i).setTypeface(selected ? semibold : regular);
        }
    }

    public SettingsDialog addActionButton(String label, boolean emphasized, boolean dismissOnClick,
                                          Runnable onClick) {
        buttonDivider.setVisibility(View.VISIBLE);
        buttons.setVisibility(View.VISIBLE);

        TextView btn = new TextView(activity);
        btn.setText(label);
        btn.setTextSize(15f);
        btn.setTypeface(emphasized ? semibold : regular);
        btn.setTextColor(emphasized ? accent : secondary);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(42));
        btn.setPadding(dp(14), dp(8), dp(14), dp(8));
        btn.setBackground(roundedRipple(10));
        btn.setSingleLine(true);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setOnClickListener(v -> {
            if (onClick != null) onClick.run();
            if (dismissOnClick) dismiss();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(dp(4));
        buttons.addView(btn, lp);
        return this;
    }

    public SettingsDialog addSpacer() {
        View spacer = new View(activity);
        buttons.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        return this;
    }

    public GradientDrawable roundedField() {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fieldFill);
        gd.setCornerRadius(dp(10));
        gd.setStroke(Math.max(1, dp(1) / 2), separator);
        return gd;
    }

    public void show() {
        if (activity != null && !activity.isFinishing()) {
            dialog.show();
        }
    }

    public void dismiss() {
        try {
            if (dialog.isShowing()) dialog.dismiss();
        } catch (IllegalArgumentException ignored) {
        }
    }

    public boolean isShowing() {
        return dialog.isShowing();
    }

    public View divider() {
        View line = new View(activity);
        line.setBackgroundColor(separator);
        return line;
    }

    public int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private RippleDrawable ripple() {
        int maskColor = Color.argb(30, Color.red(primary), Color.green(primary), Color.blue(primary));
        return new RippleDrawable(ColorStateList.valueOf(maskColor), null, new ColorDrawable(Color.WHITE));
    }

    private RippleDrawable roundedRipple(int radiusDp) {
        int maskColor = Color.argb(30, Color.red(primary), Color.green(primary), Color.blue(primary));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(radiusDp));
        return new RippleDrawable(ColorStateList.valueOf(maskColor), null, mask);
    }

    private int resolveColor(String name, int fallback) {
        int id = resourceId("color", name);
        if (id == 0) return fallback;
        try {
            return activity.getColor(id);
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private Typeface resolveFont(String name, Typeface fallback) {
        int id = resourceId("font", name);
        if (id == 0) return fallback;
        try {
            Typeface tf = activity.getResources().getFont(id);
            return tf != null ? tf : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private int resourceId(String type, String name) {
        return activity.getResources().getIdentifier(name, type, activity.getPackageName());
    }
}
