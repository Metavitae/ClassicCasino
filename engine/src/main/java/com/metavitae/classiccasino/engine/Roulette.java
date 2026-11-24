package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * European roulette (founder, Nov 18): one zero, 37 pockets, 0 to 36. Plain code, no Android, so the same rules run
 * in the app, in the Lab and in the computer checks. Fun points only.
 *
 * Bets and what they pay (the bet comes back on top of the win):
 *   one number 35 to 1 · two numbers (split) 17 to 1 · row of three (street) 11 to 1 · 0-1-2 or 0-2-3 (trio) 11 to 1
 *   four numbers (corner) 8 to 1 · 0-1-2-3 (first four) 8 to 1 · two rows, six numbers (line) 5 to 1
 *   column 2 to 1 · dozen 2 to 1 · red, black, odd, even, 1-18, 19-36: 1 to 1
 * Zero: every bet that does not cover 0 loses, even-money bets too (no "la partage", no "en prison").
 * So every bet keeps the same house edge, 1/37 = 2.70%.
 *
 * Several seats can bet on the same spin (several phones later); solo is one seat. Every step goes to record(),
 * and the same seed gives the same numbers.
 */
public final class Roulette {
    /** Chips go on in steps of 10. */
    public static final int STEP = 10;
    public static final int POCKETS = 37;
    /** The European wheel, clockwise from the zero. */
    public static final int[] WHEEL = {0, 32, 15, 19, 4, 21, 2, 25, 17, 34, 6, 27, 13, 36, 11, 30, 8, 23, 10, 5, 24, 16,
            33, 1, 20, 14, 31, 9, 22, 18, 29, 7, 28, 12, 35, 3, 26};
    private static final boolean[] RED = new boolean[POCKETS];
    private static final int[] POCKET_OF = new int[POCKETS];
    static {
        for (int n : new int[]{1, 3, 5, 7, 9, 12, 14, 16, 18, 19, 21, 23, 25, 27, 30, 32, 34, 36}) RED[n] = true;
        for (int i = 0; i < POCKETS; i++) POCKET_OF[WHEEL[i]] = i;
    }
    public static boolean red(int n) { return n > 0 && n < POCKETS && RED[n]; }
    public static boolean black(int n) { return n > 0 && n < POCKETS && !RED[n]; }
    /** Where number n sits on the wheel (0 = the zero, then clockwise). */
    public static int pocketOf(int n) { return POCKET_OF[n]; }

    public enum Kind {
        STRAIGHT(35), SPLIT(17), STREET(11), TRIO(11), CORNER(8), FIRST_FOUR(8), LINE(5),
        COLUMN(2), DOZEN(2), RED(1), BLACK(1), ODD(1), EVEN(1), LOW(1), HIGH(1);
        /** Pays this many to one. */
        public final int pays;
        Kind(int pays) { this.pays = pays; }
    }

    /** A place on the layout: what it covers and its name ("17", "split 1-2", "red", "dozen 2"...). */
    public static final class Spot {
        public final Kind kind;
        public final int[] numbers;
        public final String id;
        private Spot(Kind kind, String id, int... numbers) { this.kind = kind; this.id = id; this.numbers = numbers; }
        public boolean covers(int n) { for (int x : numbers) if (x == n) return true; return false; }
    }

    // ------------------------------------------------------------------ the places on the layout
    // On the layout the numbers run in rows of three: 1-2-3, 4-5-6 ... 34-35-36. Columns: 1 = 1,4,7..; 2 = 2,5,8..; 3 = 3,6,9..
    public static Spot straight(int n) { return n < 0 || n > 36 ? null : new Spot(Kind.STRAIGHT, "" + n, n); }
    /** Two numbers side by side on the layout (or 0 with 1, 2 or 3). Null if they don't touch. */
    public static Spot split(int a, int b) {
        int lo = Math.min(a, b), hi = Math.max(a, b);
        boolean ok = (lo == 0 && hi >= 1 && hi <= 3)
                || (lo >= 1 && hi <= 36 && (hi == lo + 3 || (hi == lo + 1 && lo % 3 != 0)));
        return ok ? new Spot(Kind.SPLIT, "split " + lo + "-" + hi, lo, hi) : null;
    }
    /** A row of three: first = 1, 4, 7 ... 34. */
    public static Spot street(int first) {
        if (first < 1 || first > 34 || first % 3 != 1) return null;
        return new Spot(Kind.STREET, "street " + first + "-" + (first + 2), first, first + 1, first + 2);
    }
    /** 0-1-2 (trio(1)) or 0-2-3 (trio(3)). */
    public static Spot trio(int side) {
        if (side == 1) return new Spot(Kind.TRIO, "trio 0-1-2", 0, 1, 2);
        if (side == 3) return new Spot(Kind.TRIO, "trio 0-2-3", 0, 2, 3);
        return null;
    }
    /** Four numbers meeting at a corner; low = the smallest of them (not in column 3, not above 32). */
    public static Spot corner(int low) {
        if (low < 1 || low > 32 || low % 3 == 0) return null;
        return new Spot(Kind.CORNER, "corner " + low + "-" + (low + 4), low, low + 1, low + 3, low + 4);
    }
    public static Spot firstFour() { return new Spot(Kind.FIRST_FOUR, "first four 0-3", 0, 1, 2, 3); }
    /** Two rows, six numbers: first = 1, 4 ... 31. */
    public static Spot line(int first) {
        if (first < 1 || first > 31 || first % 3 != 1) return null;
        int[] n = new int[6]; for (int i = 0; i < 6; i++) n[i] = first + i;
        return new Spot(Kind.LINE, "line " + first + "-" + (first + 5), n);
    }
    /** Column 1, 2 or 3 (12 numbers each). */
    public static Spot column(int c) {
        if (c < 1 || c > 3) return null;
        int[] n = new int[12]; for (int i = 0; i < 12; i++) n[i] = c + 3 * i;
        return new Spot(Kind.COLUMN, "column " + c, n);
    }
    /** Dozen 1 (1-12), 2 (13-24) or 3 (25-36). */
    public static Spot dozen(int d) {
        if (d < 1 || d > 3) return null;
        int[] n = new int[12]; for (int i = 0; i < 12; i++) n[i] = (d - 1) * 12 + 1 + i;
        return new Spot(Kind.DOZEN, "dozen " + d, n);
    }
    public static Spot red() { return pick(Kind.RED, "red"); }
    public static Spot black() { return pick(Kind.BLACK, "black"); }
    public static Spot odd() { return pick(Kind.ODD, "odd"); }
    public static Spot even() { return pick(Kind.EVEN, "even"); }
    public static Spot low() { return pick(Kind.LOW, "1-18"); }
    public static Spot high() { return pick(Kind.HIGH, "19-36"); }
    private static Spot pick(Kind k, String id) {
        int[] tmp = new int[18]; int c = 0;
        for (int n = 1; n <= 36; n++) {
            boolean in;
            switch (k) {
                case RED: in = red(n); break;
                case BLACK: in = black(n); break;
                case ODD: in = n % 2 == 1; break;
                case EVEN: in = n % 2 == 0; break;
                case LOW: in = n <= 18; break;
                default: in = n >= 19;
            }
            if (in) tmp[c++] = n;
        }
        return new Spot(k, id, tmp);
    }

    // ------------------------------------------------------------------ seats and bets
    public static final class Bet {
        public final Spot spot; public final int amount;
        Bet(Spot spot, int amount) { this.spot = spot; this.amount = amount; }
    }
    public static final class Seat {
        public final String name; public final boolean guest;
        /** Points not on the table. */
        public int points;
        /** Chips on the layout, in the order they went down (undo takes the last one off). */
        public final List<Bet> bets = new ArrayList<>();
        /** The last spin: what was on the table, and what came back (bet + win). */
        public int lastStaked, lastBack;
        Seat(String name, boolean guest, int points) { this.name = name; this.guest = guest; this.points = points; }
        public int onTable() { int s = 0; for (Bet b : bets) s += b.amount; return s; }
        public int on(String id) { int s = 0; for (Bet b : bets) if (b.spot.id.equals(id)) s += b.amount; return s; }
    }

    public final List<Seat> seats = new ArrayList<>();
    private final List<Integer> results = new ArrayList<>();
    private final List<String> record = new ArrayList<>();
    private final Random rng;
    private final int[] fixed;
    private int spins;

    public Roulette(long seed) { rng = new Random(seed); fixed = null; }
    private Roulette(int[] results) { rng = new Random(0); fixed = results; }
    /** For the checks: the ball lands on these numbers, in order. */
    public static Roulette fixed(int... results) { return new Roulette(results); }

    public Seat sit(String name, boolean guest, int points) { Seat s = new Seat(name, guest, points); seats.add(s); return s; }
    public List<Integer> results() { return Collections.unmodifiableList(results); }
    public List<String> record() { return record; }
    public int spins() { return spins; }
    public Random rng() { return rng; }
    private void log(String s) { record.add("spin " + (spins + 1) + " · " + Words.you(s)); }

    /** Puts chips on a spot. False if it isn't a real spot, not a step of 10, or more than the seat has. */
    public boolean place(int seat, Spot spot, int amount) {
        Seat s = seats.get(seat);
        if (spot == null || amount <= 0 || amount % STEP != 0 || amount > s.points) return false;
        s.points -= amount;
        s.bets.add(new Bet(spot, amount));
        log(s.name + " puts " + amount + " on " + spot.id);
        return true;
    }
    /** Takes the last chips put down back. */
    public boolean undo(int seat) {
        Seat s = seats.get(seat);
        if (s.bets.isEmpty()) return false;
        Bet b = s.bets.remove(s.bets.size() - 1);
        s.points += b.amount;
        log(s.name + " takes back " + b.amount + " from " + b.spot.id);
        return true;
    }
    /** Takes every chip back. Returns how many points came back. */
    public int clear(int seat) {
        Seat s = seats.get(seat);
        int back = s.onTable();
        if (back == 0) return 0;
        s.points += back; s.bets.clear();
        log(s.name + " takes all " + back + " back");
        return back;
    }

    /** Spins: the ball lands, every seat is paid, the layout is cleared. Returns the number. */
    public int spin() {
        int n = fixed != null ? fixed[spins % fixed.length] : rng.nextInt(POCKETS);
        log("ball lands on " + name(n));
        for (Seat s : seats) {
            int staked = 0, back = 0;
            StringBuilder sb = new StringBuilder();
            for (Bet b : s.bets) {
                staked += b.amount;
                boolean win = b.spot.covers(n);
                if (win) back += b.amount * (b.spot.kind.pays + 1);
                if (sb.length() > 0) sb.append(", ");
                sb.append(b.spot.id).append(' ').append(b.amount).append(win ? " wins " + b.amount * b.spot.kind.pays : " loses");
            }
            s.points += back; s.lastStaked = staked; s.lastBack = back; s.bets.clear();
            if (staked > 0) log(s.name + ": " + sb + " · put " + staked + ", back " + back + ", net " + (back - staked) + " · now " + s.points);
        }
        results.add(n); spins++;
        return n;
    }

    public static String name(int n) { return n == 0 ? "0 green" : n + (red(n) ? " red" : " black"); }
}
