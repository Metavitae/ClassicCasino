package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Hold'em rules, checked on the computer (CI) and in the app's Lab with the real engine code.
 * Run: java ...engine.HoldemTests
 */
public class HoldemTests {
    private final List<Tests.Result> results = new ArrayList<>();
    private void check(String name, boolean ok, String detail) { results.add(new Tests.Result(name, ok, detail)); }

    private static int c(String r, int s) { return Cards.of(r, s); }
    private static long five(int... cs) { return Poker.score5(cs[0], cs[1], cs[2], cs[3], cs[4]); }
    private static final int S = 0, H = 1, D = 2, C = 3;

    /** A fixed-deck table: first hand's button is seat 0, cards go round from seat 1. */
    private static Holdem table(int[] stacks, int... order) {
        Holdem g = new Holdem(order);
        for (int i = 0; i < stacks.length; i++) g.sit("P" + i, i == 0, HoldemBot.CAREFUL, stacks[i]);
        g.startHand();
        return g;
    }
    private static int total(Holdem g) { int s = 0; for (Holdem.Player p : g.seats) s += p.stack; return s; }

    public List<Tests.Result> run() {
        // ---- hand strength ----
        long royal = five(c("A", S), c("K", S), c("Q", S), c("J", S), c("10", S));
        long sf = five(c("9", H), c("8", H), c("7", H), c("6", H), c("5", H));
        long quads = five(c("7", S), c("7", H), c("7", D), c("7", C), c("2", S));
        long full = five(c("K", S), c("K", H), c("K", D), c("3", C), c("3", S));
        long flush = five(c("A", D), c("J", D), c("8", D), c("4", D), c("2", D));
        long straight = five(c("10", S), c("9", H), c("8", D), c("7", C), c("6", S));
        long trips = five(c("Q", S), c("Q", H), c("Q", D), c("9", C), c("2", S));
        long twoPair = five(c("J", S), c("J", H), c("4", D), c("4", C), c("A", S));
        long pair = five(c("A", S), c("A", H), c("K", D), c("7", C), c("2", S));
        long high = five(c("A", S), c("J", H), c("9", D), c("6", C), c("3", S));
        long[] order = {royal, sf, quads, full, flush, straight, trips, twoPair, pair, high};
        boolean down = true; for (int i = 1; i < order.length; i++) if (order[i] >= order[i - 1]) down = false;
        check("Hand order: royal > straight flush > four > full > flush > straight > three > two pair > pair > high", down, "");
        long wheel = five(c("A", S), c("2", H), c("3", D), c("4", C), c("5", S));
        long six = five(c("6", S), c("2", H), c("3", D), c("4", C), c("5", S));
        check("A-2-3-4-5 is a straight, the lowest one", Poker.category(wheel) == Poker.STRAIGHT && six > wheel, Poker.name(wheel, false));
        long akq = five(c("A", S), c("A", H), c("K", D), c("7", C), c("2", S)), aqj = five(c("A", D), c("A", C), c("Q", D), c("J", C), c("9", S));
        check("Kicker decides: aces with a king beat aces with a queen", akq > aqj, "");
        check("Same hand in other suits ties", five(c("K", S), c("Q", H), c("9", D), c("5", C), c("3", S)) == five(c("K", H), c("Q", D), c("9", C), c("5", S), c("3", H)), "");
        check("Hand names read right", Poker.name(twoPair, false).equals("Two pair, jacks and fours") && Poker.name(royal, true).equals("Escalera real") && Poker.name(full, false).equals("Full house, kings over threes"), Poker.name(twoPair, false) + " / " + Poker.name(royal, true));
        int[] seven = {c("2", S), c("7", H), c("A", D), c("K", D), c("Q", D), c("J", D), c("10", D)};
        check("Best five of seven can be the board alone", Poker.best7(seven) == five(c("A", D), c("K", D), c("Q", D), c("J", D), c("10", D)), "");

        // ---- blinds and turns ----
        // heads-up: seat 0 = button = small blind, acts first before the flop
        Holdem hu = table(new int[]{1000, 1000}, c("2", S), c("3", S), c("4", S), c("5", S), c("K", S), c("K", H), c("K", D), c("Q", C), c("J", C));
        check("Two players: the button posts the small blind and acts first", hu.toAct() == 0 && hu.seats.get(0).total == 10 && hu.seats.get(1).total == 20, "to act " + hu.toAct());
        hu.act(Holdem.Move.CALL, 0);
        check("Big blind gets its option after a call", hu.toAct() == 1 && hu.allowed().contains(Holdem.Move.CHECK) && hu.street() == Holdem.Street.PREFLOP, hu.allowed().toString());
        hu.act(Holdem.Move.CHECK, 0);
        check("Then the flop comes, three cards, big blind first", hu.street() == Holdem.Street.FLOP && hu.board.size() == 3 && hu.toAct() == 1, hu.board.size() + " cards");

        // three players, everyone folds to the big blind
        Holdem f = table(new int[]{1000, 1000, 1000}, c("2", S), c("3", S), c("4", S), c("5", S), c("6", S), c("7", H), c("8", S), c("9", S), c("10", S), c("J", S), c("Q", S));
        // button seat 0, SB seat 1, BB seat 2: seat 0 acts first
        boolean first = f.toAct() == 0;
        f.act(Holdem.Move.FOLD, 0); f.act(Holdem.Move.FOLD, 0);
        check("Everyone folds: the big blind takes the blinds", first && f.street() == Holdem.Street.DONE && f.seats.get(2).stack == 1010 && total(f) == 3000, "BB has " + f.seats.get(2).stack);
        check("Nothing can be done after the hand is over", !f.act(Holdem.Move.CHECK, 0), "");

        // raise rules
        Holdem r = table(new int[]{1000, 1000, 1000}, c("2", S), c("3", S), c("4", S), c("5", S), c("6", S), c("7", H), c("8", S), c("9", S), c("10", S), c("J", S), c("Q", S));
        boolean small = !r.act(Holdem.Move.RAISE, 30);
        boolean okRaise = r.act(Holdem.Move.RAISE, 60);   // raise of 40
        boolean small2 = !r.act(Holdem.Move.RAISE, 80);   // must be at least +40 = 100
        check("A raise must be at least the last raise", small && okRaise && small2 && r.act(Holdem.Move.RAISE, 100), "min to " + r.minRaiseTo());
        check("No folding when checking is free", !hu.allowed().contains(Holdem.Move.FOLD), hu.allowed().toString());

        // ---- side pot: seat 1 all in for 100 with the best hand, seats 0 and 2 go on ----
        // deal order seats 1,2,0: seat1 A♠A♥, seat2 K♠K♥, seat0 Q♠Q♥; board 2♦ 7♣ 9♦ 4♣ 3♠ (no help)
        Holdem sp = table(new int[]{1000, 100, 1000},
            c("A", S), c("K", S), c("Q", S), c("A", H), c("K", H), c("Q", H), c("2", D), c("7", C), c("9", D), c("4", C), c("3", S));
        sp.act(Holdem.Move.RAISE, 200);      // seat 0 (button)
        sp.act(Holdem.Move.ALLIN, 0);        // seat 1, 100 total
        sp.act(Holdem.Move.CALL, 0);         // seat 2 calls 200
        while (sp.street() != Holdem.Street.DONE) sp.act(sp.allowed().contains(Holdem.Move.CHECK) ? Holdem.Move.CHECK : Holdem.Move.CALL, 0);
        // main pot 300 to aces (seat 1); side pot 200 to kings (seat 2)
        check("Side pot: the short all-in wins only the main pot", sp.seats.get(1).stack == 300 && sp.seats.get(2).stack == 1000 && sp.seats.get(0).stack == 800 && total(sp) == 2100,
            sp.seats.get(0).stack + " / " + sp.seats.get(1).stack + " / " + sp.seats.get(2).stack);

        // ---- split pot: the board plays for both ----
        Holdem split = table(new int[]{1000, 1000}, c("2", S), c("3", H), c("2", H), c("3", S), c("A", D), c("K", D), c("Q", D), c("J", D), c("10", D));
        while (split.street() != Holdem.Street.DONE) split.act(split.allowed().contains(Holdem.Move.CHECK) ? Holdem.Move.CHECK : Holdem.Move.CALL, 0);
        check("Same hand splits the pot", split.seats.get(0).stack == 1000 && split.seats.get(1).stack == 1000 && split.wentToShowdown(), split.seats.get(0).stack + " / " + split.seats.get(1).stack);

        // ---- a short all-in does not reopen the betting ----
        Holdem sh = table(new int[]{1000, 1000, 70}, c("2", S), c("3", S), c("4", S), c("5", S), c("6", S), c("7", H), c("8", S), c("9", S), c("10", S), c("J", S), c("Q", S));
        sh.act(Holdem.Move.RAISE, 60);      // seat 0 raises to 60
        sh.act(Holdem.Move.CALL, 0);        // seat 1 calls
        sh.act(Holdem.Move.ALLIN, 0);       // seat 2 all in for 70 (only +10)
        check("A short all-in does not reopen raising", sh.toAct() == 0 && !sh.allowed().contains(Holdem.Move.RAISE) && sh.allowed().contains(Holdem.Move.CALL), sh.allowed().toString());

        // ---- phone players, a long run ----
        Holdem g = new Holdem(7L);
        g.sit("Guest", true, HoldemBot.BOLD, 1000);
        g.sit("Vera", false, HoldemBot.CAREFUL, 1000);
        g.sit("Rafa", false, HoldemBot.BOLD, 1000);
        g.sit("Nico", false, HoldemBot.BLUFFER, 1000);
        int hands = 0, refills = 0; boolean conserved = true, neverNeg = true, stuck = false;
        int[] folds = new int[3], seen = new int[3];
        long expect = 4000;
        for (int k = 0; k < 1500; k++) {
            for (Holdem.Player p : g.seats) if (p.stack < Holdem.BIG) { expect += 1000 - p.stack; p.stack = 1000; refills++; }
            if (!g.startHand()) { stuck = true; break; }
            int moves = 0;
            while (g.street() != Holdem.Street.DONE && moves < 200) { HoldemBot.Choice ch = HoldemBot.pick(g, 60); if (!g.act(ch.move, ch.raiseTo)) { stuck = true; break; } moves++; }
            if (g.street() != Holdem.Street.DONE) stuck = true;
            if (stuck) break;
            hands++;
            long sum = 0; for (Holdem.Player p : g.seats) { sum += p.stack; if (p.stack < 0) neverNeg = false; }
            if (sum != expect) conserved = false;
            for (int i = 1; i < 4; i++) { Holdem.Player p = g.seats.get(i); seen[p.style]++; if (p.folded) folds[p.style]++; }
        }
        check("1,500 hands of phone players finish cleanly, every point accounted for", !stuck && hands == 1500 && conserved, hands + " hands, " + refills + " refills");
        check("Points never go below zero", neverNeg, "");
        double fc = (double) folds[0] / Math.max(1, seen[0]), fb = (double) folds[1] / Math.max(1, seen[1]);
        check("The careful player folds more often than the bold one", fc > fb, String.format("careful %.0f%%, bold %.0f%%", fc * 100, fb * 100));
        check("Same seed + same moves = the same record", play(5).equals(play(5)) && !play(5).equals(play(6)), play(5).size() + " lines");
        return results;
    }

    public static List<String> play(long seed) {
        Holdem g = new Holdem(seed);
        g.sit("A", false, HoldemBot.CAREFUL, 1000); g.sit("B", false, HoldemBot.BOLD, 1000); g.sit("C", false, HoldemBot.BLUFFER, 1000);
        for (int k = 0; k < 30 && g.startHand(); k++) while (g.street() != Holdem.Street.DONE) { HoldemBot.Choice ch = HoldemBot.pick(g, 40); g.act(ch.move, ch.raiseTo); }
        return g.record();
    }

    public static void main(String[] args) {
        List<Tests.Result> res = new HoldemTests().run();
        int ok = 0;
        for (Tests.Result r : res) { System.out.println((r.ok ? "PASS " : "FAIL ") + r.name + (r.detail.isEmpty() ? "" : "  [" + r.detail + "]")); if (r.ok) ok++; }
        System.out.println(ok + " of " + res.size() + " Hold'em checks pass");
        if (ok != res.size()) System.exit(1);
    }
}
