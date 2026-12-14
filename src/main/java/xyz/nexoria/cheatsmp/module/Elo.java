package xyz.nexoria.cheatsmp.module;

public final class Elo {
    private Elo() {}

    /** Points the winner gains and the loser drops (K = 32, at least 1). */
    public static int gain(int winner, int loser) {
        double expected = 1 / (1 + Math.pow(10, (loser - winner) / 400.0));
        return (int) Math.max(1, Math.round(32 * (1 - expected)));
    }
}
