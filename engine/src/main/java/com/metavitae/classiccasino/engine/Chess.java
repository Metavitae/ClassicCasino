package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Chess (founder, Nov 23: "Chess, Backgammon and Domino" inside Classic Casino, in real 3D). Plain Java, no phone
 * code: the app, the computer checks (ChessTests, including the standard "perft" move counts) and the phones-together
 * link all drive this class.
 *
 * Squares: 0 = a1 ... 7 = h1, 8 = a2 ... 63 = h8 (white starts on ranks 1-2). Pieces: + white, - black,
 * 1 pawn, 2 knight, 3 bishop, 4 rook, 5 queen, 6 king. A move is an int: from | to << 6 | promotion << 12.
 * Every rule: castling (not out of, through or into check), en passant, promotion (any piece), check, mate, stalemate,
 * the 50-move rule, threefold repetition and too little material to mate.
 */
public class Chess {
    public static final int P = 1, N = 2, B = 3, R = 4, Q = 5, K = 6;
    public static final int WHITE = 1, BLACK = -1;
    public enum Status { PLAYING, CHECKMATE, STALEMATE, FIFTY_MOVES, REPETITION, NO_MATERIAL, RESIGNED }

    public final int[] board = new int[64];
    private int side = WHITE;
    /** 1 white short, 2 white long, 4 black short, 8 black long */
    private int castle = 15;
    private int ep = -1;
    private int halfmoves = 0, fullmove = 1;
    private Status status = Status.PLAYING;
    private int winner = 0;
    private final List<String> record = new ArrayList<>();
    private final List<Integer> played = new ArrayList<>();
    private final Map<String, Integer> seen = new HashMap<>();

    public Chess() { this("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"); }

    /** A position written the usual way (FEN), for checks and puzzles. */
    public Chess(String fen) {
        String[] f = fen.trim().split("\\s+");
        int r = 7, c = 0;
        for (char ch : f[0].toCharArray()) {
            if (ch == '/') { r--; c = 0; }
            else if (Character.isDigit(ch)) c += ch - '0';
            else { board[r * 8 + c] = pieceOf(ch); c++; }
        }
        side = f.length > 1 && f[1].equals("b") ? BLACK : WHITE;
        castle = 0;
        if (f.length > 2) for (char ch : f[2].toCharArray()) castle |= ch == 'K' ? 1 : ch == 'Q' ? 2 : ch == 'k' ? 4 : ch == 'q' ? 8 : 0;
        ep = f.length > 3 && !f[3].equals("-") ? square(f[3]) : -1;
        halfmoves = f.length > 4 ? Integer.parseInt(f[4]) : 0;
        fullmove = f.length > 5 ? Integer.parseInt(f[5]) : 1;
        seen.put(key(), 1);
        updateStatus();
    }

    // ------------------------------------------------------------------ reading
    public int side() { return side; }
    public Status status() { return status; }
    /** WHITE, BLACK, or 0 for a draw / still playing */
    public int winner() { return winner; }
    public int ep() { return ep; }
    public int castling() { return castle; }
    public List<String> record() { return Collections.unmodifiableList(record); }
    public List<Integer> played() { return Collections.unmodifiableList(played); }
    public int lastMove() { return played.isEmpty() ? -1 : played.get(played.size() - 1); }
    public boolean over() { return status != Status.PLAYING; }
    public boolean inCheck() { return attacked(king(side), -side); }
    public int moveNumber() { return fullmove; }

    public static int from(int m) { return m & 63; }
    public static int to(int m) { return (m >> 6) & 63; }
    public static int promo(int m) { return (m >> 12) & 7; }
    public static int move(int from, int to, int promo) { return from | to << 6 | promo << 12; }
    public static int file(int sq) { return sq & 7; }
    public static int rank(int sq) { return sq >> 3; }
    public static String sq(int s) { return "" + (char) ('a' + file(s)) + (char) ('1' + rank(s)); }
    public static int square(String s) { return (s.charAt(1) - '1') * 8 + (s.charAt(0) - 'a'); }
    public static String uci(int m) { return sq(from(m)) + sq(to(m)) + (promo(m) == 0 ? "" : String.valueOf("..nbrq".charAt(promo(m)))); }

    private static int pieceOf(char ch) {
        int t = "pnbrqk".indexOf(Character.toLowerCase(ch)) + 1;
        return Character.isUpperCase(ch) ? t : -t;
    }

    // ------------------------------------------------------------------ moves
    private static final int[] KN = {17, 15, 10, 6, -17, -15, -10, -6};
    private static final int[] KG = {9, 8, 7, 1, -9, -8, -7, -1};
    private static final int[][] KN_D = {{1, 2}, {-1, 2}, {2, 1}, {-2, 1}, {1, -2}, {-1, -2}, {2, -1}, {-2, -1}};
    private static final int[][] KG_D = {{1, 1}, {0, 1}, {-1, 1}, {1, 0}, {-1, 0}, {1, -1}, {0, -1}, {-1, -1}};
    private static final int[][] DIAG = {{1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
    private static final int[][] LINE = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private int king(int s) { for (int i = 0; i < 64; i++) if (board[i] == K * s) return i; return -1; }

    /** Is square sq attacked by side `by`? */
    public boolean attacked(int sq, int by) {
        if (sq < 0) return false;
        int f = file(sq), r = rank(sq);
        // pawns
        int pr = r - by; // a white pawn attacks upward, so it stands one rank below
        if (pr >= 0 && pr < 8) for (int df = -1; df <= 1; df += 2) { int pf = f + df; if (pf >= 0 && pf < 8 && board[pr * 8 + pf] == P * by) return true; }
        for (int[] d : KN_D) { int nf = f + d[0], nr = r + d[1]; if (nf >= 0 && nf < 8 && nr >= 0 && nr < 8 && board[nr * 8 + nf] == N * by) return true; }
        for (int[] d : KG_D) { int nf = f + d[0], nr = r + d[1]; if (nf >= 0 && nf < 8 && nr >= 0 && nr < 8 && board[nr * 8 + nf] == K * by) return true; }
        for (int[] d : DIAG) if (ray(f, r, d, by, B)) return true;
        for (int[] d : LINE) if (ray(f, r, d, by, R)) return true;
        return false;
    }
    private boolean ray(int f, int r, int[] d, int by, int slider) {
        int nf = f + d[0], nr = r + d[1];
        while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
            int pc = board[nr * 8 + nf];
            if (pc != 0) return pc == slider * by || pc == Q * by;
            nf += d[0]; nr += d[1];
        }
        return false;
    }

    /** every move the side to move may make (none once the game is over) */
    public List<Integer> legal() {
        List<Integer> out = new ArrayList<>();
        if (status != Status.PLAYING) return out;
        for (int m : pseudo()) if (safe(m)) out.add(m);
        return out;
    }
    /** the legal moves from one square (for the screen: tap a piece, see where it can go) */
    public List<Integer> legalFrom(int sq) { List<Integer> o = new ArrayList<>(); for (int m : legal()) if (from(m) == sq) o.add(m); return o; }

    private List<Integer> pseudo() {
        List<Integer> out = new ArrayList<>(48);
        int s = side;
        for (int i = 0; i < 64; i++) {
            int pc = board[i]; if (pc * s <= 0) continue;
            int t = Math.abs(pc), f = file(i), r = rank(i);
            switch (t) {
                case P: {
                    int fwd = r + s, last = s == WHITE ? 7 : 0, start = s == WHITE ? 1 : 6;
                    if (fwd < 0 || fwd > 7) break;
                    int one = fwd * 8 + f;
                    if (board[one] == 0) {
                        addPawn(out, i, one, fwd == last);
                        int two = (r + 2 * s) * 8 + f;
                        if (r == start && board[two] == 0) out.add(move(i, two, 0));
                    }
                    for (int df = -1; df <= 1; df += 2) {
                        int nf = f + df; if (nf < 0 || nf > 7) continue;
                        int tg = fwd * 8 + nf;
                        if (board[tg] * s < 0 || tg == ep) addPawn(out, i, tg, fwd == last);
                    }
                    break;
                }
                case N: for (int[] d : KN_D) step(out, i, f + d[0], r + d[1]); break;
                case K: for (int[] d : KG_D) step(out, i, f + d[0], r + d[1]); castles(out, i); break;
                case B: for (int[] d : DIAG) slide(out, i, f, r, d); break;
                case R: for (int[] d : LINE) slide(out, i, f, r, d); break;
                case Q: for (int[] d : DIAG) slide(out, i, f, r, d); for (int[] d : LINE) slide(out, i, f, r, d); break;
            }
        }
        return out;
    }
    private void addPawn(List<Integer> out, int a, int b, boolean promote) {
        if (promote) for (int pr = Q; pr >= N; pr--) out.add(move(a, b, pr)); else out.add(move(a, b, 0));
    }
    private void step(List<Integer> out, int a, int nf, int nr) {
        if (nf < 0 || nf > 7 || nr < 0 || nr > 7) return;
        int b = nr * 8 + nf; if (board[b] * side <= 0) out.add(move(a, b, 0));
    }
    private void slide(List<Integer> out, int a, int f, int r, int[] d) {
        int nf = f + d[0], nr = r + d[1];
        while (nf >= 0 && nf < 8 && nr >= 0 && nr < 8) {
            int b = nr * 8 + nf;
            if (board[b] * side > 0) break;
            out.add(move(a, b, 0));
            if (board[b] != 0) break;
            nf += d[0]; nr += d[1];
        }
    }
    private void castles(List<Integer> out, int k) {
        int s = side, home = s == WHITE ? 4 : 60;
        if (k != home || attacked(k, -s)) return;
        int shortBit = s == WHITE ? 1 : 4, longBit = s == WHITE ? 2 : 8;
        if ((castle & shortBit) != 0 && board[home + 1] == 0 && board[home + 2] == 0 && board[home + 3] == R * s
            && !attacked(home + 1, -s) && !attacked(home + 2, -s)) out.add(move(k, home + 2, 0));
        if ((castle & longBit) != 0 && board[home - 1] == 0 && board[home - 2] == 0 && board[home - 3] == 0 && board[home - 4] == R * s
            && !attacked(home - 1, -s) && !attacked(home - 2, -s)) out.add(move(k, home - 2, 0));
    }

    /** would the mover's king be safe after m? */
    private boolean safe(int m) {
        Undo u = make(m);
        boolean ok = !attacked(king(-side), side);
        unmake(m, u);
        return ok;
    }

    private static final class Undo { int captured, capSq, castle, ep, half; }
    private Undo make(int m) {
        Undo u = new Undo(); u.castle = castle; u.ep = ep; u.half = halfmoves;
        int a = from(m), b = to(m), pc = board[a], t = Math.abs(pc);
        u.capSq = b; u.captured = board[b];
        if (t == P && b == ep && board[b] == 0) { u.capSq = b - 8 * side; u.captured = board[u.capSq]; board[u.capSq] = 0; }
        board[b] = promo(m) != 0 ? promo(m) * side : pc; board[a] = 0;
        if (t == K && Math.abs(b - a) == 2) { // the rook jumps over
            int rf = b > a ? a + 3 : a - 4, rt = b > a ? a + 1 : a - 1;
            board[rt] = board[rf]; board[rf] = 0;
        }
        ep = t == P && Math.abs(b - a) == 16 ? (a + b) / 2 : -1;
        if (t == K) castle &= side == WHITE ? ~3 : ~12;
        for (int sq : new int[]{a, b}) { if (sq == 0) castle &= ~2; if (sq == 7) castle &= ~1; if (sq == 56) castle &= ~8; if (sq == 63) castle &= ~4; }
        halfmoves = (t == P || u.captured != 0) ? 0 : halfmoves + 1;
        side = -side;
        return u;
    }
    private void unmake(int m, Undo u) {
        side = -side;
        int a = from(m), b = to(m), pc = board[b];
        board[a] = promo(m) != 0 ? P * side : pc; board[b] = 0;
        board[u.capSq] = u.captured;
        if (Math.abs(board[a]) == K && Math.abs(b - a) == 2) {
            int rf = b > a ? a + 3 : a - 4, rt = b > a ? a + 1 : a - 1;
            board[rf] = board[rt]; board[rt] = 0;
        }
        castle = u.castle; ep = u.ep; halfmoves = u.half;
    }

    // ------------------------------------------------------------------ playing
    /** Play a move written like "e2e4" or "e7e8q". False if it is not legal now. */
    public boolean play(String uci) {
        if (uci == null || uci.length() < 4 || uci.length() > 5) return false;
        for (int m : legal()) if (uci(m).equals(uci)) { apply(m); return true; }
        return false;
    }
    public boolean play(int m) { if (!legal().contains(m)) return false; apply(m); return true; }

    private void apply(int m) {
        String san = san(m);
        int mover = side;
        make(m);
        if (mover == BLACK) fullmove++;
        played.add(m);
        String k = key(); seen.put(k, seen.getOrDefault(k, 0) + 1);
        updateStatus();
        String end = status == Status.CHECKMATE ? "#" : inCheck() ? "+" : "";
        record.add((mover == WHITE ? (fullmove) + ". " : (fullmove - 1) + "... ") + san + end + statusWords());
    }
    /** a player gives up */
    public void resign(int who) {
        if (status != Status.PLAYING) return;
        status = Status.RESIGNED; winner = -who;
        record.add((who == WHITE ? "White" : "Black") + " resigns");
    }

    private String statusWords() {
        switch (status) {
            case CHECKMATE: return " · checkmate, " + (winner == WHITE ? "White" : "Black") + " wins";
            case STALEMATE: return " · stalemate, a draw";
            case FIFTY_MOVES: return " · 50 moves with no capture or pawn move, a draw";
            case REPETITION: return " · the same position three times, a draw";
            case NO_MATERIAL: return " · nobody can mate, a draw";
            default: return "";
        }
    }

    private void updateStatus() {
        if (status == Status.RESIGNED) return;
        boolean any = false;
        for (int m : pseudo()) if (safe(m)) { any = true; break; }
        if (!any) { if (inCheck()) { status = Status.CHECKMATE; winner = -side; } else status = Status.STALEMATE; return; }
        if (halfmoves >= 100) { status = Status.FIFTY_MOVES; return; }
        if (seen.getOrDefault(key(), 0) >= 3) { status = Status.REPETITION; return; }
        if (noMaterial()) status = Status.NO_MATERIAL;
    }
    private boolean noMaterial() {
        int minors = 0; int bishopColour = -1; boolean mixed = false;
        for (int i = 0; i < 64; i++) {
            int t = Math.abs(board[i]);
            if (t == P || t == R || t == Q) return false;
            if (t == N || t == B) { minors++; if (t == B) { int c = (file(i) + rank(i)) & 1; if (bishopColour >= 0 && bishopColour != c) mixed = true; bishopColour = c; } }
        }
        if (minors <= 1) return true;
        // only bishops, all on the same colour
        for (int i = 0; i < 64; i++) if (Math.abs(board[i]) == N) return false;
        return !mixed;
    }

    private String key() {
        StringBuilder b = new StringBuilder(80);
        for (int v : board) b.append((char) ('g' + v));
        b.append(side).append(castle).append(epUsable() ? ep : -1);
        return b.toString();
    }
    /** an en passant square only counts as part of the position when a pawn can really take there */
    private boolean epUsable() {
        if (ep < 0) return false;
        int r = rank(ep) - side, f = file(ep);
        for (int df = -1; df <= 1; df += 2) { int nf = f + df; if (nf >= 0 && nf < 8 && board[r * 8 + nf] == P * side) return true; }
        return false;
    }

    /** the usual short way to write a move (Nf3, exd5, O-O, e8=Q) for the diary */
    public String san(int m) {
        int a = from(m), b = to(m), t = Math.abs(board[a]);
        if (t == K && Math.abs(b - a) == 2) return b > a ? "O-O" : "O-O-O";
        boolean cap = board[b] != 0 || (t == P && b == ep);
        StringBuilder s = new StringBuilder();
        if (t == P) { if (cap) s.append((char) ('a' + file(a))); }
        else {
            s.append(" NBRQK".charAt(t - 1));
            boolean sameFile = false, sameRank = false, other = false;
            for (int o : legal()) if (o != m && to(o) == b && board[from(o)] == board[a]) { other = true; if (file(from(o)) == file(a)) sameFile = true; if (rank(from(o)) == rank(a)) sameRank = true; }
            if (other) { if (!sameFile) s.append((char) ('a' + file(a))); else if (!sameRank) s.append((char) ('1' + rank(a))); else s.append(sq(a)); }
        }
        if (cap) s.append('x');
        s.append(sq(b));
        if (promo(m) != 0) s.append('=').append(" NBRQK".charAt(promo(m) - 1));
        return s.toString();
    }

    // ------------------------------------------------------------------ checks
    /** how many positions after n moves (the standard way to prove move making is right) */
    public long perft(int n) {
        if (n == 0) return 1;
        long c = 0;
        for (int m : pseudo()) {
            if (!safe(m)) continue;
            if (n == 1) { c++; continue; }
            Undo u = make(m); c += perft(n - 1); unmake(m, u);
        }
        return c;
    }

    // ------------------------------------------------------------------ for the bot (fast, no record)
    /** a move made and taken back without touching the record (ChessBot's search) */
    public final class Probe {
        private final Undo u; private final int m;
        Probe(int m) { this.m = m; this.u = make(m); }
        public void undo() { unmake(m, u); }
    }
    public Probe probe(int m) { return new Probe(m); }
    /** legal moves ignoring the game's end (repetition, 50 moves): what the bot searches */
    public List<Integer> moves() { List<Integer> out = new ArrayList<>(); for (int m : pseudo()) if (safe(m)) out.add(m); return out; }
    public boolean sideInCheck() { return inCheck(); }
}
