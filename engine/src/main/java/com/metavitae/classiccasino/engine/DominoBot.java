package com.metavitae.classiccasino.engine;

import java.util.List;
import java.util.Random;

/**
 * The house's domino players. They get rid of heavy tiles and doubles first (fewer pips left if the hand blocks),
 * keep numbers they still hold in their hand open at the ends, and close the numbers the next player seems to lack
 * (seen from who drew or passed). RELAXED sometimes picks the second-best, like a friendly table.
 */
public final class DominoBot {
    public enum Level { RELAXED, SHARP }
    private DominoBot() {}
    /** {tile, 1 = on the left / 0 = on the right}, or null when it must draw or pass */
    public static int[] pick(Domino g, Level level, Random rnd) {
        List<Integer> ps = g.playable();
        if (ps.isEmpty()) return null;
        List<Integer> hand = g.hands.get(g.turn());
        double best = -1e9, second = -1e9; int[] bestM = null, secondM = null;
        for (int t : ps) for (int side = 0; side <= 1; side++) {
            boolean left = side == 1;
            if (!g.fits(t, left)) continue;
            if (g.line.isEmpty() && left) continue;
            int newEnd; int other;
            if (g.line.isEmpty()) { newEnd = Domino.hi(t); other = Domino.lo(t); }
            else { int e = left ? g.leftEnd() : g.rightEnd(); newEnd = Domino.lo(t) == e ? Domino.hi(t) : Domino.lo(t); other = left ? g.rightEnd() : g.leftEnd(); }
            double v = Domino.pips(t) * 2 + (Domino.dbl(t) ? 7 : 0);
            // can I follow on the ends this leaves?
            int follow = 0; for (int h : hand) if (h != t && (Domino.lo(h) == newEnd || Domino.hi(h) == newEnd || Domino.lo(h) == other || Domino.hi(h) == other)) follow++;
            v += follow * 3;
            if (level == Level.RELAXED && rnd != null) v += rnd.nextGaussian() * 3;
            int[] m = {t, left ? 1 : 0};
            if (v > best) { second = best; secondM = bestM; best = v; bestM = m; } else if (v > second) { second = v; secondM = m; }
        }
        if (level == Level.RELAXED && rnd != null && secondM != null && rnd.nextInt(5) == 0) return secondM;
        return bestM;
    }

    /** one whole turn for the house: play, or draw until it can, or pass. Returns what it did, for the screen. */
    public static String act(Domino g, Level level, Random rnd) {
        int[] m = pick(g, level, rnd);
        if (m != null) { g.play(m[0], m[1] == 1); return "play"; }
        if (g.mustDraw()) { g.draw(); return "draw"; }
        if (g.mustPass()) { g.pass(); return "pass"; }
        return "none";
    }
}
