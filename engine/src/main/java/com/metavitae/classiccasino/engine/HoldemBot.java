package com.metavitae.classiccasino.engine;

import java.util.List;
import java.util.Random;

/**
 * Phone players for Hold'em: each guesses how often its cards win (a few hundred dealt-out tries against random
 * cards), compares that to the price of calling, and plays to its style. They only see their own cards.
 */
public final class HoldemBot {
    private HoldemBot() {}

    public static final int CAREFUL = 0, BOLD = 1, BLUFFER = 2;

    public static class Choice { public final Holdem.Move move; public final int raiseTo; Choice(Holdem.Move m, int r) { move = m; raiseTo = r; } }

    /** How often these two cards win against `opponents` random hands, with this board (0..1, ties count half). */
    public static double equity(int[] hole, List<Integer> board, int opponents, int tries, Random rng) {
        boolean[] used = new boolean[52];
        used[hole[0]] = used[hole[1]] = true;
        for (int c : board) used[c] = true;
        int[] rest = new int[52]; int n = 0;
        for (int c = 0; c < 52; c++) if (!used[c]) rest[n++] = c;
        int[] mine = new int[7], theirs = new int[7], fullBoard = new int[5];
        double wins = 0;
        for (int t = 0; t < tries; t++) {
            int m = n;
            int b = 0;
            for (int c : board) fullBoard[b++] = c;
            while (b < 5) fullBoard[b++] = take(rest, m--, rng);
            mine[0] = hole[0]; mine[1] = hole[1]; System.arraycopy(fullBoard, 0, mine, 2, 5);
            long me = Poker.best7(mine);
            boolean lost = false; int ties = 0;
            for (int o = 0; o < opponents && !lost; o++) {
                theirs[0] = take(rest, m--, rng); theirs[1] = take(rest, m--, rng); System.arraycopy(fullBoard, 0, theirs, 2, 5);
                long them = Poker.best7(theirs);
                if (them > me) lost = true; else if (them == me) ties++;
            }
            if (!lost) wins += ties == 0 ? 1 : 1.0 / (ties + 1);
        }
        return wins / tries;
    }

    /** Swaps a random one of the first m cards to the end of that range and returns it (no repeats within a try). */
    private static int take(int[] a, int m, Random rng) { int i = rng.nextInt(m); int c = a[i]; a[i] = a[m - 1]; a[m - 1] = c; return c; }

    public static Choice pick(Holdem g) { return pick(g, 220); }

    /** several phones: the house's players think with their own dice, so the table's deck stays the same on every phone */
    public static Choice pick(Holdem g, int tries, Random own) { return pickWith(g, tries, own); }

    public static Choice pick(Holdem g, int tries) { return pickWith(g, tries, g.rng()); }

    private static Choice pickWith(Holdem g, int tries, Random rngIn) {
        int seat = g.toAct();
        Holdem.Player p = g.seats.get(seat);
        List<Holdem.Move> ok = g.allowed();
        Random rng = rngIn;
        int opp = 0; for (Holdem.Player q : g.seats) if (q != p && q.inHand()) opp++;
        double eq = equity(p.hole, g.board, Math.max(1, opp), tries, rng);
        int call = g.toCall(seat);
        int pot = g.pot();
        double price = call <= 0 ? 0 : (double) call / (pot + call);
        // how much better than the price this hand has to be, and how keen it is to raise
        double need, raiseAt, bluff;
        switch (p.style) {
            case CAREFUL: need = 0.08; raiseAt = 1.05; bluff = 0.02; break;
            case BOLD: need = 0.0; raiseAt = 0.85; bluff = 0.07; break;
            default: need = 0.03; raiseAt = 0.95; bluff = 0.16; break;
        }
        // more opponents = every hand wins less often; compare to a fair share, not to 50%
        double fair = 1.0 / (opp + 1);
        double strength = eq / Math.max(0.0001, fair) * 0.5;   // 0.5 = an average hand at this table
        // facing a raise already, it takes a stronger hand to raise again (stops endless re-raising)
        double facing = pot > 0 ? (double) call / pot : 0;
        raiseAt += facing * 0.9;
        boolean wantRaise = strength >= raiseAt || (call == 0 && rng.nextDouble() < bluff);
        if (wantRaise && ok.contains(Holdem.Move.RAISE)) {
            double size = strength > 0.85 ? 1.0 : 0.66;   // pot-sized with a big hand, two thirds otherwise
            int to = g.currentBet() + (int) Math.round(Math.max(Holdem.BIG, (pot + call) * size) / Holdem.STEP) * Holdem.STEP;
            to = Math.max(to, g.minRaiseTo());
            if (to >= g.maxRaiseTo(seat)) return new Choice(Holdem.Move.ALLIN, 0);
            return new Choice(Holdem.Move.RAISE, to);
        }
        if (call <= 0) return new Choice(Holdem.Move.CHECK, 0);
        if (eq >= price + need) {
            if (ok.contains(Holdem.Move.CALL)) return new Choice(Holdem.Move.CALL, 0);
            // calling would put it all in: only with a hand that is clearly good enough
            if (eq >= price + need + 0.08 && ok.contains(Holdem.Move.ALLIN)) return new Choice(Holdem.Move.ALLIN, 0);
        }
        return new Choice(Holdem.Move.FOLD, 0);
    }
}
