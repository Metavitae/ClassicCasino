package com.metavitae.classiccasino.engine;

import java.util.List;
import java.util.Random;

/**
 * The chess player on the other side when you play alone. Looks a few moves ahead (alpha-beta, with every capture
 * followed to the end so it does not walk into a simple trade), and values pieces and good squares.
 * RELAXED looks 2 moves ahead and sometimes picks a slightly worse move, like a friendly bar player;
 * SHARP looks 3 ahead and plays its best. Runs in well under a second on the POCO.
 */
public final class ChessBot {
    public enum Level { RELAXED, SHARP }
    private ChessBot() {}

    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};
    // good squares, from white's side (index 0 = a1); black reads them mirrored
    private static final int[] PAWN = {
         0,  0,  0,  0,  0,  0,  0,  0,
         5, 10, 10,-20,-20, 10, 10,  5,
         5, -5,-10,  0,  0,-10, -5,  5,
         0,  0,  0, 20, 20,  0,  0,  0,
         5,  5, 10, 25, 25, 10,  5,  5,
        10, 10, 20, 30, 30, 20, 10, 10,
        50, 50, 50, 50, 50, 50, 50, 50,
         0,  0,  0,  0,  0,  0,  0,  0};
    private static final int[] KNIGHT = {
        -50,-40,-30,-30,-30,-30,-40,-50,
        -40,-20,  0,  5,  5,  0,-20,-40,
        -30,  5, 10, 15, 15, 10,  5,-30,
        -30,  0, 15, 20, 20, 15,  0,-30,
        -30,  5, 15, 20, 20, 15,  5,-30,
        -30,  0, 10, 15, 15, 10,  0,-30,
        -40,-20,  0,  0,  0,  0,-20,-40,
        -50,-40,-30,-30,-30,-30,-40,-50};
    private static final int[] BISHOP = {
        -20,-10,-10,-10,-10,-10,-10,-20,
        -10,  5,  0,  0,  0,  0,  5,-10,
        -10, 10, 10, 10, 10, 10, 10,-10,
        -10,  0, 10, 10, 10, 10,  0,-10,
        -10,  5,  5, 10, 10,  5,  5,-10,
        -10,  0,  5, 10, 10,  5,  0,-10,
        -10,  0,  0,  0,  0,  0,  0,-10,
        -20,-10,-10,-10,-10,-10,-10,-20};
    private static final int[] KING = {
         20, 30, 10,  0,  0, 10, 30, 20,
         20, 20,  0,  0,  0,  0, 20, 20,
        -10,-20,-20,-20,-20,-20,-20,-10,
        -20,-30,-30,-40,-40,-30,-30,-20,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30,
        -30,-40,-40,-50,-50,-40,-40,-30};

    /** the score from the side to move's view */
    static int eval(Chess g) {
        int s = 0;
        for (int i = 0; i < 64; i++) {
            int pc = g.board[i]; if (pc == 0) continue;
            int t = Math.abs(pc), col = pc > 0 ? 1 : -1;
            int sq = col == 1 ? i : (7 - Chess.rank(i)) * 8 + Chess.file(i);
            int v = VALUE[t] + (t == Chess.P ? PAWN[sq] : t == Chess.N ? KNIGHT[sq] : t == Chess.B ? BISHOP[sq] : t == Chess.K ? KING[sq] : t == Chess.R && Chess.rank(sq) == 6 ? 20 : 0);
            s += col * v;
        }
        return s * g.side();
    }

    private static final int MATE = 100_000;
    private static int nodes;

    public static int pick(Chess g, Level level, Random rnd) {
        List<Integer> ms = g.moves();
        if (ms.isEmpty()) return -1;
        int depth = level == Level.SHARP ? 3 : 2;
        nodes = 0;
        order(g, ms);
        int best = ms.get(0), bestScore = -MATE * 2;
        int[] scores = new int[ms.size()];
        for (int i = 0; i < ms.size(); i++) {
            int m = ms.get(i);
            Chess.Probe p = g.probe(m);
            int sc = -search(g, depth - 1, -MATE * 2, MATE * 2, 1);
            p.undo();
            scores[i] = sc;
            if (sc > bestScore) { bestScore = sc; best = m; }
        }
        if (level == Level.RELAXED && rnd != null) {
            // a friendly player: any move within 40 points of the best, picked at random (never a blunder of a piece)
            int n = 0; for (int sc : scores) if (sc >= bestScore - 40) n++;
            int k = rnd.nextInt(n);
            for (int i = 0; i < ms.size(); i++) if (scores[i] >= bestScore - 40 && k-- == 0) return ms.get(i);
        }
        return best;
    }

    private static int search(Chess g, int depth, int alpha, int beta, int ply) {
        nodes++;
        if (depth <= 0) return quiet(g, alpha, beta, 0);
        List<Integer> ms = g.moves();
        if (ms.isEmpty()) return g.sideInCheck() ? -MATE + ply : 0;
        order(g, ms);
        for (int m : ms) {
            Chess.Probe p = g.probe(m);
            int sc = -search(g, depth - 1, -beta, -alpha, ply + 1);
            p.undo();
            if (sc >= beta) return beta;
            if (sc > alpha) alpha = sc;
        }
        return alpha;
    }

    /** follow the captures to the end, so the bot never stops thinking in the middle of a trade */
    private static int quiet(Chess g, int alpha, int beta, int qd) {
        int stand = eval(g);
        if (stand >= beta) return beta;
        if (stand > alpha) alpha = stand;
        if (qd > 6) return alpha;
        List<Integer> ms = g.moves();
        order(g, ms);
        for (int m : ms) {
            if (g.board[Chess.to(m)] == 0 && Chess.promo(m) == 0) continue;
            Chess.Probe p = g.probe(m);
            int sc = -quiet(g, -beta, -alpha, qd + 1);
            p.undo();
            if (sc >= beta) return beta;
            if (sc > alpha) alpha = sc;
        }
        return alpha;
    }

    /** biggest captures by the smallest pieces first: the search cuts off sooner */
    private static void order(Chess g, List<Integer> ms) {
        ms.sort((a, b) -> Integer.compare(gain(g, b), gain(g, a)));
    }
    private static int gain(Chess g, int m) {
        int v = Math.abs(g.board[Chess.to(m)]); int me = Math.abs(g.board[Chess.from(m)]);
        return (v == 0 ? 0 : VALUE[v] * 10 - VALUE[me]) + (Chess.promo(m) == Chess.Q ? 8000 : 0);
    }
}
