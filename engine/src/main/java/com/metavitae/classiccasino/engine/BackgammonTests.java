package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Backgammon rules, checked on the computer (CI) and in the app's Lab. Run: java ...engine.BackgammonTests */
public class BackgammonTests {
    private final List<Tests.Result> results = new ArrayList<>();
    private void check(String name, boolean ok, String detail) { results.add(new Tests.Result(name, ok, detail)); }

    /** a board set by hand: who moves, the dice, and the checkers as {side, point, count} */
    private static Backgammon set(int turn, int a, int b, int[]... spots) {
        Backgammon g = new Backgammon(1);
        for (int s = 0; s < 2; s++) java.util.Arrays.fill(g.at[s], 0);
        int[] placed = new int[2];
        for (int[] x : spots) { g.at[x[0]][x[1]] += x[2]; placed[x[0]] += x[2]; }
        for (int s = 0; s < 2; s++) g.at[s][0] += 15 - placed[s];   // the rest are already off
        try {
            java.lang.reflect.Field f;
            f = Backgammon.class.getDeclaredField("turn"); f.setAccessible(true); f.setInt(g, turn);
            f = Backgammon.class.getDeclaredField("opening"); f.setAccessible(true); f.setBoolean(g, false);
            f = Backgammon.class.getDeclaredField("d1"); f.setAccessible(true); f.setInt(g, a);
            f = Backgammon.class.getDeclaredField("d2"); f.setAccessible(true); f.setInt(g, b);
            f = Backgammon.class.getDeclaredField("phase"); f.setAccessible(true); f.set(g, Backgammon.Phase.MOVE);
            @SuppressWarnings("unchecked") List<Integer> left = (List<Integer>) get(g, "left");
            left.clear(); if (a == b) for (int i = 0; i < 4; i++) left.add(a); else { left.add(a); left.add(b); }
            java.lang.reflect.Method m = Backgammon.class.getDeclaredMethod("allPlays"); m.setAccessible(true);
            f = Backgammon.class.getDeclaredField("plays"); f.setAccessible(true); f.set(g, m.invoke(g));
        } catch (Exception e) { throw new RuntimeException(e); }
        return g;
    }
    private static Object get(Object o, String n) throws Exception { java.lang.reflect.Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    private static String steps(Backgammon g) { StringBuilder b = new StringBuilder(); for (int s : g.steps()) b.append(Backgammon.from(s)).append('/').append(Backgammon.to(s)).append(' '); return b.toString().trim(); }

    public List<Tests.Result> run() {
        Backgammon g = new Backgammon(5);
        int n0 = 0, n1 = 0; for (int p = 0; p <= 25; p++) { n0 += g.at[0][p]; n1 += g.at[1][p]; }
        check("15 checkers each, 167 pips each to start", n0 == 15 && n1 == 15 && g.pips(0) == 167 && g.pips(1) == 167, g.pips(0) + " / " + g.pips(1));
        g.roll();
        check("the first throw: different dice, the higher starts", g.die1() > g.die2() && g.phase() == Backgammon.Phase.MOVE, g.record().get(g.record().size() - 1));

        Backgammon o31 = set(0, 3, 1, new int[]{0, 24, 2}, new int[]{0, 13, 5}, new int[]{0, 8, 3}, new int[]{0, 6, 5}, new int[]{1, 24, 2}, new int[]{1, 13, 5}, new int[]{1, 8, 3}, new int[]{1, 6, 5});
        boolean made = o31.move(Backgammon.step(8, 5)) && o31.move(Backgammon.step(6, 5));
        check("3-1 at the start: 8/5 6/5 makes the 5 point", made && o31.at[0][5] == 2 && o31.turn() == 1, "");

        Backgammon bar = set(0, 6, 5, new int[]{0, 25, 1}, new int[]{0, 13, 14}, new int[]{1, 6, 2}, new int[]{1, 13, 13});
        check("on the bar: you must come in first, closed points stay closed", steps(bar).equals("25/20"), steps(bar));

        Backgammon closed = set(0, 6, 6, new int[]{0, 25, 1}, new int[]{0, 13, 14}, new int[]{1, 6, 2}, new int[]{1, 13, 13});
        check("can't come in on a closed point: the turn passes", closed.steps().isEmpty(), steps(closed));

        Backgammon hit = set(0, 2, 1, new int[]{0, 8, 2}, new int[]{0, 13, 13}, new int[]{1, 19, 1}, new int[]{1, 13, 14});
        hit.move(Backgammon.step(8, 6));
        check("a single checker is hit and goes to the bar", hit.at[1][25] == 1 && hit.at[1][19] == 0, hit.record().toString());

        Backgammon both = set(0, 6, 5, new int[]{0, 13, 1}, new int[]{0, 8, 14}, new int[]{1, 18, 2}, new int[]{1, 13, 13});
        // 13/7 then 7/2 uses both; 13/8 then... 8/2 blocked? (their 18 = our 7 is closed): only plays using both dice
        boolean allBoth = true; for (List<Integer> p : both.playsNow()) if (p.size() != 2) allBoth = false;
        check("you must use both dice if you can", allBoth, both.playsNow().size() + " plays");

        // one checker that can move; 13/7 or 13/11, but after either the other die would land on 5 (closed): only one die plays
        Backgammon big = set(0, 6, 2, new int[]{0, 13, 1}, new int[]{0, 1, 14}, new int[]{1, 20, 2}, new int[]{1, 1, 13});
        check("when only one die can be played, the bigger must be played", steps(big).equals("13/7"), steps(big));

        Backgammon off = set(0, 6, 5, new int[]{0, 4, 1}, new int[]{0, 2, 1}, new int[]{1, 24, 15});
        boolean bore = off.move(Backgammon.step(4, 0));
        check("bearing off: a bigger die takes off the highest checker", bore && off.at[0][0] == 14, off.record().toString());
        Backgammon notYet = set(0, 6, 5, new int[]{0, 8, 1}, new int[]{0, 2, 14}, new int[]{1, 24, 15});
        boolean offTooSoon = false; for (int s : notYet.steps()) if (Backgammon.to(s) == 0 && Backgammon.from(s) != 8) offTooSoon = true;
        check("no bearing off until all 15 are home", !offTooSoon, steps(notYet));

        Backgammon gam = set(0, 6, 5, new int[]{0, 5, 1}, new int[]{1, 1, 15});
        // White has 14 off, 1 left; Black has none off and all 15 still... on their 1? That is "home" for them; gammon
        // (they bore none off) but not a backgammon (none on the bar or in White's home: White's home is their 19-24)
        gam.move(Backgammon.step(5, 0));
        check("a gammon counts 2", gam.winner() == 0 && gam.worth() == 2, gam.record().toString());
        Backgammon bgm = set(0, 6, 5, new int[]{0, 5, 1}, new int[]{1, 25, 1}, new int[]{1, 1, 14});
        bgm.move(Backgammon.step(5, 0));
        check("a backgammon counts 3", bgm.winner() == 0 && bgm.worth() == 3, "");

        // the house's player against itself: every game must finish, with legal steps only
        Random r = new Random(3); int finished = 0, turns = 0; String last = "";
        for (int k = 0; k < 30; k++) {
            Backgammon x = new Backgammon(100 + k); int guard = 0;
            while (x.phase() != Backgammon.Phase.DONE && guard++ < 2000) {
                if (x.phase() == Backgammon.Phase.ROLL) { x.roll(); continue; }
                List<Integer> p = BackgammonBot.pick(x, k % 2 == 0 ? BackgammonBot.Level.SHARP : BackgammonBot.Level.RELAXED, r);
                if (p == null) break;
                for (int st : p) if (!x.move(st)) { guard = 99999; break; }
                turns++;
            }
            if (x.phase() == Backgammon.Phase.DONE) finished++;
            last = x.record().get(x.record().size() - 1);
        }
        check("30 bot games all finish with legal moves", finished == 30, finished + " finished · " + turns + " turns · " + last);

        // sharp should beat a player that moves at random
        Random r2 = new Random(9); int sharpWins = 0;
        for (int k = 0; k < 40; k++) {
            Backgammon x = new Backgammon(500 + k);
            while (x.phase() != Backgammon.Phase.DONE) {
                if (x.phase() == Backgammon.Phase.ROLL) { x.roll(); continue; }
                List<List<Integer>> ps = x.playsNow();
                List<Integer> p = x.turn() == 0 ? BackgammonBot.pick(x, BackgammonBot.Level.SHARP, null) : ps.get(r2.nextInt(ps.size()));
                for (int st : p) x.move(st);
            }
            if (x.winner() == 0) sharpWins++;
        }
        check("the sharp player beats random moves most games", sharpWins >= 30, sharpWins + " of 40");
        return results;
    }

    public static void main(String[] args) {
        List<Tests.Result> res = new BackgammonTests().run();
        int ok = 0;
        for (Tests.Result r : res) { System.out.println((r.ok ? "PASS " : "FAIL ") + r.name + (r.detail.isEmpty() ? "" : "  [" + r.detail + "]")); if (r.ok) ok++; }
        System.out.println(ok + " of " + res.size() + " Backgammon checks pass");
        if (ok != res.size()) System.exit(1);
    }
}
