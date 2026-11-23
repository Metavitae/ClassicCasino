package com.metavitae.classiccasino.engine;

import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * European roulette rules, checked on the computer (CI) and in the app's Lab with the real engine code.
 * Run: java ...engine.RouletteTests [record-sample.txt]
 */
public class RouletteTests {
    private final List<Tests.Result> results = new ArrayList<>();
    private void check(String name, boolean ok, String detail) { results.add(new Tests.Result(name, ok, detail)); }

    /** Every place a chip can go, one of each. */
    static List<Roulette.Spot> allSpots() {
        List<Roulette.Spot> s = new ArrayList<>();
        for (int n = 0; n <= 36; n++) s.add(Roulette.straight(n));
        for (int a = 0; a <= 36; a++) for (int b = a + 1; b <= 36; b++) { Roulette.Spot x = Roulette.split(a, b); if (x != null) s.add(x); }
        for (int f = 1; f <= 34; f += 3) s.add(Roulette.street(f));
        s.add(Roulette.trio(1)); s.add(Roulette.trio(3));
        for (int n = 1; n <= 32; n++) { Roulette.Spot x = Roulette.corner(n); if (x != null) s.add(x); }
        s.add(Roulette.firstFour());
        for (int f = 1; f <= 31; f += 3) s.add(Roulette.line(f));
        for (int c = 1; c <= 3; c++) { s.add(Roulette.column(c)); s.add(Roulette.dozen(c)); }
        s.add(Roulette.red()); s.add(Roulette.black()); s.add(Roulette.odd()); s.add(Roulette.even()); s.add(Roulette.low()); s.add(Roulette.high());
        return s;
    }

    public List<Tests.Result> run() {
        // ---- the wheel ----
        Set<Integer> seen = new HashSet<>(); for (int n : Roulette.WHEEL) seen.add(n);
        check("The wheel has 37 pockets, 0 to 36, each once", Roulette.WHEEL.length == 37 && seen.size() == 37 && seen.contains(0) && seen.contains(36), Roulette.WHEEL.length + " pockets");
        int reds = 0, blacks = 0; for (int n = 0; n <= 36; n++) { if (Roulette.red(n)) reds++; if (Roulette.black(n)) blacks++; }
        check("18 red, 18 black, the zero is neither", reds == 18 && blacks == 18 && !Roulette.red(0) && !Roulette.black(0), reds + " red, " + blacks + " black");
        boolean alt = true; for (int i = 1; i + 1 < 37; i++) if (Roulette.red(Roulette.WHEEL[i]) == Roulette.red(Roulette.WHEEL[i + 1])) alt = false;
        check("Round the wheel the colours take turns, red then black", alt, "");
        check("European order: 0, 32, 15, 19, 4 ... 3, 26", Roulette.WHEEL[1] == 32 && Roulette.WHEEL[2] == 15 && Roulette.WHEEL[36] == 26 && Roulette.WHEEL[35] == 3 && Roulette.WHEEL[18] == 10, "");
        boolean back = true; for (int i = 0; i < 37; i++) if (Roulette.pocketOf(Roulette.WHEEL[i]) != i) back = false;
        check("Each number knows its pocket on the wheel", back, "");

        // ---- what each bet covers and pays ----
        check("Payouts: 35, 17, 11, 11, 8, 8, 5, 2, 2, and 1 for the even-money bets",
                Roulette.Kind.STRAIGHT.pays == 35 && Roulette.Kind.SPLIT.pays == 17 && Roulette.Kind.STREET.pays == 11 && Roulette.Kind.TRIO.pays == 11
                        && Roulette.Kind.CORNER.pays == 8 && Roulette.Kind.FIRST_FOUR.pays == 8 && Roulette.Kind.LINE.pays == 5
                        && Roulette.Kind.COLUMN.pays == 2 && Roulette.Kind.DOZEN.pays == 2 && Roulette.Kind.RED.pays == 1 && Roulette.Kind.HIGH.pays == 1, "");
        boolean sizes = true; String bad = "";
        for (Roulette.Spot s : allSpots()) {
            int want;
            switch (s.kind) {
                case STRAIGHT: want = 1; break; case SPLIT: want = 2; break; case STREET: case TRIO: want = 3; break;
                case CORNER: case FIRST_FOUR: want = 4; break; case LINE: want = 6; break; case COLUMN: case DOZEN: want = 12; break;
                default: want = 18;
            }
            if (s.numbers.length != want) { sizes = false; bad = s.id; }
        }
        check("Each bet covers the right count: 1, 2, 3, 4, 6, 12 or 18 numbers", sizes, bad);
        boolean outsideNoZero = !Roulette.red().covers(0) && !Roulette.even().covers(0) && !Roulette.low().covers(0) && !Roulette.dozen(1).covers(0) && !Roulette.column(3).covers(0);
        check("No outside bet covers the zero (even is not zero)", outsideNoZero, "");
        check("Splits only where numbers touch: 1-2, 1-4, 0-3 yes; 3-4, 1-5, 0-4 no",
                Roulette.split(1, 2) != null && Roulette.split(1, 4) != null && Roulette.split(0, 3) != null
                        && Roulette.split(3, 4) == null && Roulette.split(1, 5) == null && Roulette.split(0, 4) == null && Roulette.split(36, 39) == null, "");
        int splits = 0; for (Roulette.Spot s : allSpots()) if (s.kind == Roulette.Kind.SPLIT) splits++;
        check("There are 60 splits on the layout (57 among 1-36, plus 0-1, 0-2, 0-3)", splits == 60, splits + " splits");
        int corners = 0; for (Roulette.Spot s : allSpots()) if (s.kind == Roulette.Kind.CORNER) corners++;
        check("22 corners; 1-2-4-5 is one, 3-4-6-7 is not", corners == 22 && Roulette.corner(1).covers(5) && Roulette.corner(3) == null, corners + " corners");
        check("Columns and dozens: column 1 is 1, 4 ... 34; dozen 3 is 25-36",
                Roulette.column(1).covers(34) && !Roulette.column(1).covers(35) && Roulette.dozen(3).covers(25) && Roulette.dozen(3).covers(36) && !Roulette.dozen(3).covers(24), "");

        // every bet has the same 2.70% house edge (counted exactly, no luck involved)
        boolean edge = true; String worst = "";
        for (Roulette.Spot s : allSpots()) {
            // 37 equal pockets, 1 point on the spot: back = (pays+1) on a win
            long backTimes37 = (long) s.numbers.length * (s.kind.pays + 1);
            if (backTimes37 != 36) { edge = false; worst = s.id + " " + backTimes37 + "/37"; }
        }
        check("Every bet gives back 36 of 37 on average: house edge 1/37 = 2.70% on all of them", edge, worst);

        // ---- paying ----
        Roulette g = Roulette.fixed(17, 0, 0, 5, 12);
        Roulette.Seat me = g.sit("You", true, 1000);
        g.place(0, Roulette.straight(17), 50);
        g.spin();
        check("50 on 17, ball on 17: wins 1,750, 1,800 comes back", me.lastBack == 1800 && me.points == 2750, "points " + me.points);
        g.place(0, Roulette.red(), 100); g.place(0, Roulette.even(), 100); g.place(0, Roulette.low(), 100);
        g.spin();
        check("Ball on 0: red, even and 1-18 all lose (no half back)", me.lastBack == 0 && me.points == 2450, "points " + me.points);
        g.place(0, Roulette.straight(0), 10); g.place(0, Roulette.split(0, 2), 10); g.place(0, Roulette.trio(3), 10); g.place(0, Roulette.firstFour(), 10);
        g.spin();
        check("Ball on 0 pays the zero bets: 360 + 180 + 120 + 90", me.lastBack == 750 && me.points == 2450 - 40 + 750, "back " + me.lastBack);
        g.place(0, Roulette.red(), 100); g.place(0, Roulette.odd(), 20); g.place(0, Roulette.dozen(1), 30); g.place(0, Roulette.column(2), 40);
        g.place(0, Roulette.corner(4), 10); g.place(0, Roulette.line(1), 10); g.place(0, Roulette.street(4), 10);
        int before = me.points + me.onTable();
        g.spin(); // 5: red, odd, dozen 1, column 2, corner 4-5-7-8? no: corner 4 = 4,5,7,8 yes, line 1-6 yes, street 4-6 yes
        int want = 200 + 40 + 90 + 120 + 90 + 60 + 120;
        check("Ball on 5 pays red, odd, dozen, column, corner, line and street together", me.lastBack == want && me.points == before - 220 + want, "back " + me.lastBack + " want " + want);
        g.place(0, Roulette.black(), 100);
        g.spin(); // 12 is red
        check("12 is red: a bet on black loses", me.lastBack == 0 && Roulette.red(12), "");

        // ---- putting chips down ----
        Roulette t = Roulette.fixed(3);
        Roulette.Seat a = t.sit("A", true, 100);
        boolean big = t.place(0, Roulette.red(), 110), odd = t.place(0, Roulette.red(), 15), none = t.place(0, null, 10);
        check("No bet bigger than your points, only steps of 10, only real spots", !big && !odd && !none && a.points == 100, "");
        t.place(0, Roulette.red(), 30); t.place(0, Roulette.straight(7), 20);
        t.undo(0);
        check("Undo takes the last chips back", a.points == 70 && a.onTable() == 30 && a.on("red") == 30 && a.on("7") == 0, "points " + a.points);
        t.place(0, Roulette.red(), 20);
        check("Chips on the same spot add up", a.on("red") == 50, "");
        t.clear(0);
        check("Clear gives every chip back", a.points == 100 && a.bets.isEmpty(), "points " + a.points);

        // ---- several players on one spin ----
        Roulette m = Roulette.fixed(26);
        Roulette.Seat p0 = m.sit("You", true, 500), p1 = m.sit("Rafa", false, 500);
        m.place(0, Roulette.black(), 100); m.place(1, Roulette.red(), 100);
        m.spin();
        check("Two players, one spin: 26 black pays one and not the other", p0.points == 600 && p1.points == 400, p0.points + " / " + p1.points);

        // ---- the same seed gives the same numbers ----
        Roulette s1 = new Roulette(42L), s2 = new Roulette(42L);
        boolean same = true; for (int i = 0; i < 200; i++) if (s1.spin() != s2.spin()) same = false;
        check("Same seed, same numbers (a spin can be played again from the record)", same, "");

        // ---- a long run: every pocket comes up about as often, and points add up ----
        int n = 370_000;
        Roulette r = new Roulette(20261123L);
        Roulette.Seat lr = r.sit("Long run", true, 0);
        int[] count = new int[37];
        long staked = 0, backSum = 0; boolean kept = true;
        for (int i = 0; i < n; i++) {
            lr.points += 20;
            r.place(0, Roulette.red(), 10); r.place(0, Roulette.straight(i % 37), 10);
            int had = lr.points + lr.onTable();
            int x = r.spin(); count[x]++;
            staked += 10; backSum += Roulette.red(x) ? 20 : 0; // the red bet alone: luck is small on even money
            if (lr.points != had - 20 + lr.lastBack) kept = false;
            if (r.record().size() > 1000) r.record().clear();
        }
        double chi = 0, e = n / 37.0; for (int c : count) chi += (c - e) * (c - e) / e;
        // 36 degrees of freedom: 99.9% of fair wheels stay under 67.98
        check("370,000 spins: every pocket comes up about 1 in 37 (fairness test)", chi < 67.98, String.format(java.util.Locale.US, "chi-square %.1f (fair < 68)", chi));
        double houseEdge = 100.0 * (staked - backSum) / staked;
        check("370,000 spins betting red: house keeps about 2.70%", Math.abs(houseEdge - 2.70) < 0.6, String.format(java.util.Locale.US, "%.2f%%", houseEdge));
        check("No point appears or vanishes: points after = before - bets + what came back, every spin", kept, "");
        return results;
    }

    /** A sample record: 12 spins with a few bets, as the app's diary writes them. */
    static List<String> play(long seed) {
        Roulette g = new Roulette(seed);
        g.sit("You", true, 1000);
        int[] nums = {17, 0, 32, 5};
        for (int i = 0; i < 12; i++) {
            g.place(0, Roulette.red(), 50);
            g.place(0, Roulette.straight(nums[i % nums.length]), 10);
            if (i % 3 == 0) g.place(0, Roulette.dozen(2), 20);
            g.spin();
        }
        return g.record();
    }

    public static void main(String[] args) throws IOException {
        List<Tests.Result> res = new RouletteTests().run();
        int ok = 0;
        for (Tests.Result r : res) { System.out.println((r.ok ? "PASS " : "FAIL ") + r.name + (r.detail.isEmpty() ? "" : "  [" + r.detail + "]")); if (r.ok) ok++; }
        System.out.println(ok + " of " + res.size() + " Roulette checks pass");
        if (args.length > 0) try (FileWriter w = new FileWriter(args[0])) { for (String l : play(99)) w.write(l + "\n"); }
        if (ok != res.size()) System.exit(1);
    }
}
