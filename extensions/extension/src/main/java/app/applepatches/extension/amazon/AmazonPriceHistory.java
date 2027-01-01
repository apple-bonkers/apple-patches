package app.applepatches.extension.amazon;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AmazonPriceHistory {
    private static final Pattern ASIN_PATTERN = Pattern.compile(
            "(?:/dp/|/gp/product/|/gp/aw/d/|/product/)([A-Z0-9]{10})(?:[/?#]|$)",
            Pattern.CASE_INSENSITIVE
    );
    private static final String[] TIME_RANGES = {"1m", "3m", "6m", "1y", "all"};
    private static final String[] TIME_LABELS = {"1M", "3M", "6M", "1Y", "All"};

    private static Handler mainHandler;
    private static final WeakHashMap<WebView, TextView> BUTTONS = new WeakHashMap<>();

    private AmazonPriceHistory() {}

    private static void postMain(Runnable action) {
        Handler h = mainHandler;
        if (h == null) {
            h = new Handler(Looper.getMainLooper());
            mainHandler = h;
        }
        h.post(action);
    }

    public static String extractAsin(String url) {
        if (url == null || url.isEmpty()) return null;
        Matcher m = ASIN_PATTERN.matcher(url);
        if (m.find()) {
            return m.group(1).toUpperCase(Locale.US);
        }
        return null;
    }

    public static String regionFromUrl(String url) {
        if (url == null || url.isEmpty()) return "us";
        String lower = url.toLowerCase(Locale.US);
        if (lower.contains("amazon.co.uk")) return "uk";
        if (lower.contains("amazon.de")) return "de";
        if (lower.contains("amazon.ca")) return "ca";
        if (lower.contains("amazon.fr")) return "fr";
        if (lower.contains("amazon.it")) return "it";
        if (lower.contains("amazon.es")) return "es";
        if (lower.contains("amazon.co.jp")) return "jp";
        if (lower.contains("amazon.in")) return "in";
        if (lower.contains("amazon.com.au")) return "au";
        if (lower.contains("amazon.com.mx")) return "mx";
        if (lower.contains("amazon.com.br")) return "br";
        return "us";
    }

    public static String chartUrl(String region, String asin, String timeRange) {
        String r = region == null || region.isEmpty() ? "us" : region;
        String tp = timeRange == null || timeRange.isEmpty() ? "all" : timeRange;
        return "https://charts.camelcamelcamel.com/" + r + "/" + asin
                + "/amazon-new-used.png?force=1&zero=0&w=720&h=440&desired=false&legend=1&ilt=1&tp="
                + tp + "&fo=0&lang=en";
    }

    public static void onPageFinished(WebView view, String url) {
        if (view == null) return;
        postMain(() -> {
            String asin = extractAsin(url);
            if (asin == null) {
                hideButton(view);
                return;
            }
            String region = regionFromUrl(url);
            showButton(view, region, asin);
        });
    }

    private static void hideButton(WebView view) {
        TextView btn = BUTTONS.get(view);
        if (btn != null) {
            btn.setVisibility(View.GONE);
        }
    }

    private static void showButton(WebView view, String region, String asin) {
        try {
            Context ctx = view.getContext();
            TextView btn = BUTTONS.get(view);
            if (btn == null) {
                ViewParent parent = view.getParent();
                if (!(parent instanceof FrameLayout container)) {
                    return;
                }
                btn = new TextView(ctx);
                btn.setText("Price History");
                btn.setTextColor(Color.WHITE);
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                btn.setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8));
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(0xE61F2937);
                bg.setCornerRadius(dp(ctx, 20));
                bg.setStroke(dp(ctx, 1), 0x55FF9900);
                btn.setBackground(bg);
                btn.setElevation(dp(ctx, 6));

                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.END
                );
                lp.setMargins(0, 0, dp(ctx, 16), dp(ctx, 20));
                container.addView(btn, lp);
                BUTTONS.put(view, btn);
            }
            final String fRegion = region;
            final String fAsin = asin;
            btn.setOnClickListener(v -> {
                Activity activity = findActivity(view.getContext());
                if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                    showChartDialog(activity, fRegion, fAsin);
                }
            });
            btn.setVisibility(View.VISIBLE);
        } catch (Throwable ignored) {
        }
    }

    private static void showChartDialog(Activity activity, String region, String asin) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(activity, 16);
        root.setPadding(pad, pad, pad, pad);
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xF514171A);
        card.setCornerRadius(dp(activity, 18));
        card.setStroke(dp(activity, 1), 0x33FFFFFF);
        root.setBackground(card);

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(activity);
        title.setText("Price History • " + asin);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = new TextView(activity);
        close.setText("✕");
        close.setTextColor(0xCCFFFFFF);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        close.setOnClickListener(v -> dialog.dismiss());
        header.addView(close);
        root.addView(header);

        FrameLayout chartBox = new FrameLayout(activity);
        chartBox.setMinimumHeight(dp(activity, 200));
        LinearLayout.LayoutParams chartLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 210));
        chartLp.topMargin = dp(activity, 12);
        ImageView chartView = new ImageView(activity);
        chartView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        chartBox.addView(chartView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ProgressBar spinner = new ProgressBar(activity);
        chartBox.addView(spinner, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(chartBox, chartLp);

        LinearLayout rangeRow = new LinearLayout(activity);
        rangeRow.setOrientation(LinearLayout.HORIZONTAL);
        rangeRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rangeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rangeLp.topMargin = dp(activity, 10);
        TextView[] chips = new TextView[TIME_RANGES.length];
        Runnable[] loaders = new Runnable[TIME_RANGES.length];
        for (int i = 0; i < TIME_RANGES.length; i++) {
            final int idx = i;
            TextView chip = new TextView(activity);
            chip.setText(TIME_LABELS[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
            chips[i] = chip;
            loaders[i] = () -> {
                for (int j = 0; j < chips.length; j++) {
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(dp(activity, 14));
                    bg.setColor(j == idx ? 0xFFFF9900 : 0x26FFFFFF);
                    chips[j].setBackground(bg);
                    chips[j].setTextColor(j == idx ? Color.BLACK : Color.WHITE);
                }
                loadChartImage(activity, chartUrl(region, asin, TIME_RANGES[idx]), chartView, spinner);
            };
            chip.setOnClickListener(v -> loaders[idx].run());
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.setMargins(dp(activity, 4), 0, dp(activity, 4), 0);
            rangeRow.addView(chip, cp);
        }
        root.addView(rangeRow, rangeLp);

        LinearLayout links = new LinearLayout(activity);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams linksLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        linksLp.topMargin = dp(activity, 12);
        String cccDomain = "us".equals(region) ? "camelcamelcamel.com" : region + ".camelcamelcamel.com";
        links.addView(linkButton(activity, "Open CamelCamelCamel",
                "https://" + cccDomain + "/product/" + asin));
        links.addView(linkButton(activity, "Open Keepa",
                "https://keepa.com/#!product/" + keepaDomainId(region) + "-" + asin));
        root.addView(links, linksLp);

        dialog.setContentView(root, new ViewGroup.LayoutParams(
                Math.min(dp(activity, 360), activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 32)),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.show();
        loaders[TIME_RANGES.length - 1].run();
    }

    private static TextView linkButton(Activity activity, String label, String url) {
        TextView btn = new TextView(activity);
        btn.setText(label);
        btn.setTextColor(0xFFFF9900);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 8));
        btn.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Throwable ignored) {
                Toast.makeText(activity, url, Toast.LENGTH_SHORT).show();
            }
        });
        return btn;
    }

    private static int keepaDomainId(String region) {
        switch (region) {
            case "uk": return 2;
            case "de": return 3;
            case "fr": return 4;
            case "jp": return 5;
            case "ca": return 6;
            case "it": return 8;
            case "es": return 9;
            case "in": return 10;
            case "mx": return 11;
            case "br": return 12;
            case "au": return 13;
            default: return 1;
        }
    }

    private static void loadChartImage(Activity activity, String imageUrl, ImageView target, ProgressBar spinner) {
        spinner.setVisibility(View.VISIBLE);
        Thread t = new Thread(() -> {
            Bitmap bmp = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(imageUrl).openConnection();
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(10_000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)");
                if (conn.getResponseCode() == 200) {
                    try (InputStream in = conn.getInputStream()) {
                        bmp = BitmapFactory.decodeStream(in);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            final Bitmap result = bmp;
            postMain(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                spinner.setVisibility(View.GONE);
                if (result != null) {
                    target.setImageBitmap(result);
                } else {
                    Toast.makeText(activity, "Could not load price chart", Toast.LENGTH_SHORT).show();
                }
            });
        }, "AmazonPriceChart");
        t.setDaemon(true);
        t.start();
    }

    private static Activity findActivity(Context context) {
        Context c = context;
        while (c instanceof ContextWrapper wrapper) {
            if (c instanceof Activity a) return a;
            c = wrapper.getBaseContext();
        }
        return null;
    }

    private static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
