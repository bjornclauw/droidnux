package app.droidnux.color;

import blend.Blend;
import dynamiccolor.ColorSpec.SpecVersion;
import dynamiccolor.DynamicScheme;
import dynamiccolor.DynamicScheme.Platform;
import dynamiccolor.MaterialDynamicColors;
import dynamiccolor.Variant;
import hct.Hct;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import palettes.TonalPalette;
import quantize.QuantizerCelebi;
import scheme.SchemeTonalSpot;
import score.Score;

/**
 * The Material You colours for a wallpaper, as used by DroidNux: the same
 * quantizer, scoring, TonalSpot scheme and 2025 spec as KDE Material You Colors
 * 2.3.0, with the wallpaper resized to 128px using Lanczos first.
 */
public final class DroidNuxPalette {
    private DroidNuxPalette() {}

    /** A static text colour and its container, as the KDE tool makes them. */
    public static final class CustomColor {
        public final int color;
        public final int onColor;
        public final int container;
        public final int onContainer;

        CustomColor(int color, int onColor, int container, int onContainer) {
            this.color = color;
            this.onColor = onColor;
            this.container = container;
            this.onContainer = onContainer;
        }
    }

    /** The chosen seed, the 2025 roles, the ranked image colours and the tonal palettes. */
    public static final class Palette {
        public final int seed;
        public final List<Integer> best;
        public final Map<String, Integer> dark;
        public final Map<String, Integer> light;
        public final Map<String, CustomColor> extrasDark;
        public final Map<String, CustomColor> extrasLight;
        /** The six tonal palettes, 100 tones each. */
        public final Map<String, int[]> tones;

        Palette(
                int seed,
                List<Integer> best,
                Map<String, Integer> dark,
                Map<String, Integer> light,
                Map<String, CustomColor> extrasDark,
                Map<String, CustomColor> extrasLight,
                Map<String, int[]> tones) {
            this.seed = seed;
            this.best = best;
            this.dark = dark;
            this.light = light;
            this.extrasDark = extrasDark;
            this.extrasLight = extrasLight;
            this.tones = tones;
        }
    }

    private static final int[] BASE_EXTRAS = {
        0xff2980b9, // link
        0xff9b59b6, // visited
        0xffda4453, // negative
        0xfff67400, // neutral
        0xff27ae60, // positive
    };
    private static final String[] EXTRA_NAMES = {"link", "visited", "negative", "neutral", "positive"};

    /** ARGB pixels to a palette. */
    public static Palette fromPixels(int[] pixels, int width, int height) {
        int[] small = resize(pixels, width, height, 128);
        Map<Integer, Integer> quantized = QuantizerCelebi.quantize(small, 128);
        List<Integer> ranked = new ArrayList<>(Score.score(quantized, 7, 0xff4285f4, true));
        return fromSeed(ranked.get(0), ranked);
    }

    /** A palette from a chosen seed and ranked colours (for tests and explicit seeds). */
    public static Palette fromSeed(int seed, List<Integer> best) {
        Hct source = Hct.fromInt(seed);
        SchemeTonalSpot darkScheme = new SchemeTonalSpot(source, true, 0.0, SpecVersion.SPEC_2025, Platform.PHONE);
        SchemeTonalSpot lightScheme = new SchemeTonalSpot(source, false, 0.0, SpecVersion.SPEC_2025, Platform.PHONE);
        return new Palette(
                seed,
                best,
                roles(darkScheme),
                roles(lightScheme),
                extras(darkScheme),
                extras(lightScheme),
                tones(darkScheme));
    }

    /** The named 2025 roles for a scheme, with the KDE tool's tone/chroma rounding. */
    public static Map<String, Integer> roles(DynamicScheme scheme) {
        MaterialDynamicColors c = new MaterialDynamicColors();
        Map<String, Integer> out = new LinkedHashMap<>();
        out.put("primary", kdeColor(c.primary(), scheme));
        out.put("onPrimary", kdeColor(c.onPrimary(), scheme));
        out.put("primaryContainer", kdeColor(c.primaryContainer(), scheme));
        out.put("onPrimaryContainer", kdeColor(c.onPrimaryContainer(), scheme));
        out.put("primaryFixed", kdeColor(c.primaryFixed(), scheme));
        out.put("primaryFixedDim", kdeColor(c.primaryFixedDim(), scheme));
        out.put("onPrimaryFixed", kdeColor(c.onPrimaryFixed(), scheme));
        out.put("onPrimaryFixedVariant", kdeColor(c.onPrimaryFixedVariant(), scheme));
        out.put("secondary", kdeColor(c.secondary(), scheme));
        out.put("onSecondary", kdeColor(c.onSecondary(), scheme));
        out.put("secondaryContainer", kdeColor(c.secondaryContainer(), scheme));
        out.put("onSecondaryContainer", kdeColor(c.onSecondaryContainer(), scheme));
        out.put("secondaryFixed", kdeColor(c.secondaryFixed(), scheme));
        out.put("secondaryFixedDim", kdeColor(c.secondaryFixedDim(), scheme));
        out.put("onSecondaryFixed", kdeColor(c.onSecondaryFixed(), scheme));
        out.put("onSecondaryFixedVariant", kdeColor(c.onSecondaryFixedVariant(), scheme));
        out.put("tertiary", kdeColor(c.tertiary(), scheme));
        out.put("onTertiary", kdeColor(c.onTertiary(), scheme));
        out.put("tertiaryContainer", kdeColor(c.tertiaryContainer(), scheme));
        out.put("onTertiaryContainer", kdeColor(c.onTertiaryContainer(), scheme));
        out.put("tertiaryFixed", kdeColor(c.tertiaryFixed(), scheme));
        out.put("tertiaryFixedDim", kdeColor(c.tertiaryFixedDim(), scheme));
        out.put("onTertiaryFixed", kdeColor(c.onTertiaryFixed(), scheme));
        out.put("onTertiaryFixedVariant", kdeColor(c.onTertiaryFixedVariant(), scheme));
        out.put("error", kdeColor(c.error(), scheme));
        out.put("onError", kdeColor(c.onError(), scheme));
        out.put("errorContainer", kdeColor(c.errorContainer(), scheme));
        out.put("onErrorContainer", kdeColor(c.onErrorContainer(), scheme));
        out.put("background", kdeColor(c.background(), scheme));
        out.put("onBackground", kdeColor(c.onBackground(), scheme));
        out.put("surface", kdeColor(c.surface(), scheme));
        out.put("onSurface", kdeColor(c.onSurface(), scheme));
        out.put("surfaceVariant", kdeColor(c.surfaceVariant(), scheme));
        out.put("onSurfaceVariant", kdeColor(c.onSurfaceVariant(), scheme));
        out.put("surfaceDim", kdeColor(c.surfaceDim(), scheme));
        out.put("surfaceBright", kdeColor(c.surfaceBright(), scheme));
        out.put("surfaceTint", kdeColor(c.surfaceTint(), scheme));
        out.put("surfaceContainerLowest", kdeColor(c.surfaceContainerLowest(), scheme));
        out.put("surfaceContainerLow", kdeColor(c.surfaceContainerLow(), scheme));
        out.put("surfaceContainer", kdeColor(c.surfaceContainer(), scheme));
        out.put("surfaceContainerHigh", kdeColor(c.surfaceContainerHigh(), scheme));
        out.put("surfaceContainerHighest", kdeColor(c.surfaceContainerHighest(), scheme));
        out.put("inverseSurface", kdeColor(c.inverseSurface(), scheme));
        out.put("inverseOnSurface", kdeColor(c.inverseOnSurface(), scheme));
        out.put("inversePrimary", kdeColor(c.inversePrimary(), scheme));
        out.put("outline", kdeColor(c.outline(), scheme));
        out.put("outlineVariant", kdeColor(c.outlineVariant(), scheme));
        out.put("shadow", kdeColor(c.shadow(), scheme));
        out.put("scrim", kdeColor(c.scrim(), scheme));
        return out;
    }

    /**
     * One role as the KDE tool's getColors leaves it: background tones rounded to a whole
     * number, and every colour solved again from its hue, chroma and tone. The solve is not
     * the identity at low tones; this is what the generated schemes look like.
     */
    private static int kdeColor(dynamiccolor.DynamicColor color, DynamicScheme scheme) {
        Hct hct = color.getHct(scheme);
        if (color.isBackground) hct.setTone((int) hct.getTone());
        hct.setChroma(hct.getChroma());
        return hct.toInt();
    }

    /** The link, visited, negative, neutral and positive text colours for a scheme. */
    private static Map<String, CustomColor> extras(DynamicScheme scheme) {
        MaterialDynamicColors c = new MaterialDynamicColors();
        Map<String, CustomColor> out = new LinkedHashMap<>();
        for (int i = 0; i < BASE_EXTRAS.length; i++) {
            TonalPalette palette = TonalPalette.fromInt(Blend.harmonize(BASE_EXTRAS[i], scheme.sourceColorArgb));
            DynamicScheme copy = new DynamicScheme(
                    scheme.sourceColorHct,
                    Variant.TONAL_SPOT,
                    scheme.isDark,
                    scheme.contrastLevel,
                    scheme.platform,
                    scheme.specVersion,
                    scheme.primaryPalette,
                    scheme.secondaryPalette,
                    scheme.tertiaryPalette,
                    scheme.neutralPalette,
                    scheme.neutralVariantPalette,
                    Optional.of(palette));
            out.put(
                    EXTRA_NAMES[i],
                    new CustomColor(
                            c.error().getArgb(copy),
                            c.onError().getArgb(copy),
                            c.errorContainer().getArgb(copy),
                            c.onErrorContainer().getArgb(copy)));
        }
        return out;
    }

    /** The six tonal palettes of the scheme, 100 tones each. */
    private static Map<String, int[]> tones(DynamicScheme scheme) {
        Map<String, int[]> out = new LinkedHashMap<>();
        out.put("primary", tones(scheme.primaryPalette));
        out.put("secondary", tones(scheme.secondaryPalette));
        out.put("tertiary", tones(scheme.tertiaryPalette));
        out.put("neutral", tones(scheme.neutralPalette));
        out.put("neutralVariant", tones(scheme.neutralVariantPalette));
        out.put("error", tones(scheme.errorPalette));
        return out;
    }

    private static int[] tones(TonalPalette palette) {
        int[] out = new int[100];
        for (int i = 0; i < out.length; i++) out[i] = palette.tone(i);
        return out;
    }

    /** A Lanczos resize to [targetWidth], like the 128px resize the KDE tool uses. */
    static int[] resize(int[] pixels, int width, int height, int targetWidth) {
        if (width <= 0 || height <= 0) return new int[0];
        if (width == targetWidth) return pixels;
        int targetHeight = Math.max(1, (int) ((double) height * targetWidth / width));
        int[] horizontal = new int[targetWidth * height];
        double xScale = Math.max(1.0, (double) width / targetWidth);
        for (int y = 0; y < height; y++) {
            int row = y * width;
            for (int x = 0; x < targetWidth; x++) {
                double center = (x + 0.5) * width / targetWidth - 0.5;
                int lo = (int) Math.ceil(center - 3.0 * xScale);
                int hi = (int) Math.floor(center + 3.0 * xScale);
                double r = 0, g = 0, b = 0, a = 0, sum = 0;
                for (int i = lo; i <= hi; i++) {
                    double weight = lanczos((center - i) / xScale);
                    if (weight == 0) continue;
                    int sx = Math.max(0, Math.min(width - 1, i));
                    int p = pixels[row + sx];
                    r += weight * ((p >> 16) & 0xff);
                    g += weight * ((p >> 8) & 0xff);
                    b += weight * (p & 0xff);
                    a += weight * ((p >>> 24) & 0xff);
                    sum += weight;
                }
                horizontal[y * targetWidth + x] = argb(a / sum, r / sum, g / sum, b / sum);
            }
        }
        int[] out = new int[targetWidth * targetHeight];
        double yScale = Math.max(1.0, (double) height / targetHeight);
        for (int y = 0; y < targetHeight; y++) {
            double center = (y + 0.5) * height / targetHeight - 0.5;
            int lo = (int) Math.ceil(center - 3.0 * yScale);
            int hi = (int) Math.floor(center + 3.0 * yScale);
            for (int x = 0; x < targetWidth; x++) {
                double r = 0, g = 0, b = 0, a = 0, sum = 0;
                for (int i = lo; i <= hi; i++) {
                    double weight = lanczos((center - i) / yScale);
                    if (weight == 0) continue;
                    int sy = Math.max(0, Math.min(height - 1, i));
                    int p = horizontal[sy * targetWidth + x];
                    r += weight * ((p >> 16) & 0xff);
                    g += weight * ((p >> 8) & 0xff);
                    b += weight * (p & 0xff);
                    a += weight * ((p >>> 24) & 0xff);
                    sum += weight;
                }
                out[y * targetWidth + x] = argb(a / sum, r / sum, g / sum, b / sum);
            }
        }
        return out;
    }

    private static int argb(double a, double r, double g, double b) {
        return (clamp(a) << 24) | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int clamp(double value) {
        return (int) Math.max(0, Math.min(255, Math.round(value)));
    }

    private static double lanczos(double x) {
        if (x == 0) return 1.0;
        if (x <= -3.0 || x >= 3.0) return 0.0;
        double pix = Math.PI * x;
        return 3.0 * Math.sin(pix) * Math.sin(pix / 3.0) / (pix * pix);
    }
}
