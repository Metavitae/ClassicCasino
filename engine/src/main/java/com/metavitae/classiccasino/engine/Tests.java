package com.metavitae.classiccasino.engine;

import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The Blackjack rules, checked on the computer (CI) with the real engine code. Each check is one of the rules
 * in Rules.java or something a guest at the bar would notice. Run: java ...engine.Tests [record-file]
 */
public class Tests {
    public static class Result { public final String name, detail; public final boolean ok; Result(String n, boolean ok, String d) { name = n; this.ok = ok; detail = d; } }
    private final List<Result> results = new ArrayList<>();
    private void check(String name, boolean ok, String detail) { results.add(new Result(name, ok, detail)); }

    private static int c(String rank) { return Cards.of(rank, 0); }
    private static int c(String rank, int suit) { return Cards.of(rank, suit); }
    /** A one-seat table whose cards come in this order: player, house, player, house, then draws. */
    private static Table rigged(int... order) { return new Table(new Rules(), Cards.Shoe.stacked(order), 0, "Guest"); }
    private static Table dealt(int bet, int... order) { Table t = rigged(order); t.bet(0, bet); t.deal(); return t; }
    private static Hand hand(String... ranks) { Hand h = new Hand(); int s = 0; for (String r : ranks) h.add(c(r, (s++) % 4)); return h; }

    public List<Result> run() {
        Rules R = new Rules();

        // ---- the shoe ----
        Cards.Shoe shoe = new Cards.Shoe(6, 0.75, 42);
        Map<Integer, Integer> count = new HashMap<>();
        for (int x : shoe.all()) count.merge(x, 1, Integer::sum);
        boolean six = count.size() == 52; for (int n : count.values()) if (n != 6) six = false;
        check("Shoe has 6 full decks", shoe.size == 312 && six, shoe.size + " cards, " + count.size() + " different");
        check("Same seed, same shoe (replayable)", new Cards.Shoe(6, 0.75, 42).all().equals(shoe.all()), "seed 42 twice");
        check("Different seed, different shoe", !new Cards.Shoe(6, 0.75, 43).all().equals(shoe.all()), "seed 42 vs 43");

        // ---- totals ----
        check("A + K = 21, blackjack", hand("A", "K").total() == 21 && hand("A", "K").blackjack(), hand("A", "K").show());
        check("A + 6 = soft 17", hand("A", "6").total() == 17 && hand("A", "6").soft(), hand("A", "6").show());
        check("A + 6 + 10 = hard 17", hand("A", "6", "10").total() == 17 && !hand("A", "6", "10").soft(), hand("A", "6", "10").show());
        check("A + A + 9 = 21", hand("A", "A", "9").total() == 21, hand("A", "A", "9").show());
        check("K + Q + 2 = 22, bust", hand("K", "Q", "2").bust(), hand("K", "Q", "2").show());
        check("Three cards making 21 is not blackjack", !hand("7", "7", "7").blackjack(), hand("7", "7", "7").show());

        // ---- payouts ----
        Table t = dealt(100, c("A"), c("9"), c("K"), c("7"));   // guest A K, house 9 7
        check("Blackjack pays 3:2 (bet 100 gets 250 back)", t.phase() == Table.Phase.DONE && t.seats.get(0).points == 1150, "points " + t.seats.get(0).points);
        t = dealt(100, c("K"), c("9"), c("Q"), c("8"), c("5"));  // 20 vs 17
        t.act(Table.Action.STAND);
        check("A win pays 1:1", t.seats.get(0).points == 1100, "20 vs 17, points " + t.seats.get(0).points);
        t = dealt(100, c("K"), c("9"), c("8"), c("9"));          // 18 vs 18
        t.act(Table.Action.STAND);
        check("A tie is a push (bet back)", t.seats.get(0).points == 1000, "18 vs 18, points " + t.seats.get(0).points);
        t = dealt(100, c("K"), c("9"), c("6"), c("8"), c("Q"));  // 16, hits Q = bust
        t.act(Table.Action.HIT);
        check("A bust loses at once, house does not draw", t.seats.get(0).points == 900 && t.house.cards.size() == 2, "points " + t.seats.get(0).points + ", house cards " + t.house.cards.size());

        // ---- the house ----
        t = dealt(100, c("K"), c("A"), c("8"), c("6"));          // house A 6 = soft 17
        t.act(Table.Action.STAND);
        check("House stands on soft 17", t.house.cards.size() == 2 && t.seats.get(0).points == 1100, "house " + t.house.show());
        t = dealt(100, c("K"), c("10"), c("9"), c("6"), c("5")); // house 16, draws 5 = 21
        t.act(Table.Action.STAND);
        check("House draws on 16", t.house.cards.size() == 3 && t.house.total() == 21 && t.seats.get(0).points == 900, "house " + t.house.show());
        t = dealt(100, c("K"), c("A"), c("Q"), c("K"));          // house blackjack under an ace
        check("House peeks: its blackjack ends the round before anyone plays", t.phase() == Table.Phase.DONE && t.seats.get(0).points == 900, "points " + t.seats.get(0).points);
        t = dealt(100, c("A"), c("A", 1), c("K"), c("Q"));       // both blackjack
        check("Blackjack against the house's blackjack is a push", t.seats.get(0).points == 1000, "points " + t.seats.get(0).points);

        // ---- double ----
        t = dealt(100, c("6"), c("6"), c("5"), c("10"), c("K"), c("10"));  // 11 vs 6, doubles, gets K = 21; house 16 draws 10 bust
        boolean canD = t.allowed().contains(Table.Action.DOUBLE);
        t.act(Table.Action.DOUBLE);
        Hand dh = t.seats.get(0).hands.get(0);
        check("Double: bet doubles, exactly one card, round goes on", canD && dh.bet == 200 && dh.cards.size() == 3 && t.phase() == Table.Phase.DONE && t.seats.get(0).points == 1200, "hand " + dh.show() + ", points " + t.seats.get(0).points);
        t = dealt(600, c("6"), c("6"), c("5"), c("10"));
        check("Bet over the 500 maximum is refused", t.phase() == Table.Phase.BETTING, "bet 600 not taken");
        Table poor = rigged(c("6"), c("6"), c("5"), c("10")); poor.seats.get(0).points = 150; poor.bet(0, 100); poor.deal();
        check("No double without enough points", !poor.allowed().contains(Table.Action.DOUBLE), "150 points, bet 100");
        check("Odd bets are refused (steps of 10)", !rigged(c("K")).bet(0, 15), "bet 15");

        // ---- split ----
        t = dealt(100, c("8"), c("10"), c("8", 1), c("7"), c("3"), c("K"), c("K", 1), c("Q", 2));
        // guest 8 8 vs house 10 7; split: hand 1 = 8 3, hand 2 = 8 K
        boolean canS = t.allowed().contains(Table.Action.SPLIT);
        t.act(Table.Action.SPLIT);
        Table.Seat sp = t.seats.get(0);
        check("Split makes two hands with their own bet", canS && sp.hands.size() == 2 && sp.points == 800 && sp.hands.get(1).bet == 100, sp.hands.size() + " hands, points " + sp.points);
        boolean das = t.allowed().contains(Table.Action.DOUBLE);   // 8 3 = 11 after a split
        t.act(Table.Action.DOUBLE);                                // gets K = 21
        t.act(Table.Action.STAND);                                 // 8 K = 18 vs house 17
        check("Double after split is allowed and both hands are paid", das && t.phase() == Table.Phase.DONE && sp.points == 700 + 400 + 200, "points " + sp.points + " · " + sp.hands.get(0).result + " / " + sp.hands.get(1).result);
        t = dealt(100, c("A"), c("9"), c("A", 1), c("7"), c("K"), c("A", 2), c("6"));
        t.act(Table.Action.SPLIT);
        Hand a1 = t.seats.get(0).hands.get(0), a2 = t.seats.get(0).hands.get(1);
        check("Split aces: one card each, no more play", t.phase() == Table.Phase.DONE && a1.cards.size() == 2 && a2.cards.size() == 2, a1.show() + " / " + a2.show());
        check("Ace + ten after a split is 21, not blackjack (pays 1:1)", !a1.blackjack() && a1.returned == 200, a1.show() + " back " + a1.returned);
        check("Split aces are not split again", a2.splitAces && Cards.isAce(a2.cards.get(1)), a2.show());
        t = dealt(100, c("K"), c("9"), c("J"), c("7"));
        check("Ten and jack count as a pair", t.allowed().contains(Table.Action.SPLIT), t.seats.get(0).hands.get(0).show());
        t = dealt(10, c("8"), c("10"), c("8", 1), c("7"), c("8", 2), c("8", 3), c("8", 1), c("2"), c("2"), c("2"), c("2"));
        int splits = 0; while (t.allowed().contains(Table.Action.SPLIT)) { t.act(Table.Action.SPLIT); splits++; }
        check("At most 4 hands from splitting", t.seats.get(0).hands.size() == 4 && splits == 3, t.seats.get(0).hands.size() + " hands");

        // ---- several guests, betting ----
        Table many = new Table(R, 7, "Ana", "Beto", "Carla", "Dani");
        many.bet(0, 50); many.bet(2, 100); // Beto and Dani sit out
        many.deal();
        check("Only guests who bet get cards", many.seats.get(1).hands.isEmpty() && many.seats.get(3).hands.isEmpty() && many.seats.get(0).hands.size() == 1 && many.seats.get(2).hands.size() == 1, "Ana and Carla play");
        check("No dealing without a bet", !new Table(R, 1, "Solo").deal(), "nobody bet");
        check("Nothing can be done out of turn", !new Table(R, 1, "Solo").act(Table.Action.HIT), "betting phase");

        // ---- long run: many rounds with basic strategy ----
        long wagered = 0, net = 0; int rounds = 0, shuffles = 0; boolean neverNegative = true, conserved = true;
        Table big = new Table(R, 2026, "A", "B", "C");
        for (Table.Seat s : big.seats) s.points = 1_000_000_000;
        int lastRecord = 0;
        for (int i = 0; i < 200_000; i++) {
            long before = 0; for (Table.Seat s : big.seats) before += s.points;
            for (int k = 0; k < 3; k++) big.bet(k, 10);
            big.deal();
            int guard = 0;
            while (big.phase() == Table.Phase.PLAYING && guard++ < 50) big.act(Strategy.pick(big));
            if (big.phase() != Table.Phase.DONE) { conserved = false; break; }
            long after = 0;
            for (Table.Seat s : big.seats) { after += s.points; if (s.points < 0) neverNegative = false; for (Hand h : s.hands) wagered += h.bet; }
            net += after - before;
            for (int j = lastRecord; j < big.record().size(); j++) if (big.record().get(j).contains("reshuffled")) shuffles++;
            lastRecord = big.record().size();
            big.nextRound(); rounds++;
        }
        double edge = -100.0 * net / wagered;
        check("200,000 rounds finish cleanly", rounds == 200_000 && conserved, rounds + " rounds");
        check("House edge with basic strategy is about 0.5% (between -1% and 2%)", edge > -1 && edge < 2, String.format("house edge %.2f%% over %d points bet", edge, wagered));
        check("The shoe is reshuffled at the cut card", shuffles > 1000, shuffles + " reshuffles");
        check("Points never go below zero", neverNegative, "all seats");

        // ---- replay ----
        check("Same seed + same moves = the same record, line for line", play(99).equals(play(99)), play(99).size() + " lines");
        return results;
    }

    /** A short game used for the replay check and the sample record file. */
    public static List<String> play(long seed) {
        Table t = new Table(new Rules(), seed, "Ana", "Beto");
        for (int i = 0; i < 12; i++) {
            t.bet(0, 50); t.bet(1, 20);
            t.deal();
            while (t.phase() == Table.Phase.PLAYING) t.act(Strategy.pick(t));
            t.nextRound();
        }
        return new ArrayList<>(t.record());
    }

    public static void main(String[] args) throws IOException {
        List<Result> res = new Tests().run();
        int bad = 0;
        for (Result r : res) { System.out.println((r.ok ? "PASS  " : "FAIL  ") + r.name + "  ·  " + r.detail); if (!r.ok) bad++; }
        System.out.println(bad == 0 ? "All " + res.size() + " Blackjack checks pass." : bad + " of " + res.size() + " checks FAIL.");
        if (args.length > 0) try (FileWriter w = new FileWriter(args[0])) { for (String l : play(99)) w.write(l + "\n"); }
        if (bad > 0) System.exit(1);
    }
}
