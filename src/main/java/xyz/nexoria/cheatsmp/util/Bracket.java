package xyz.nexoria.cheatsmp.util;

/** Single-elimination bracket layout: seeds are placed so the best players meet as late as possible. */
public final class Bracket {
    private Bracket() {}

    /** Smallest power of two that holds this many players (at least 2). */
    public static int size(int players) {
        int size = 2;
        while (size < players) size *= 2;
        return size;
    }

    /**
     * Seed numbers (1 is the best) in bracket order for a bracket of this size. Neighbours play each
     * other in round one: 1 meets the lowest seed, and 1 and 2 can only meet in the final.
     */
    public static int[] order(int size) {
        int[] order = {1};
        while (order.length < size) {
            int[] next = new int[order.length * 2];
            int total = next.length + 1;
            for (int i = 0; i < order.length; i++) {
                next[i * 2] = order[i];
                next[i * 2 + 1] = total - order[i];
            }
            order = next;
        }
        return order;
    }

    /** How many rounds a bracket of this size has. */
    public static int rounds(int size) {
        return Integer.numberOfTrailingZeros(size);
    }
}
