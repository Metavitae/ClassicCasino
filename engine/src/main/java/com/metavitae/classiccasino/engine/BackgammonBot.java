package com.metavitae.classiccasino.engine;

import java.util.List;
import java.util.Random;

/**
 * The house's backgammon player: tries every legal way to play the roll and keeps the one that leaves the best board
 * (a pip lead, points made, a wall in front of the other side, few lone checkers in reach, the other side on the bar).
 * RELAXED adds a little doubt, like a friendly player; SHARP always plays its best board.
 */
public final class BackgammonBot {
    public enum Level { RELAXED, SHARP }
    private BackgammonBot() {}

    public static List<Integer> pick(Backgammon g, Level level, Random rnd) {
        List<List<Integer>> plays = g.playsNow();
        if (plays.isEmpty()) return null;
        int s = g.turn();
        List<Integer> best = plays.get(0); double bestScore = -1e9;
        for (List<Integer> p : plays) {
            double sc = score(g.after(p), s) + (level == Level.RELAXED && rnd != null ? rnd.nextGaussian() * 6 : 0);
            if (sc > bestScore) { bestScore = sc; best = p; }
        }
        return best;
    }

    /** how good a board is for side s */
    static double score(int[][] c, int s) {
        int[] me = c[s], op = c[1 - s];
        double v = 0;
        int myPips = 0, opPips = 0; for (int p = 1; p <= 25; p++) { myPips += me[p] * p; opPips += op[p] * p; }
        v += (opPips - myPips) * 1.0;
        v += me[0] * 6 - me[25] * 14 + op[25] * 14;
        boolean contact = false; // are the two sides still able to meet?
        int myBack = 0; for (int p = 25; p >= 1; p--) if (me[p] > 0) { myBack = p; break; }
        int opBack = 0; for (int p = 25; p >= 1; p--) if (op[p] > 0) { opBack = p; break; }
        if (myBack + opBack > 25) contact = true;
        int run = 0, bestRun = 0;
        for (int p = 1; p <= 24; p++) {
            if (me[p] >= 2) { v += p <= 6 ? 9 : p <= 11 ? 6 : 3; run++; bestRun = Math.max(bestRun, run); } else run = 0;
            if (me[p] == 1 && contact) {
                // how many of their checkers could hit it, and how close (a direct shot is far worse)
                double danger = 0;
                for (int m = 0; m < p; m++) {
                    int theirs = m == 0 ? op[25] : op[25 - m];
                    if (theirs == 0) continue;
                    int dist = p - m;
                    danger += dist <= 6 ? 11.0 : dist <= 12 ? 4.0 : 0.5;
                }
                v -= Math.min(danger, 22) * (p <= 6 ? 1.3 : 1.0);
            }
        }
        if (contact) v += bestRun * bestRun * 2.5;
        if (!contact) v += me[0] * 4; // a race: bear off fast
        return v;
    }
}
