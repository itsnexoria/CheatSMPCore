package xyz.nexoria.cheatsmp.module;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Pure logic: a killer/victim pair only counts once per window. */
public final class AntiFarm {
    private record Pair(UUID killer, UUID victim) {}
    private final Map<Pair, Long> last = new HashMap<>();

    public boolean tryCount(UUID killer, UUID victim, long now, long windowMillis) {
        Pair pair = new Pair(killer, victim);
        Long previous = last.get(pair);
        if (killer.equals(victim) || (previous != null && now - previous < windowMillis)) return false;
        last.put(pair, now);
        return true;
    }

    public void restore(UUID killer, UUID victim, long at) {
        last.put(new Pair(killer, victim), at);
    }
}
