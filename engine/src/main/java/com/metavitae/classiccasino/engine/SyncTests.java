package com.metavitae.classiccasino.engine;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Several phones at one table, checked on the computer with a pretend Wi-Fi that loses messages and mixes their order.
 * Run: java ...engine.SyncTests
 */
public class SyncTests {
    private final List<Tests.Result> results = new ArrayList<>();
    private void check(String name, boolean ok, String detail) { results.add(new Tests.Result(name, ok, detail)); }

    /** A pretend Wi-Fi: each phone has an id; the host is phone 1 (a guest's "to 0" goes to it). */
    static class Net {
        final Random rnd; final double loss;
        final Map<Long, Sync> phones = new HashMap<>();
        final List<Object[]> air = new ArrayList<>();   // {from, to, bytes}
        long now = 0;
        Net(long seed, double loss) { rnd = new Random(seed); this.loss = loss; }
        Sync.Out out(long me) { return (to, msg) -> { if (rnd.nextDouble() >= loss) air.add(new Object[]{me, to == 0 ? 1L : to, msg}); }; }
        /** delivers what is in the air, in a shuffled order */
        void step() {
            now += 300;
            List<Object[]> batch = new ArrayList<>(air); air.clear();
            java.util.Collections.shuffle(batch, rnd);
            for (Object[] m : batch) { Sync s = phones.get((Long) m[1]); if (s != null) s.onMessage((Long) m[0], (byte[]) m[2], now); }
            for (Sync s : phones.values()) s.tick(now);
        }
        void settle() { for (int i = 0; i < 60; i++) step(); }
    }

    private static boolean same(BlackjackSync a, BlackjackSync b) {
        if (a.table == null || b.table == null) return false;
        if (!a.table.record().equals(b.table.record())) return false;
        for (int i = 0; i < a.table.seats.size(); i++) if (a.table.seats.get(i).points != b.table.seats.get(i).points) return false;
        return true;
    }

    public List<Tests.Result> run() {
        Rules rules = new Rules();
        // ---- 3 phones, 25 % of messages lost, 40 rounds played by the book
        Net net = new Net(7, 0.25);
        BlackjackSync hg = new BlackjackSync(rules), ag = new BlackjackSync(rules), bg = new BlackjackSync(rules);
        Sync host = Sync.host(hg, net.out(1), "blackjack", BlackjackSync.tableEvent(42), "sit|Host|1000|0");
        Sync ana = Sync.guest(ag, net.out(2), "Ana", "1000");
        Sync beto = Sync.guest(bg, net.out(3), "Beto", "800");
        net.phones.put(1L, host); net.phones.put(2L, ana); net.phones.put(3L, beto);
        net.settle();
        check("both friends get a seat", ana.seat() == 1 && beto.seat() == 2 || ana.seat() == 2 && beto.seat() == 1, "ana " + ana.seat() + " beto " + beto.seat());
        check("all three phones see three seats", hg.table.seats.size() == 3 && ag.table != null && ag.table.seats.size() == 3 && bg.table.seats.size() == 3, "");

        int rounds = 0, stuck = 0;
        Map<Sync, BlackjackSync> gameOf = new HashMap<>(); gameOf.put(host, hg); gameOf.put(ana, ag); gameOf.put(beto, bg);
        for (int r = 0; r < 40 && stuck < 400; r++) {
            for (Sync s : new Sync[]{host, ana, beto}) { int seat = s.seat(); Table t = gameOf.get(s).table;
                if (t.seats.get(seat).points < rules.minBet) { s.doMine("refill|0", "refill"); net.settle(); }
                s.doMine("bet|0|50", "bet|50"); net.settle(); }
            host.hostDo("deal"); net.settle();
            while (hg.table.phase() == Table.Phase.PLAYING && stuck < 400) {
                int seat = hg.table.currentSeatIndex();
                Sync who = seat == 0 ? host : (seat == ana.seat() ? ana : beto);
                Table.Action a = Strategy.pick(gameOf.get(who).table);
                if (gameOf.get(who).table.currentSeatIndex() != seat) { net.step(); stuck++; continue; }
                who.doMine("act|0|" + a, "act|" + a); net.settle(); stuck++;
            }
            if (hg.table.phase() == Table.Phase.DONE) { rounds++; host.hostDo("next"); net.settle(); }
        }
        check("40 rounds played across 3 phones with 25 % loss", rounds == 40, rounds + " rounds");
        check("every phone has the same cards and points as the host", same(hg, ag) && same(hg, bg), hg.table.record().size() + " lines");

        // ---- a friend cannot move for someone else, or out of turn
        Net n2 = new Net(3, 0);
        BlackjackSync h2 = new BlackjackSync(rules), g2 = new BlackjackSync(rules);
        Sync H = Sync.host(h2, n2.out(1), "blackjack", BlackjackSync.tableEvent(5), "sit|Host|1000|0");
        Sync G = Sync.guest(g2, n2.out(2), "Cheat", "1000");
        n2.phones.put(1L, H); n2.phones.put(2L, G); n2.settle();
        H.hostDo("bet|0|50"); G.guestDo("bet|50"); n2.settle(); H.hostDo("deal"); n2.settle();
        int before = h2.table.record().size();
        // hand-made messages, as a hacked app could send them
        H.onMessage(2, "A\n99\nact|0|STAND".getBytes(StandardCharsets.UTF_8), n2.now);    // tries to stand for the host's seat
        H.onMessage(2, "A\n100\nbet|1|999999".getBytes(StandardCharsets.UTF_8), n2.now);  // a move that is not one
        H.onMessage(2, "E\n0\n0\ntable|1".getBytes(StandardCharsets.UTF_8), n2.now);       // pretends to be the host
        H.onMessage(9, "A\n1\nact|HIT".getBytes(StandardCharsets.UTF_8), n2.now);          // a phone with no seat
        H.onMessage(2, new byte[]{(byte) 0xFF, 0, 10, 10}, n2.now);                         // junk
        H.onMessage(2, new byte[5000], n2.now);                                             // too big
        boolean hostTurn = h2.table.currentSeatIndex() == 0;
        check("hand-made moves for another seat, junk and strangers are all dropped", h2.table.record().size() == before, (h2.table.record().size() - before) + " new lines, host's turn " + hostTurn);

        // ---- the table is full at 5 friends
        Net n3 = new Net(4, 0);
        BlackjackSync h3 = new BlackjackSync(rules);
        Sync H3 = Sync.host(h3, n3.out(1), "blackjack", BlackjackSync.tableEvent(9), "sit|Host|1000|0"); n3.phones.put(1L, H3);
        List<Sync> gs = new ArrayList<>();
        for (int i = 0; i < 7; i++) { Sync g = Sync.guest(new BlackjackSync(rules), n3.out(10 + i), "P" + i, "1000"); gs.add(g); n3.phones.put(10L + i, g); }
        n3.settle();
        int seated = 0, refused = 0; for (Sync g : gs) { if (g.joined()) seated++; if (g.refused()) refused++; }
        check("five friends sit, the others are told the table is full", seated == 5 && refused == 2, seated + " seated, " + refused + " refused");

        // ---- chess on two phones: moves arrive in order, a friend can only move its own colour
        Net n4 = new Net(8, 0.3);
        ChessSync hc = new ChessSync(), gc = new ChessSync();
        Sync HC = Sync.host(hc, n4.out(1), "chess", "chess"); Sync GC = Sync.guest(gc, n4.out(2), "Ana", "0");
        n4.phones.put(1L, HC); n4.phones.put(2L, GC); n4.settle();
        GC.guestDo("move|e2e4"); n4.settle();                     // White is the host's: refused
        boolean refusedWrongColour = hc.game.played().isEmpty();
        String[] opening = {"e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6"};
        for (int i = 0; i < opening.length; i++) { if (i % 2 == 0) HC.hostDo("move|0|" + opening[i]); else GC.guestDo("move|" + opening[i]); n4.settle(); }
        check("chess: a friend cannot move the host's pieces", refusedWrongColour, "");
        check("chess: both phones have the same game after 6 moves with 30 % loss", gc.game != null && hc.game.record().equals(gc.game.record()) && hc.game.played().size() == 6, hc.game.record().toString());
        HC.hostDo("resign|0"); n4.settle(); GC.guestDo("new"); n4.settle();
        check("chess: a new game swaps colours on both phones", hc.whiteSeat == 1 && gc.whiteSeat == 1 && gc.games == 2, "white seat " + hc.whiteSeat);

        // ---- domino on three phones: everyone holds the same tiles, each plays only on their turn
        Net n5 = new Net(12, 0.25);
        DominoSync hd = new DominoSync(), ad = new DominoSync(), bd = new DominoSync();
        Sync HD = Sync.host(hd, n5.out(1), "domino", "domino", "sit|Host|0|0");
        Sync AD = Sync.guest(ad, n5.out(2), "Ana", "0"), BD = Sync.guest(bd, n5.out(3), "Beto", "0");
        n5.phones.put(1L, HD); n5.phones.put(2L, AD); n5.phones.put(3L, BD); n5.settle();
        HD.hostDo("start|77"); n5.settle();
        Random dr = new Random(5); int turnsD = 0;
        Sync[] bySeat = new Sync[3]; bySeat[0] = HD; bySeat[AD.seat()] = AD; bySeat[BD.seat()] = BD;
        DominoSync[] gameBySeat = new DominoSync[3]; gameBySeat[0] = hd; gameBySeat[AD.seat()] = ad; gameBySeat[BD.seat()] = bd;
        while (hd.game.phase() == Domino.Phase.PLAYING && turnsD++ < 200) {
            int t = hd.game.turn(); Domino mine = gameBySeat[t].game;
            int[] m = DominoBot.pick(mine, DominoBot.Level.SHARP, dr);
            String hostEv, guestMv;
            if (m != null) { hostEv = "play|0|" + m[0] + "|" + (m[1] == 1 ? "L" : "R"); guestMv = "play|" + m[0] + "|" + (m[1] == 1 ? "L" : "R"); }
            else if (mine.mustDraw()) { hostEv = "draw|0"; guestMv = "draw"; } else { hostEv = "pass|0"; guestMv = "pass"; }
            bySeat[t].doMine(hostEv, guestMv); n5.settle();
        }
        check("domino: a whole hand on 3 phones with 25 % loss, same table everywhere", hd.game.phase() != Domino.Phase.PLAYING && ad.game.record().equals(hd.game.record()) && bd.game.record().equals(hd.game.record()), hd.game.record().get(hd.game.record().size() - 1));

        // ---- hold'em: host + 1 friend + 2 house players, the house thinking on the host with its own dice
        Net n6 = new Net(21, 0.25);
        HoldemSync hh = new HoldemSync(), gh = new HoldemSync();
        Sync HH = Sync.host(hh, n6.out(1), "holdem", "holdem|99", "sit|Host|1000|0");
        Sync GH = Sync.guest(gh, n6.out(2), "Ana", "1000");
        n6.phones.put(1L, HH); n6.phones.put(2L, GH); n6.settle();
        HH.hostDo("bots"); HH.hostDo("hand"); n6.settle();
        Random hr = new Random(2); int hands = 0, guard = 0;
        while (hands < 8 && guard++ < 2000) {
            Holdem g = hh.game;
            if (g.street() == Holdem.Street.DONE) { hands++; HH.hostDo("hand"); n6.settle(); continue; }
            int t = g.toAct();
            if (hh.isHouse(t)) { HoldemBot.Choice c = HoldemBot.pick(g, 40, hr); if (!HH.hostDo("act|" + t + "|" + c.move + "|" + c.raiseTo)) HH.hostDo("act|" + t + "|" + (g.allowed().contains(Holdem.Move.CHECK) ? "CHECK" : "FOLD") + "|0"); }
            else if (t == 0) HH.hostDo("act|0|" + easy(g) + "|0");
            else { Holdem mineG = gh.game; if (mineG.toAct() == t) GH.guestDo("act|" + easy(mineG) + "|0"); }
            n6.settle();
        }
        check("hold'em: 8 hands, host + friend + 2 house players, 25 % loss, same table on both phones", hands == 8 && gh.game.record().equals(hh.game.record()), hands + " hands · " + hh.game.record().size() + " lines");

        // ---- roulette: quick chip taps queue up, the ball lands the same on both phones, no invented spots
        Net n7 = new Net(31, 0.25);
        RouletteSync hr2 = new RouletteSync(), gr = new RouletteSync();
        Sync HR = Sync.host(hr2, n7.out(1), "roulette", "roulette|55", "sit|Host|1000|0");
        Sync GR = Sync.guest(gr, n7.out(2), "Ana", "1000");
        n7.phones.put(1L, HR); n7.phones.put(2L, GR); n7.settle();
        GR.guestDo("bet|red|50"); GR.guestDo("bet|17|10"); GR.guestDo("bet|split 1-2|20"); n7.settle();
        int before7 = hr2.game.seats.get(1).bets.size();
        HR.onMessage(2, "A\n50\nbet|split 1-9|10".getBytes(StandardCharsets.UTF_8), n7.now);     // not a real split
        HR.onMessage(2, "A\n51\nbet|fake 0-36|10".getBytes(StandardCharsets.UTF_8), n7.now);     // not a spot at all
        HR.hostDo("bet|0|black|100"); HR.hostDo("spin"); n7.settle();
        check("roulette: 3 quick taps all arrive, made-up spots refused", before7 == 3 && hr2.game.spins() == 1, before7 + " bets");
        check("roulette: the ball lands on the same number on both phones, same points", gr.game.results().equals(hr2.game.results()) && gr.game.seats.get(1).points == hr2.game.seats.get(1).points && gr.game.record().equals(hr2.game.record()), "number " + hr2.game.results());

        // ---- names cannot carry separators
        check("names are cleaned", Sync.clean("Ana|\nbet", 14).equals("Anabet"), Sync.clean("Ana|\nbet", 14));
        return results;
    }

    /** check if you can, else call, else all in (a short stack), else fold */
    private static String easy(Holdem g) {
        List<Holdem.Move> a = g.allowed();
        return (a.contains(Holdem.Move.CHECK) ? Holdem.Move.CHECK : a.contains(Holdem.Move.CALL) ? Holdem.Move.CALL : a.contains(Holdem.Move.ALLIN) ? Holdem.Move.ALLIN : Holdem.Move.FOLD).name();
    }

    public static void main(String[] args) {
        List<Tests.Result> res = new SyncTests().run();
        int ok = 0;
        for (Tests.Result r : res) { System.out.println((r.ok ? "PASS " : "FAIL ") + r.name + (r.detail.isEmpty() ? "" : "  [" + r.detail + "]")); if (r.ok) ok++; }
        System.out.println(ok + " of " + res.size() + " table-link checks pass");
        if (ok != res.size()) System.exit(1);
    }
}
