package xyz.nexoria.cheatsmp.module;

import java.util.regex.Pattern;

public final class Durations {
    private Durations() {}

    private static final Pattern FORMAT = Pattern.compile("(\\d{1,6})([smhdw])");

    /** Milliseconds for "30m", "7d" and so on; 0 for "perm"; -1 if it is not a duration. */
    public static long parse(String text) {
        if (text.equalsIgnoreCase("perm")) return 0;
        var m = FORMAT.matcher(text.toLowerCase(java.util.Locale.ROOT));
        if (!m.matches()) return -1;
        long unit = switch (m.group(2)) {
            case "s" -> 1000L;
            case "m" -> 60_000L;
            case "h" -> 3_600_000L;
            case "d" -> 86_400_000L;
            default -> 604_800_000L;
        };
        long millis = Long.parseLong(m.group(1)) * unit;
        return millis > 0 ? millis : -1;
    }
}
