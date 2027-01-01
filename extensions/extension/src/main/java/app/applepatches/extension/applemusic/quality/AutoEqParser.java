package app.applepatches.extension.applemusic.quality;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses standard AutoEq {@code ParametricEQ.txt} and {@code GraphicEQ.txt} profiles into
 * {@link EqualizerDsp.Profile} values (preamp + low/high shelves + 10 peaking bands).
 */
public final class AutoEqParser {
    public static final float[] STANDARD_FREQS = {
            31.5f, 63f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f
    };

    private static final Pattern PREAMP_PATTERN =
            Pattern.compile("(?im)^\\s*Preamp\\s*:\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*dB");
    private static final Pattern FILTER_PATTERN =
            Pattern.compile("(?im)^\\s*Filter\\s+\\d+\\s*:\\s*ON\\s+(PK|LSC|HSC)\\s+Fc\\s+(\\d+(?:\\.\\d+)?)\\s*Hz\\s+Gain\\s+([+-]?\\d+(?:\\.\\d+)?)\\s*dB(?:\\s+Q\\s+(\\d+(?:\\.\\d+)?))?");
    private static final Pattern GRAPHIC_EQ_LINE =
            Pattern.compile("(?im)^\\s*GraphicEQ\\s*:\\s*(.+)$");

    private AutoEqParser() {}

    public static EqualizerDsp.Profile parse(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (trimmed.isEmpty()) return null;

        float preampDb = 0f;
        Matcher pm = PREAMP_PATTERN.matcher(trimmed);
        if (pm.find()) {
            preampDb = clampGain(parseFloat(pm.group(1), 0f));
        }

        Matcher gm = GRAPHIC_EQ_LINE.matcher(trimmed);
        if (gm.find()) {
            return parseGraphicEq(gm.group(1), preampDb);
        }

        return parseParametricEq(trimmed, preampDb);
    }

    private static EqualizerDsp.Profile parseParametricEq(String text, float preampDb) {
        float bassShelfDb = 0f;
        float trebleShelfDb = 0f;
        float[] freqs = Arrays.copyOf(STANDARD_FREQS, STANDARD_FREQS.length);
        float[] gains = new float[STANDARD_FREQS.length];
        float[] qs = new float[STANDARD_FREQS.length];
        Arrays.fill(qs, EqualizerDsp.DEFAULT_BAND_Q);
        boolean[] used = new boolean[STANDARD_FREQS.length];

        List<float[]> extraBands = new ArrayList<>();
        Matcher m = FILTER_PATTERN.matcher(text);
        int matched = 0;
        while (m.find()) {
            String type = m.group(1).toUpperCase(Locale.ROOT);
            float fc = parseFloat(m.group(2), 1000f);
            float gain = clampGain(parseFloat(m.group(3), 0f));
            float q = clampQ(parseFloat(m.group(4), EqualizerDsp.DEFAULT_BAND_Q));
            if (fc < 10f || fc > 24000f) continue;
            matched++;

            if ("LSC".equals(type)) {
                bassShelfDb = clampGain(bassShelfDb + gain);
            } else if ("HSC".equals(type)) {
                trebleShelfDb = clampGain(trebleShelfDb + gain);
            } else {
                int best = nearestBand(fc, used);
                if (best >= 0) {
                    freqs[best] = fc;
                    gains[best] = gain;
                    qs[best] = q;
                    used[best] = true;
                } else {
                    extraBands.add(new float[]{fc, gain, q});
                }
            }
        }
        if (matched == 0) return null;

        // Fold any filters beyond the 10 slots into their nearest peaking band gain.
        for (float[] extra : extraBands) {
            int nearest = nearestBand(extra[0], null);
            if (nearest >= 0) {
                gains[nearest] = clampGain(gains[nearest] + extra[1]);
            }
        }

        // If the user imported a boost without an explicit negative preamp, keep safe headroom.
        boolean hasExplicitPreamp = PREAMP_PATTERN.matcher(text).find();
        if (!hasExplicitPreamp) {
            float peak = Math.max(Math.max(0f, bassShelfDb), Math.max(0f, trebleShelfDb));
            for (float g : gains) peak = Math.max(peak, g);
            if (peak > 0f) preampDb = clampGain(-peak);
        }

        return new EqualizerDsp.Profile(
                EqualizerDsp.PRESET_AUTO_EQ, preampDb, bassShelfDb, trebleShelfDb, freqs, gains, qs);
    }

    private static EqualizerDsp.Profile parseGraphicEq(String spec, float preampDb) {
        String[] pairs = spec.split(";");
        List<float[]> points = new ArrayList<>();
        for (String pair : pairs) {
            String[] parts = pair.trim().split("\\s+");
            if (parts.length < 2) continue;
            float f = parseFloat(parts[0], -1f);
            float g = parseFloat(parts[1], Float.NaN);
            if (f >= 10f && f <= 24000f && Float.isFinite(g)) {
                points.add(new float[]{f, g});
            }
        }
        if (points.isEmpty()) return null;

        float[] freqs = Arrays.copyOf(STANDARD_FREQS, STANDARD_FREQS.length);
        float[] gains = new float[STANDARD_FREQS.length];
        float[] qs = new float[STANDARD_FREQS.length];
        Arrays.fill(qs, EqualizerDsp.DEFAULT_BAND_Q);

        float maxGain = 0f;
        for (int i = 0; i < freqs.length; i++) {
            gains[i] = clampGain(interpolateLogFreq(points, freqs[i]));
            if (gains[i] > maxGain) maxGain = gains[i];
        }
        if (preampDb == 0f && maxGain > 0f) {
            preampDb = clampGain(-maxGain);
        }
        return new EqualizerDsp.Profile(
                EqualizerDsp.PRESET_AUTO_EQ, preampDb, 0f, 0f, freqs, gains, qs);
    }

    private static float interpolateLogFreq(List<float[]> points, float targetHz) {
        if (targetHz <= points.get(0)[0]) return points.get(0)[1];
        float last = points.get(points.size() - 1)[0];
        if (targetHz >= last) return points.get(points.size() - 1)[1];
        double logTarget = Math.log(targetHz);
        for (int i = 1; i < points.size(); i++) {
            float[] a = points.get(i - 1);
            float[] b = points.get(i);
            if (targetHz <= b[0]) {
                double la = Math.log(a[0]);
                double lb = Math.log(b[0]);
                double u = lb > la ? (logTarget - la) / (lb - la) : 0.0;
                return (float) (a[1] + (b[1] - a[1]) * u);
            }
        }
        return points.get(points.size() - 1)[1];
    }

    private static int nearestBand(float hz, boolean[] used) {
        double logHz = Math.log(Math.max(10f, hz));
        int bestIdx = -1;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < STANDARD_FREQS.length; i++) {
            if (used != null && used[i]) continue;
            double d = Math.abs(Math.log(STANDARD_FREQS[i]) - logHz);
            if (d < bestDist) {
                bestDist = d;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    private static float parseFloat(String raw, float fallback) {
        if (raw == null) return fallback;
        try {
            float v = Float.parseFloat(raw.trim());
            return Float.isFinite(v) ? v : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static float clampGain(float db) {
        if (!Float.isFinite(db)) return 0f;
        return Math.max(EqualizerDsp.MIN_GAIN_DB, Math.min(EqualizerDsp.MAX_GAIN_DB, db));
    }

    private static float clampQ(float q) {
        if (!Float.isFinite(q)) return EqualizerDsp.DEFAULT_BAND_Q;
        return Math.max(0.2f, Math.min(12.0f, q));
    }
}
