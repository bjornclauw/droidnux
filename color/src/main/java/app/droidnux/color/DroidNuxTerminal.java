package app.droidnux.color;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The terminal palette the KDE Material You Colors tool derives from a
 * wallpaper, ported from its {@code ThemeConfig} so Konsole and Starship get
 * the same colours as the Plasma scheme.
 */
public final class DroidNuxTerminal {
    /**
     * The reference light algorithm saturates the image colours fully, which
     * makes the prompt pills look unrelated to the wallpaper; keep most of it.
     */
    private static final double LIGHT_SATURATION = 0.65;
    /** Light ANSI colours sit behind the prompt's light text; keep the pills readable. */
    private static final double LIGHT_CONTRAST = 4.5;

    private DroidNuxTerminal() {}

    /** One terminal palette: special colours and the 24 ANSI colours. */
    public static final class Palette {
        public final int background;
        public final int backgroundIntense;
        public final int backgroundFaint;
        public final int foreground;
        public final int foregroundIntense;
        public final int foregroundFaint;
        public final int cursor;
        public final int[] colors;

        Palette(
                int background,
                int backgroundIntense,
                int backgroundFaint,
                int foreground,
                int foregroundIntense,
                int foregroundFaint,
                int cursor,
                int[] colors) {
            this.background = background;
            this.backgroundIntense = backgroundIntense;
            this.backgroundFaint = backgroundFaint;
            this.foreground = foreground;
            this.foregroundIntense = foregroundIntense;
            this.foregroundFaint = foregroundFaint;
            this.cursor = cursor;
            this.colors = colors;
        }
    }

    /**
     * The light terminal palette of [palette], based on the KDE tool's light
     * pywal scheme but keeping the wallpaper's own character like dark mode.
     */
    public static Palette light(DroidNuxPalette.Palette palette) {
        int[] neutral = palette.tones.get("neutral");
        int[] secondary = palette.tones.get("secondary");
        int[] primary = palette.tones.get("primary");
        int[] tertiary = palette.tones.get("tertiary");
        int surface = palette.light.get("surface");
        // Near-black pixels have no reliable hue; dark mode already drops them.
        List<Integer> best = new ArrayList<>();
        for (int color : palette.best) {
            if (luminance(color) >= 0.02) best.add(color);
        }

        int intenseStart = blend(surface, secondary[25], 0.8);
        int faintStart = blend(surface, secondary[25], 0.7);
        List<Integer> all = new ArrayList<>();
        all.add(surface);
        int tone = 50;
        for (int x = 0; x < 7 && all.size() <= 7; x++) {
            if (x < best.size()) {
                int c = lighten(scaleSaturation(best.get(x), LIGHT_SATURATION), 0.2, neutral[99]);
                all.add(blendToContrast(c, surface, neutral[10], LIGHT_CONTRAST, 0.01, false));
            } else {
                if (all.size() <= 7) {
                    all.add(blendToContrast(scaleSaturation(primary[tone], LIGHT_SATURATION), surface, neutral[10], LIGHT_CONTRAST, 0.01, false));
                }
                if (all.size() <= 7) {
                    all.add(blendToContrast(scaleSaturation(tertiary[tone], LIGHT_SATURATION), surface, neutral[10], LIGHT_CONTRAST, 0.01, false));
                }
                if (tone < 91) tone += 8;
            }
        }

        List<Integer> ranked = new ArrayList<>(all.subList(1, all.size()));
        ranked.sort(Comparator.comparingDouble(DroidNuxTerminal::luminance));

        List<Integer> normal = new ArrayList<>();
        normal.add(surface);
        List<Integer> intense = new ArrayList<>();
        intense.add(intenseStart);
        List<Integer> faint = new ArrayList<>();
        faint.add(faintStart);
        for (int color : ranked.subList(Math.max(0, ranked.size() - 7), ranked.size())) {
            normal.add(blend(neutral[1], color, 0.95));
            intense.add(blend(neutral[1], color, 0.82));
            faint.add(blend(surface, color, 0.7));
        }
        while (normal.size() < 8) normal.add(surface);
        while (intense.size() < 8) intense.add(intenseStart);
        while (faint.size() < 8) faint.add(faintStart);

        int[] colors = new int[24];
        for (int i = 0; i < 8; i++) {
            colors[i] = normal.get(i);
            colors[i + 8] = intense.get(i);
            colors[i + 16] = faint.get(i);
        }
        return new Palette(
                surface,
                neutral[8],
                blend(neutral[8], palette.light.get("primary"), 0.35),
                blend(surface, secondary[25], 0.98),
                secondary[25],
                blend(surface, secondary[25], 0.88),
                palette.light.get("onSurface"),
                colors);
    }

    /** The dark terminal palette of [palette]. */
    public static Palette dark(DroidNuxPalette.Palette palette) {
        int[] neutral = palette.tones.get("neutral");
        int[] secondary = palette.tones.get("secondary");
        int[] primary = palette.tones.get("primary");
        int[] tertiary = palette.tones.get("tertiary");
        int surface = palette.dark.get("surface");

        // Near-black pixels have no reliable hue (a 9,1,5 black looks pink when
        // brightened); leave them out and fill from the wallpaper's palette.
        List<Integer> best = new ArrayList<>();
        for (int color : palette.best) {
            if (luminance(color) >= 0.02) best.add(color);
        }

        int intenseStart = blend(surface, secondary[90], 0.8);
        int faintStart = blend(surface, secondary[90], 0.7);
        List<Integer> all = new ArrayList<>();
        all.add(surface);
        int tone = 50;
        for (int x = 0; x < 7 && all.size() <= 7; x++) {
            if (x < best.size()) {
                int c = lighten(best.get(x), 0.2, neutral[99]);
                all.add(blendToContrast(c, surface, neutral[99], 2.5, 0.01, true));
            } else {
                if (all.size() <= 7) {
                    int c = lighten(primary[tone], 0.2, neutral[99]);
                    all.add(blendToContrast(c, surface, neutral[99], 2.5, 0.01, true));
                }
                if (all.size() <= 7) {
                    int c = lighten(tertiary[tone], 0.2, neutral[99]);
                    all.add(blendToContrast(c, surface, neutral[99], 2.5, 0.01, true));
                }
                if (tone < 91) tone += 8;
            }
        }

        List<Integer> ranked = new ArrayList<>(all.subList(1, all.size()));
        ranked.sort(Comparator.comparingDouble(DroidNuxTerminal::luminance));

        List<Integer> normal = new ArrayList<>();
        normal.add(surface);
        List<Integer> intense = new ArrayList<>();
        intense.add(intenseStart);
        List<Integer> faint = new ArrayList<>();
        faint.add(faintStart);
        for (int color : ranked.subList(Math.max(0, ranked.size() - 7), ranked.size())) {
            normal.add(blend(neutral[99], color, 0.95));
            intense.add(blend(neutral[99], color, 0.82));
            faint.add(blend(surface, color, 0.7));
        }
        while (normal.size() < 8) normal.add(surface);
        while (intense.size() < 8) intense.add(intenseStart);
        while (faint.size() < 8) faint.add(faintStart);

        int[] colors = new int[24];
        for (int i = 0; i < 8; i++) {
            colors[i] = normal.get(i);
            colors[i + 8] = intense.get(i);
            colors[i + 16] = faint.get(i);
        }
        return new Palette(
                surface,
                neutral[8],
                blend(neutral[8], palette.dark.get("primary"), 0.35),
                blend(surface, secondary[90], 0.98),
                secondary[90],
                blend(surface, secondary[90], 0.88),
                palette.dark.get("onSurface"),
                colors);
    }

    /** Oklab interpolation of two ARGB colours, as the KDE tool's blendColors. */
    static int blend(int colorA, int colorB, double ratio) {
        double inverse = 1.0 - ratio;
        double[] a = linear(colorA);
        double[] b = linear(colorB);
        double lp1 = cbrt(0.4122214708 * a[0] + 0.5363325363 * a[1] + 0.0514459929 * a[2]);
        double mp1 = cbrt(0.2119034982 * a[0] + 0.6806995451 * a[1] + 0.1073969566 * a[2]);
        double sp1 = cbrt(0.0883024619 * a[0] + 0.2817188376 * a[1] + 0.6299787005 * a[2]);
        double lp2 = cbrt(0.4122214708 * b[0] + 0.5363325363 * b[1] + 0.0514459929 * b[2]);
        double mp2 = cbrt(0.2119034982 * b[0] + 0.6806995451 * b[1] + 0.1073969566 * b[2]);
        double sp2 = cbrt(0.0883024619 * b[0] + 0.2817188376 * b[1] + 0.6299787005 * b[2]);
        double l = cube(lp1 * inverse + lp2 * ratio);
        double m = cube(mp1 * inverse + mp2 * ratio);
        double s = cube(sp1 * inverse + sp2 * ratio);
        int r = transferToInt(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s);
        int g = transferToInt(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s);
        int bl = transferToInt(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s);
        return (0xff << 24) | (r << 16) | (g << 8) | bl;
    }

    /** A colour brought to at least [min] luminance, then blended 20% toward [target]. */
    static int lighten(int color, double min, int target) {
        int lightened = luminance(color) < min ? valueScale(color, 255.0 * (1.0 - luminance(color))) : color;
        return blend(lightened, target, 0.2);
    }

    /** The colour after raising its HSV value to [value] (0 to 255), as the KDE tool's scale_lightness. */
    private static int valueScale(int color, double value) {
        double r = ((color >> 16) & 0xff) / 255.0;
        double g = ((color >> 8) & 0xff) / 255.0;
        double b = (color & 0xff) / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double delta = max - min;
        double h = 0;
        if (delta != 0) {
            if (max == r) h = ((g - b) / delta) % 6;
            else if (max == g) h = (b - r) / delta + 2;
            else h = (r - g) / delta + 4;
            h /= 6.0;
            if (h < 0) h += 1.0;
        }
        double s = max == 0 ? 0 : delta / max;
        double i = Math.floor(h * 6.0);
        double f = h * 6.0 - i;
        double p = value * (1 - s);
        double q = value * (1 - s * f);
        double t = value * (1 - s * (1 - f));
        double outR;
        double outG;
        double outB;
        switch ((int) i % 6) {
            case 0: outR = value; outG = t; outB = p; break;
            case 1: outR = q; outG = value; outB = p; break;
            case 2: outR = p; outG = value; outB = t; break;
            case 3: outR = p; outG = q; outB = value; break;
            case 4: outR = t; outG = p; outB = value; break;
            default: outR = value; outG = p; outB = q; break;
        }
        return (clamp((int) outR) << 16) | (clamp((int) outG) << 8) | clamp((int) outB);
    }

    /** The colour with its HSV saturation set to [saturation] (0 to 1), keeping hue and value. */
    private static int scaleSaturation(int color, double saturation) {
        double r = ((color >> 16) & 0xff) / 255.0;
        double g = ((color >> 8) & 0xff) / 255.0;
        double b = (color & 0xff) / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double min = Math.min(r, Math.min(g, b));
        double delta = max - min;
        double h = 0;
        if (delta != 0) {
            if (max == r) h = ((g - b) / delta) % 6;
            else if (max == g) h = (b - r) / delta + 2;
            else h = (r - g) / delta + 4;
            h /= 6.0;
            if (h < 0) h += 1.0;
        }
        double value = max * 255.0;
        double i = Math.floor(h * 6.0);
        double f = h * 6.0 - i;
        double p = value * (1 - saturation);
        double q = value * (1 - saturation * f);
        double t = value * (1 - saturation * (1 - f));
        double outR;
        double outG;
        double outB;
        switch ((int) i % 6) {
            case 0: outR = value; outG = t; outB = p; break;
            case 1: outR = q; outG = value; outB = p; break;
            case 2: outR = p; outG = value; outB = t; break;
            case 3: outR = p; outG = q; outB = value; break;
            case 4: outR = t; outG = p; outB = value; break;
            default: outR = value; outG = p; outB = q; break;
        }
        return (clamp((int) outR) << 16) | (clamp((int) outG) << 8) | clamp((int) outB);
    }

    /** Blend [color] toward [target] until its contrast with [background] reaches [min]. */
    private static int blendToContrast(int color, int background, int target, double min, double step, boolean dark) {
        double contrast = dark ? contrast(color, background) : contrast(background, color);
        if (contrast < min) {
            double ratio = 0.0;
            int result = color;
            while (contrast < min) {
                ratio += step;
                result = blend(color, target, ratio);
                contrast = dark ? contrast(result, background) : contrast(background, result);
            }
            return result;
        }
        return blend(color, target, 0.12);
    }

    private static double contrast(int lighter, int darker) {
        return (luminance(lighter) + 0.05) / (luminance(darker) + 0.05);
    }

    private static double luminance(int color) {
        double[] linear = linear(color);
        return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
    }

    private static double[] linear(int color) {
        return new double[] {
            transferInv(((color >> 16) & 0xff) / 255.0),
            transferInv(((color >> 8) & 0xff) / 255.0),
            transferInv((color & 0xff) / 255.0),
        };
    }

    private static double transferInv(double x) {
        return x >= 0.04045 ? Math.pow((x + 0.055) / 1.055, 2.4) : x / 12.92;
    }

    private static double transfer(double x) {
        return x >= 0.0031308 ? 1.055 * Math.pow(x, 1.0 / 2.4) - 0.055 : 12.92 * x;
    }

    private static int transferToInt(double value) {
        return clamp((int) Math.rint(transfer(value) * 255.0));
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static double cbrt(double value) {
        return Math.cbrt(value);
    }

    private static double cube(double value) {
        return value * value * value;
    }
}
