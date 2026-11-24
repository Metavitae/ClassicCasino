package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Domino rules, checked on the computer (CI) and in the app's Lab. Run: java ...engine.DominoTests */
public class DominoTests {
    private final List<Tests.Result> results = new ArrayList<>();
    private void check(String name, boolean ok, String detail) { results.add(new Tests.Result(name, ok, detail)); }

    public List<Tests.Result> run() {
        Set<String> all = new HashSet<>(); for (int t = 0; t < Domino.TILES; t++) all.add(Domino.name(t));
        check("28 different tiles, 0-0 to 6-6, 168 pips in all", all.size() == 28 && all.contains("0-0") && all.contains("6-6") && sumPips() == 168, sumPips() + " pips");

        Domino four = new Domino(1, 100, "A", "B", "C", "D");
        boolean seven = true; for (List<Integer> h : four.hands) if (h.size() != 7) seven = false;
        check("4 players: 7 tiles each, no boneyard", seven && four.boneyard.isEmpty(), "");
        Domino two = new Domino(2, 100, "A", "B");
        check("2 players: 7 each and 14 in the boneyard", two.hands.get(0).size() == 7 && two.boneyard.size() == 14, "");
        int six = Domino.tile(6, 6); int holder = -1; for (int p = 0; p < 4; p++) if (four.hands.get(p).contains(six)) holder = p;
        check("the 6-6 leads the first hand", four.turn() == holder && four.playable().size() == 1 && four.playable().get(0) == six, four.record().get(0));

        four.play(six, false);
        int bad = -1; for (int t : four.hands.get(four.turn())) if (Domino.lo(t) != 6 && Domino.hi(t) != 6) { bad = t; break; }
        check("a tile that doesn't match is refused", bad < 0 || !four.play(bad, true), bad < 0 ? "(no wrong tile in hand)" : Domino.name(bad));
        int good = -1; for (int t : four.hands.get(four.turn())) if (Domino.lo(t) == 6 || Domino.hi(t) == 6) { good = t; break; }
        if (good >= 0) { four.play(good, true); check("a matching tile goes on, the open end changes", four.leftEnd() == (Domino.lo(good) == 6 ? Domino.hi(good) : Domino.lo(good)) && four.rightEnd() == 6, four.record().get(four.record().size() - 1)); }

        // the house's players finish every match, with only legal moves
        Random r = new Random(4); int done = 0; int handsPlayed = 0; String last = "";
        for (int k = 0; k < 40; k++) {
            int n = 2 + k % 3;
            String[] names = new String[n]; for (int i = 0; i < n; i++) names[i] = "P" + i;
            Domino g = new Domino(700 + k, 100, names); int guard = 0;
            while (g.phase() != Domino.Phase.MATCH_OVER && guard++ < 5000) {
                if (g.phase() == Domino.Phase.HAND_OVER) { g.nextHand(); handsPlayed++; continue; }
                String did = DominoBot.act(g, k % 2 == 0 ? DominoBot.Level.SHARP : DominoBot.Level.RELAXED, r);
                if (did.equals("none")) { guard = 99999; break; }
                // tiles are never lost or doubled
                int count = g.boneyard.size(); for (List<Integer> h : g.hands) count += h.size(); count += g.line.size();
                if (count != 28) { guard = 99999; last = "tiles lost: " + count; break; }
            }
            if (g.phase() == Domino.Phase.MATCH_OVER) done++;
            if (last.isEmpty() || !last.startsWith("tiles")) last = g.record().get(g.record().size() - 1);
        }
        check("40 matches (2, 3 and 4 players) all finish, no tile ever lost", done == 40, done + " · " + handsPlayed + " hands · " + last);

        // a blocked hand: the lowest hand takes the others' pips
        Domino b = new Domino(9, 100, "A", "B");
        b.hands.get(0).clear(); b.hands.get(1).clear(); b.boneyard.clear(); b.line.clear();
        b.hands.get(0).add(Domino.tile(0, 1)); b.hands.get(1).add(Domino.tile(5, 5)); b.hands.get(1).add(Domino.tile(4, 6));
        b.line.add(new Domino.Placed(Domino.tile(3, 3), 3, 3, false));
        setTurn(b, 0); b.pass(); b.pass();
        check("blocked: the lowest hand wins the others' pips", b.handWinner() == 0 && b.handPoints() == 20 && b.score[0] == 20, b.record().get(b.record().size() - 1));
        return results;
    }
    private static int sumPips() { int s = 0; for (int t = 0; t < Domino.TILES; t++) s += Domino.pips(t); return s; }
    private static void setTurn(Domino g, int t) { try { java.lang.reflect.Field f = Domino.class.getDeclaredField("turn"); f.setAccessible(true); f.setInt(g, t);
        f = Domino.class.getDeclaredField("hand"); f.setAccessible(true); f.setInt(g, 2); } catch (Exception e) { throw new RuntimeException(e); } }

    public static void main(String[] args) {
        List<Tests.Result> res = new DominoTests().run();
        int ok = 0;
        for (Tests.Result r : res) { System.out.println((r.ok ? "PASS " : "FAIL ") + r.name + (r.detail.isEmpty() ? "" : "  [" + r.detail + "]")); if (r.ok) ok++; }
        System.out.println(ok + " of " + res.size() + " Domino checks pass");
        if (ok != res.size()) System.exit(1);
    }
}
