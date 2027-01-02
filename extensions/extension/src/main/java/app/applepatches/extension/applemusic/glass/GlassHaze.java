package app.applepatches.extension.applemusic.glass;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.os.Build;
import android.util.Log;
import android.util.LruCache;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

public final class GlassHaze {
    public interface Node {
        void glassRefreshHaze();
    }

    private static final class EffectKey {
        final float width;
        final float height;
        final float left;
        final float top;
        final float pixels;
        final boolean dark;
        final GlassAppearance appearance;
        private final int hash;

        EffectKey(float width, float height, float left, float top, float pixels, boolean dark,
                  GlassAppearance appearance) {
            this.width = width;
            this.height = height;
            this.left = left;
            this.top = top;
            this.pixels = pixels;
            this.dark = dark;
            this.appearance = appearance;
            int h = Float.floatToIntBits(width);
            h = 31 * h + Float.floatToIntBits(height);
            h = 31 * h + Float.floatToIntBits(left);
            h = 31 * h + Float.floatToIntBits(top);
            h = 31 * h + Float.floatToIntBits(pixels);
            h = 31 * h + (dark ? 1231 : 1237);
            h = 31 * h + (appearance != null ? appearance.hashCode() : 0);
            this.hash = h;
        }

        boolean matches(float width, float height, float left, float top, float pixels, boolean dark,
                        GlassAppearance appearance) {
            return Float.floatToIntBits(this.width) == Float.floatToIntBits(width)
                    && Float.floatToIntBits(this.height) == Float.floatToIntBits(height)
                    && Float.floatToIntBits(this.left) == Float.floatToIntBits(left)
                    && Float.floatToIntBits(this.top) == Float.floatToIntBits(top)
                    && Float.floatToIntBits(this.pixels) == Float.floatToIntBits(pixels)
                    && this.dark == dark
                    && Objects.equals(this.appearance, appearance);
        }

        @Override public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof EffectKey other)) return false;
            return hash == other.hash && matches(other.width, other.height, other.left, other.top,
                    other.pixels, other.dark, other.appearance);
        }

        @Override public int hashCode() {
            return hash;
        }
    }

    private static final class CacheEntry {
        final EffectKey key;
        final RenderEffect effect;

        CacheEntry(EffectKey key, RenderEffect effect) {
            this.key = key;
            this.effect = effect;
        }
    }

    private static final Set<Node> nodes = Collections.newSetFromMap(new WeakHashMap<>());
    private static final LruCache<EffectKey, RenderEffect> effects = new LruCache<>(16);
    private static volatile CacheEntry lastEntry;

    private GlassHaze() {}

    public static void track(Node node) {
        nodes.add(node);
    }

    static void refresh() {
        for (Node node : nodes) node.glassRefreshHaze();
    }

    public static RenderEffect create(Context context, float blurDp, float scale, long size, long offset) {
        if (Build.VERSION.SDK_INT < 33 || !Float.isFinite(scale) || scale <= 0f) return null;
        float density = context.getResources().getDisplayMetrics().density;
        float width = Float.intBitsToFloat((int) (size >>> 32));
        float height = Float.intBitsToFloat((int) size);
        float left = Float.intBitsToFloat((int) (offset >>> 32));
        float top = Float.intBitsToFloat((int) offset);
        if (!GlassTabletPolicy.isHazeControl(blurDp, width / density, height / density)
                || !Float.isFinite(left) || !Float.isFinite(top)) return null;
        boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return effect(width * scale, height * scale, left * scale, top * scale, density * scale, dark,
                GlassPreferences.load(context));
    }

    static RenderEffect effect(float width, float height, float left, float top, float pixels, boolean dark,
                               GlassAppearance appearance) {
        if (Build.VERSION.SDK_INT < 33) return null;
        CacheEntry last = lastEntry;
        if (last != null && last.key.matches(width, height, left, top, pixels, dark, appearance)) {
            return last.effect;
        }
        EffectKey key = new EffectKey(width, height, left, top, pixels, dark, appearance);
        RenderEffect cached = effects.get(key);
        if (cached != null) {
            lastEntry = new CacheEntry(key, cached);
            return cached;
        }
        try {
            RuntimeShader shader = new RuntimeShader(GlassShaders.HAZE);
            shader.setFloatUniform("extent", width, height);
            shader.setFloatUniform("captureSize", width + left, height + top);
            shader.setFloatUniform("center", left + width / 2f, top + height / 2f);
            shader.setFloatUniform("cornerRadius", Math.min(width, height) / 2f);
            shader.setFloatUniform("density", pixels);
            shader.setFloatUniform("dark", dark ? 1f : 0f);
            shader.setFloatUniform("blurScale", appearance.blurScale);
            shader.setFloatUniform("tint", appearance.tint);
            shader.setFloatUniform("light", -0.35f, -0.85f);
            float blur = 2f * pixels * appearance.blurScale;
            RenderEffect effect = RenderEffect.createRuntimeShaderEffect(shader, "scene");
            if (blur > 0f) {
                effect = RenderEffect.createChainEffect(effect, RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
            }
            effects.put(key, effect);
            lastEntry = new CacheEntry(key, effect);
            return effect;
        } catch (IllegalArgumentException exception) {
            Log.w(LiquidGlass.TAG, "Using native control background", exception);
            return null;
        }
    }
}
