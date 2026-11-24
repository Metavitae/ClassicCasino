package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Backgammon (founder, Nov 23), plain Java: the app, the computer checks (BackgammonTests) and the phones-together
 * link all drive this class. Dice come from a seed, so every phone at a table rolls the same numbers.
 *
 * Each side counts its own way, as players do: points 1-24 from its own home (1-6) to the far end (24),
 * 25 = the bar, 0 = off the board. Side 0 starts, as White; side 1 is Black. A step moves one checker by one die.
 * Every rule: entering from the bar first, a point with 2+ of the other side is closed, a single checker is hit,
 * bearing off only with all 15 at home (a bigger die may take off the highest checker), and you must use both dice
 * if you can (or the bigger one if only one can be used); doubles play four times. A win counts 1, a gammon 2
 * (they bore off none), a backgammon 3 (and they still have one on the bar or in your home).
 */
public class Backgammon {
    public enum Phase { ROLL, MOVE, DONE }
    /** [side][point]: how many of that side's checkers stand on its own point (25 = bar, 0 = off) */
    public final int[][] at = new int[2][26];
    private int turn = 0;
    private Phase phase = Phase.ROLL;
    private final Random dice;
    private int d1, d2;
    /** the dice still to play this turn */
    private final List<Integer> left = new ArrayList<>();
    /** every legal way to play this roll (each a list of steps), cut down as steps are made */
    private List<List<Integer>> plays = new ArrayList<>();
    private final List<Integer> madeThisTurn = new ArrayList<>();
    private int winner = -1, worth = 0;
    private final List<String> record = new ArrayList<>();
    private boolean opening = true;

    public static final String[] NAMES = {"White", "Black"};

    public Backgammon(long seed) {
        dice = new Random(seed);
        for (int s = 0; s < 2; s++) { at[s][24] = 2; at[s][13] = 5; at[s][8] = 3; at[s][6] = 5; }
    }

    // ------------------------------------------------------------------ reading
    public int turn() { return turn; }
    public Phase phase() { return phase; }
    public int die1() { return d1; }
    public int die2() { return d2; }
    public List<Integer> diceLeft() { return Collections.unmodifiableList(left); }
    public int winner() { return winner; }
    public int worth() { return worth; }
    public List<String> record() { return Collections.unmodifiableList(record); }
    public boolean opening() { return opening; }
    /** the other side's checkers on MY point p (they count the board the other way) */
    public int theirsOn(int side, int p) { return p >= 1 && p <= 24 ? at[1 - side][25 - p] : 0; }
    public int pips(int side) { int n = 0; for (int p = 1; p <= 25; p++) n += at[side][p] * p; return n; }

    // a step: from << 5 | to (to = 0 means off). For the screen: from / to of a step.
    public static int step(int from, int to) { return from << 5 | to; }
    public static int from(int st) { return st >> 5; }
    public static int to(int st) { return st & 31; }

    // ------------------------------------------------------------------ rolling
    /** Roll the dice. At the very start each side throws one die and the higher starts, playing both numbers. */
    public boolean roll() {
        if (phase != Phase.ROLL) return false;
        if (opening) {
            int a, b;
            do { a = 1 + dice.nextInt(6); b = 1 + dice.nextInt(6); if (a == b) record.add("both throw " + a + ", again"); } while (a == b);
            turn = a > b ? 0 : 1; d1 = Math.max(a, b); d2 = Math.min(a, b);
            record.add("White throws " + a + ", Black throws " + b + " · " + NAMES[turn] + " starts with " + d1 + "-" + d2);
            opening = false;
        } else {
            d1 = 1 + dice.nextInt(6); d2 = 1 + dice.nextInt(6);
            record.add(NAMES[turn] + " rolls " + d1 + "-" + d2);
        }
        left.clear();
        if (d1 == d2) for (int i = 0; i < 4; i++) left.add(d1); else { left.add(d1); left.add(d2); }
        madeThisTurn.clear();
        plays = allPlays();
        phase = Phase.MOVE;
        if (plays.isEmpty() || plays.get(0).isEmpty()) { record.add(NAMES[turn] + " cannot move"); endTurn(); }
        return true;
    }

    // ------------------------------------------------------------------ moving
    /** the steps that may be made now (each the first step of some full legal play) */
    public List<Integer> steps() {
        Set<Integer> s = new java.util.LinkedHashSet<>();
        if (phase == Phase.MOVE) for (List<Integer> p : plays) if (!p.isEmpty()) s.add(p.get(0));
        return new ArrayList<>(s);
    }
    public List<Integer> stepsFrom(int from) { List<Integer> o = new ArrayList<>(); for (int s : steps()) if (from(s) == from) o.add(s); return o; }

    /** make one step; false if it is not one of the legal ones now. The turn ends by itself when the play is complete. */
    public boolean move(int st) {
        if (phase != Phase.MOVE || !steps().contains(st)) return false;
        int die = dieFor(turn, st);
        boolean hit = apply(turn, st);
        left.remove(Integer.valueOf(die));
        madeThisTurn.add(st);
        List<List<Integer>> next = new ArrayList<>();
        for (List<Integer> p : plays) if (!p.isEmpty() && p.get(0) == st) next.add(p.subList(1, p.size()));
        plays = next;
        record.add(NAMES[turn] + " " + (from(st) == 25 ? "bar" : String.valueOf(from(st))) + "/" + (to(st) == 0 ? "off" : String.valueOf(to(st))) + (hit ? "*" : ""));
        if (at[turn][0] == 15) { win(); return true; }
        boolean done = true; for (List<Integer> p : plays) if (!p.isEmpty()) done = false;
        if (done) endTurn();
        return true;
    }
    /** which die a step uses (bearing off with a bigger die uses that die) */
    private int dieFor(int side, int st) {
        int dist = from(st) - to(st);
        if (left.contains(dist)) return dist;
        int best = 7; for (int d : left) if (d > dist && d < best) best = d;
        return best;
    }

    private void endTurn() { left.clear(); plays = new ArrayList<>(); turn = 1 - turn; phase = Phase.ROLL; }

    private void win() {
        winner = turn; int o = 1 - turn;
        boolean noneOff = at[o][0] == 0;
        boolean deep = at[o][25] > 0; for (int p = 19; p <= 24; p++) if (at[o][p] > 0) deep = true; // in the winner's home = their own 19-24
        worth = noneOff ? (deep ? 3 : 2) : 1;
        record.add(NAMES[turn] + " bears off the last one · wins " + (worth == 3 ? "a backgammon (3)" : worth == 2 ? "a gammon (2)" : "(1)"));
        phase = Phase.DONE; left.clear(); plays = new ArrayList<>();
    }

    /** a side gives up the game (counts 1) */
    public void resign(int side) {
        if (phase == Phase.DONE) return;
        winner = 1 - side; worth = 1; phase = Phase.DONE; record.add(NAMES[side] + " gives up · " + NAMES[winner] + " wins (1)");
    }

    // ------------------------------------------------------------------ the rules of a single step
    private boolean allHome(int side) { for (int p = 7; p <= 25; p++) if (at[side][p] > 0) return false; return true; }

    /** every single step with die d for side */
    private List<Integer> singles(int side, int d) {
        List<Integer> out = new ArrayList<>();
        int[] me = at[side];
        if (me[25] > 0) { int t = 25 - d; if (theirsOn(side, t) < 2) out.add(step(25, t)); return out; }
        boolean home = allHome(side);
        for (int p = 1; p <= 24; p++) {
            if (me[p] == 0) continue;
            int t = p - d;
            if (t >= 1) { if (theirsOn(side, t) < 2) out.add(step(p, t)); }
            else if (home) {
                if (t == 0) out.add(step(p, 0));
                else { boolean higher = false; for (int q = p + 1; q <= 6; q++) if (me[q] > 0) higher = true; if (!higher) out.add(step(p, 0)); }
            }
        }
        return out;
    }
    /** move a checker; returns true if it hit one */
    private boolean apply(int side, int st) {
        int a = from(st), t = to(st);
        at[side][a]--; at[side][t]++;
        if (t >= 1 && at[1 - side][25 - t] == 1) { at[1 - side][25 - t] = 0; at[1 - side][25]++; return true; }
        return false;
    }
    private void undo(int side, int st, boolean hit) {
        int a = from(st), t = to(st);
        if (hit) { at[1 - side][25]--; at[1 - side][25 - t] = 1; }
        at[side][t]--; at[side][a]++;
    }

    /** every legal full play of this roll: as many dice as can be used, and the bigger die when only one can */
    private List<List<Integer>> allPlays() {
        List<List<Integer>> all = new ArrayList<>();
        Set<String> seenEnd = new HashSet<>();
        List<Integer> dl = new ArrayList<>(left);
        dfs(turn, dl, new ArrayList<>(), all, seenEnd);
        int max = 0; for (List<Integer> p : all) max = Math.max(max, p.size());
        List<List<Integer>> best = new ArrayList<>();
        for (List<Integer> p : all) if (p.size() == max) best.add(p);
        if (max == 1 && d1 != d2) {
            // only one die can be played: it must be the bigger one if that one can be played
            int big = Math.max(d1, d2);
            List<List<Integer>> withBig = new ArrayList<>();
            for (List<Integer> p : best) if (usesDie(turn, p.get(0), big)) withBig.add(p);
            if (!withBig.isEmpty()) best = withBig;
        }
        return best;
    }
    private boolean usesDie(int side, int st, int d) { int dist = from(st) - to(st); return dist == d || (to(st) == 0 && dist < d); }

    private void dfs(int side, List<Integer> dl, List<Integer> path, List<List<Integer>> out, Set<String> seenEnd) {
        boolean any = false;
        Set<Integer> triedDie = new HashSet<>();
        for (int i = 0; i < dl.size(); i++) {
            int d = dl.get(i);
            if (!triedDie.add(d)) continue;
            for (int st : singles(side, d)) {
                any = true;
                boolean hit = apply(side, st);
                List<Integer> rest = new ArrayList<>(dl); rest.remove(i);
                path.add(st);
                if (at[side][0] == 15) out.add(new ArrayList<>(path)); else dfs(side, rest, path, out, seenEnd);
                path.remove(path.size() - 1);
                undo(side, st, hit);
            }
        }
        if (!any) {
            // keep one play per end position, but keep every order of the same steps (the screen lets you pick either)
            out.add(new ArrayList<>(path));
        }
    }

    // ------------------------------------------------------------------ for the house's player
    /** every full play now, with the board it leaves (copied), for the bot to compare */
    public List<List<Integer>> playsNow() { return Collections.unmodifiableList(plays); }
    /** a copy of the checkers after a whole play by the side to move */
    public int[][] after(List<Integer> play) {
        int[][] c = {at[0].clone(), at[1].clone()};
        int s = turn;
        for (int st : play) {
            int a = from(st), t = to(st);
            c[s][a]--; c[s][t]++;
            if (t >= 1 && c[1 - s][25 - t] == 1) { c[1 - s][25 - t] = 0; c[1 - s][25]++; }
        }
        return c;
    }
}
