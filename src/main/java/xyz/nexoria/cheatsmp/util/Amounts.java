package xyz.nexoria.cheatsmp.util;

import java.util.Locale;

/** Reads money amounts typed by players: 1500, 1.5k, 2m, 1b. */
public final class Amounts {
    private Amounts() {}

    /** The amount rounded to cents, or NaN if the text is not a usable positive number. */
    public static double parse(String text) {
        if (text == null) return Double.NaN;
        String t = text.trim().toLowerCase(Locale.ROOT).replace(",", "");
        if (t.isEmpty()) return Double.NaN;
        double scale = 1;
        char last = t.charAt(t.length() - 1);
        if (last == 'k' || last == 'm' || last == 'b') {
            scale = last == 'k' ? 1_000d : last == 'm' ? 1_000_000d : 1_000_000_000d;
            t = t.substring(0, t.length() - 1);
        }
        if (!t.matches("\\d+(\\.\\d+)?")) return Double.NaN;
        double value = Double.parseDouble(t) * scale;
        if (!(value > 0) || Double.isInfinite(value)) return Double.NaN;
        return Math.round(value * 100) / 100.0;
    }
}
