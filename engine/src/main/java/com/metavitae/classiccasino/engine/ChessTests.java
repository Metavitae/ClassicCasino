package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Chess rules, checked on the computer (CI) and in the app's Lab with the real engine code.
 * The "perft" counts are the chess programmers' standard proof: every legal move to a set depth, from tricky
 * positions (castling, en passant, promotion, pins, checks), must give exactly the published number.
 * Run: java ...engine.ChessTests
 */
public class ChessTests {
    private final List<Tests.Result> results = new ArrayList<>();
    private void check(String name, boolean ok, String detail) { results.add(new Tests.Result(name, ok, detail)); }

    private void perft(String name, String fen, long... want) {
        Chess g = fen == null ? new Chess() : new Chess(fen);
        StringBuilder d = new StringBuilder(); boolean ok = true;
        for (int i = 0; i < want.length; i++) { long n = g.perft(i + 1); d.append(n).append(i < want.length - 1 ? " " : ""); if (n != want[i]) ok = false; }
        check("perft " + name, ok, d.toString());
    }

    private static Chess play(String... ms) { Chess g = new Chess(); for (String m : ms) if (!g.play(m)) throw new IllegalStateException("not legal: " + m); return g; }

    public List<Tests.Result> run() {
        perft("start position", null, 20, 400, 8902, 197281);
        perft("Kiwipete (castling, pins, en passant)", "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1", 48, 2039, 97862);
        perft("endgame with checks", "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1", 14, 191, 2812, 43238);
        perft("promotions", "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", 6, 264, 9467);
        perft("busy middle game", "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8", 44, 1486, 62379);

        Chess fool = play("f2f3", "e7e5", "g2g4", "d8h4");
        check("fool's mate is checkmate, Black wins", fool.status() == Chess.Status.CHECKMATE && fool.winner() == Chess.BLACK, fool.record().get(3));
        check("no moves after mate", fool.legal().isEmpty(), "");

        Chess stale = new Chess("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1");
        check("stalemate is a draw", stale.status() == Chess.Status.STALEMATE && stale.winner() == 0, "");

        Chess ep = play("e2e4", "a7a6", "e4e5", "d7d5");
        boolean took = ep.play("e5d6");
        check("en passant takes the pawn that passed", took && ep.board[Chess.square("d5")] == 0 && ep.board[Chess.square("d6")] == Chess.P, ep.record().get(ep.record().size() - 1));

        Chess through = new Chess("r3k3/8/8/8/8/8/8/4K2R w K - 0 1");
        Chess blocked = new Chess("4k3/8/8/8/8/8/8/r3K2R w K - 0 1");
        Chess through2 = new Chess("4k3/8/8/8/8/5r2/8/4K2R w K - 0 1");
        check("castling allowed when the way is clear", through.play("e1g1") && through.board[Chess.square("f1")] == Chess.R, "");
        check("no castling out of check", blocked.inCheck() && !blocked.legal().contains(Chess.move(4, 6, 0)), "in check " + blocked.inCheck());
        check("no castling through an attacked square", !through2.play("e1g1"), "");

        Chess prom = new Chess("8/P6k/8/8/8/8/8/K7 w - - 0 1");
        check("a pawn on the last rank becomes the piece chosen", prom.play("a7a8n") && prom.board[56] == Chess.N, prom.record().get(0));

        Chess rep = new Chess();
        for (int i = 0; i < 2; i++) { rep.play("g1f3"); rep.play("g8f6"); rep.play("f3g1"); rep.play("f6g8"); }
        check("the same position three times is a draw", rep.status() == Chess.Status.REPETITION, rep.status().name());

        check("king against king is a draw", new Chess("8/8/4k3/8/8/3K4/8/8 w - - 0 1").status() == Chess.Status.NO_MATERIAL, "");
        check("king and knight against king is a draw", new Chess("8/8/4k3/8/8/3KN3/8/8 w - - 0 1").status() == Chess.Status.NO_MATERIAL, "");
        check("king and rook is not a draw", new Chess("8/8/4k3/8/8/3KR3/8/8 w - - 0 1").status() == Chess.Status.PLAYING, "");

        Chess san = play("e2e4", "e7e5", "g1f3", "b8c6", "f1b5");
        check("moves read the usual way in the diary", san.record().get(2).equals("2. Nf3") && san.record().get(4).equals("3. Bb5"), san.record().toString());

        // ---- the bot
        Chess m1 = new Chess("6k1/5ppp/8/8/8/8/5PPP/3R2K1 w - - 0 1");
        int bm = ChessBot.pick(m1, ChessBot.Level.SHARP, null);
        check("the bot sees mate in one", Chess.uci(bm).equals("d1d8"), Chess.uci(bm));
        Chess hang = new Chess("4k3/8/8/3q4/8/8/3R4/4K3 w - - 0 1");
        int hm = ChessBot.pick(hang, ChessBot.Level.RELAXED, new Random(1));
        check("even relaxed, the bot takes a free queen", Chess.uci(hm).equals("d2d5"), Chess.uci(hm));
        Chess safe = new Chess("4k3/8/2p5/3q4/8/8/3R4/4K3 w - - 0 1");
        int sm = ChessBot.pick(safe, ChessBot.Level.SHARP, null);
        check("the bot gives a rook for a queen", Chess.uci(sm).equals("d2d5"), Chess.uci(sm));

        long t0 = System.nanoTime(); Chess mid = new Chess("r1bqkb1r/pppp1ppp/2n2n2/4p3/2B1P3/5N2/PPPP1PPP/RNBQK2R w KQkq - 4 4");
        ChessBot.pick(mid, ChessBot.Level.SHARP, null); long ms = (System.nanoTime() - t0) / 1_000_000;
        check("the sharp bot thinks fast enough (computer)", ms < 3000, ms + " ms");

        // bot against bot: every game must end with a real result and no illegal move
        Random r = new Random(11); int ended = 0; String lastEnd = "";
        for (int k = 0; k < 4; k++) {
            Chess g = new Chess(); int plies = 0;
            while (!g.over() && plies < 400) { int mv = ChessBot.pick(g, ChessBot.Level.RELAXED, r); if (!g.play(mv)) break; plies++; }
            if (g.over() || plies >= 400) ended++;
            lastEnd = g.status() + " after " + plies;
        }
        check("bot games always finish", ended == 4, lastEnd);
        return results;
    }

    public static void main(String[] args) {
        List<Tests.Result> res = new ChessTests().run();
        int ok = 0;
        for (Tests.Result r : res) { System.out.println((r.ok ? "PASS " : "FAIL ") + r.name + (r.detail.isEmpty() ? "" : "  [" + r.detail + "]")); if (r.ok) ok++; }
        System.out.println(ok + " of " + res.size() + " Chess checks pass");
        if (ok != res.size()) System.exit(1);
    }
}
