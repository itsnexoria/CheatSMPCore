package xyz.nexoria.cheatsmp.util;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Reads the newest lines of the audit log, optionally keeping only lines that contain some text. */
public final class AuditTail {
    private static final int WINDOW = 512 * 1024;

    private AuditTail() {}

    /** Newest first. */
    public static List<String> read(Path file, int maxLines, String filter) throws IOException {
        if (!Files.exists(file)) return List.of();
        long size = Files.size(file), start = Math.max(0, size - WINDOW);
        byte[] bytes = new byte[(int) (size - start)];
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            f.seek(start);
            f.readFully(bytes);
        }
        String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\\R");
        String needle = filter == null ? "" : filter.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (int i = lines.length - 1; i >= 0 && out.size() < maxLines; i--) {
            if (start > 0 && i == 0) break; // the first line may be cut in half
            String line = lines[i];
            if (line.isBlank()) continue;
            if (needle.isEmpty() || line.toLowerCase(Locale.ROOT).contains(needle)) out.add(line);
        }
        return out;
    }
}
