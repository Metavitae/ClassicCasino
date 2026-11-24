package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Domino, double-six, the way it is played at bar tables (founder, Nov 23), plain Java: the app, the computer checks
 * (DominoTests) and the phones-together link all drive this class. The shuffle comes from a seed, so every phone at a
 * table holds the same tiles.
 *
 * 2 to 4 players, 7 tiles each. The first hand is led by the highest double (the 6-6 if someone has it), later hands by
 * the last winner. A tile goes on either end of the line if it matches. With fewer than 4 players, whoever cannot play
 * draws from the boneyard until they can; when it is empty they pass. The hand ends when someone plays their last tile
 * (they score every pip left in the other hands) or when nobody can play (the lowest hand scores the others' pips;
 * a tie for lowest scores nothing). First to the target (100) wins the match.
 */
public class Domino {
    public enum Phase { PLAYING, HAND_OVER, MATCH_OVER }
    public static final int TILES = 28;
    /** tile number -> its two halves (low, high) */
    public static int lo(int t) { return LO[t]; }
    public static int hi(int t) { return HI[t]; }
    public static int pips(int t) { return LO[t] + HI[t]; }
    public static boolean dbl(int t) { return LO[t] == HI[t]; }
    public static int tile(int a, int b) { int l = Math.min(a, b), h = Math.max(a, b); for (int t = 0; t < TILES; t++) if (LO[t] == l && HI[t] == h) return t; return -1; }
    public static String name(int t) { return LO[t] + "-" + HI[t]; }
    private static final int[] LO = new int[TILES], HI = new int[TILES];
    static { int k = 0; for (int a = 0; a <= 6; a++) for (int b = a; b <= 6; b++) { LO[k] = a; HI[k] = b; k++; } }

    /** one tile on the table: which tile, the number facing left and right along the line, which end it went on */
    public static class Placed { public final int tile, left, right; public final boolean onLeft; public Placed(int t, int l, int r, boolean onLeft) { tile = t; left = l; right = r; this.onLeft = onLeft; } }

    public final List<String> names = new ArrayList<>();
    public final List<List<Integer>> hands = new ArrayList<>();
    public final int[] score;
    public final List<Integer> boneyard = new ArrayList<>();
    /** the line, left to right */
    public final List<Placed> line = new ArrayList<>();
    /** the order tiles were played in this hand (for the screen's glides) */
    public final List<Placed> playedOrder = new ArrayList<>();
    public final int target;
    private final Random rnd;
    private int turn, passes, hand = 0, lastWinner = -1, handWinner = -1, handPoints = 0;
    private Phase phase = Phase.PLAYING;
    private final List<String> record = new ArrayList<>();

    public Domino(long seed, int target, String... players) {
        if (players.length < 2 || players.length > 4) throw new IllegalArgumentException("2 to 4 players");
        rnd = new Random(seed); this.target = target;
        Collections.addAll(names, players);
        score = new int[players.length];
        deal();
    }

    // ------------------------------------------------------------------ reading
    public int players() { return names.size(); }
    public int turn() { return turn; }
    public Phase phase() { return phase; }
    public int handNo() { return hand; }
    public int handWinner() { return handWinner; }
    public int handPoints() { return handPoints; }
    public int leftEnd() { return line.isEmpty() ? -1 : line.get(0).left; }
    public int rightEnd() { return line.isEmpty() ? -1 : line.get(line.size() - 1).right; }
    public List<String> record() { return Collections.unmodifiableList(record); }
    public int handPips(int p) { int s = 0; for (int t : hands.get(p)) s += pips(t); return s; }
    public int matchWinner() { if (phase != Phase.MATCH_OVER) return -1; int b = 0; for (int i = 1; i < score.length; i++) if (score[i] > score[b]) b = i; return b; }

    // ------------------------------------------------------------------ dealing
    private void deal() {
        hand++;
        boneyard.clear(); line.clear(); playedOrder.clear(); passes = 0; handWinner = -1; handPoints = 0;
        List<Integer> all = new ArrayList<>(); for (int t = 0; t < TILES; t++) all.add(t);
        Collections.shuffle(all, rnd);
        hands.clear();
        for (int p = 0; p < names.size(); p++) hands.add(new ArrayList<>(all.subList(p * 7, p * 7 + 7)));
        if (names.size() < 4) boneyard.addAll(all.subList(names.size() * 7, TILES));
        for (List<Integer> h : hands) Collections.sort(h);
        if (lastWinner >= 0) turn = lastWinner;
        else {
            // the highest double leads; if nobody has a double, the heaviest tile
            int best = -1, who = 0;
            for (int p = 0; p < names.size(); p++) for (int t : hands.get(p)) { int v = (dbl(t) ? 100 : 0) + pips(t); if (v > best) { best = v; who = p; } }
            turn = who;
        }
        record.add("hand " + hand + " · " + names.size() + " players · " + names.get(turn) + " leads");
        phase = Phase.PLAYING;
    }

    /** after a hand: deal the next one (unless the match is over) */
    public boolean nextHand() { if (phase != Phase.HAND_OVER) return false; deal(); return true; }

    // ------------------------------------------------------------------ moves
    public boolean fits(int t, boolean onLeft) {
        if (line.isEmpty()) return true;
        int end = onLeft ? leftEnd() : rightEnd();
        return LO[t] == end || HI[t] == end;
    }
    /** the tiles the player to move can play now */
    public List<Integer> playable() {
        List<Integer> out = new ArrayList<>();
        if (phase != Phase.PLAYING) return out;
        for (int t : hands.get(turn)) if (fits(t, true) || fits(t, false)) out.add(t);
        // the very first tile of the first hand must be the leading double
        if (line.isEmpty() && lastWinner < 0 && hand == 1) {
            int best = -1, lead = -1; for (int t : hands.get(turn)) { int v = (dbl(t) ? 100 : 0) + pips(t); if (v > best) { best = v; lead = t; } }
            out.clear(); out.add(lead);
        }
        return out;
    }
    public boolean mustDraw() { return phase == Phase.PLAYING && playable().isEmpty() && !boneyard.isEmpty(); }
    public boolean mustPass() { return phase == Phase.PLAYING && playable().isEmpty() && boneyard.isEmpty(); }

    /** play tile t on the left or right end */
    public boolean play(int t, boolean onLeft) {
        if (!playable().contains(t) || !fits(t, onLeft)) return false;
        hands.get(turn).remove(Integer.valueOf(t));
        Placed pl;
        if (line.isEmpty()) { pl = new Placed(t, LO[t], HI[t], false); line.add(pl); }
        else if (onLeft) { int e = leftEnd(); pl = new Placed(t, HI[t] == e ? LO[t] : HI[t], e, true); line.add(0, pl); }
        else { int e = rightEnd(); pl = new Placed(t, e, LO[t] == e ? HI[t] : LO[t], false); line.add(pl); }
        playedOrder.add(pl);
        passes = 0;
        record.add(names.get(turn) + " plays " + name(t) + (line.size() > 1 ? (onLeft ? " on the left" : " on the right") : "") + " · ends " + leftEnd() + " | " + rightEnd());
        if (hands.get(turn).isEmpty()) { endHand(turn, "dominoes"); return true; }
        nextTurn();
        return true;
    }
    public boolean draw() {
        if (!mustDraw()) return false;
        int t = boneyard.remove(boneyard.size() - 1);
        hands.get(turn).add(t); Collections.sort(hands.get(turn));
        record.add(names.get(turn) + " draws from the boneyard (" + boneyard.size() + " left)");
        return true;
    }
    public boolean pass() {
        if (!mustPass()) return false;
        record.add(names.get(turn) + " passes");
        passes++;
        if (passes >= names.size()) { blocked(); return true; }
        nextTurn();
        return true;
    }
    private void nextTurn() { turn = (turn + 1) % names.size(); }

    private void blocked() {
        int low = Integer.MAX_VALUE, who = -1; boolean tie = false;
        for (int p = 0; p < names.size(); p++) { int v = handPips(p); if (v < low) { low = v; who = p; tie = false; } else if (v == low) tie = true; }
        if (tie) {
            record.add("blocked · a tie for the lowest hand (" + low + "), nobody scores");
            handWinner = -1; handPoints = 0; phase = Phase.HAND_OVER; return;
        }
        endHand(who, "blocked, lowest hand " + low);
    }
    private void endHand(int who, String how) {
        int pts = 0; for (int p = 0; p < names.size(); p++) if (p != who) pts += handPips(p);
        score[who] += pts; handWinner = who; handPoints = pts; lastWinner = who;
        record.add(names.get(who) + " wins the hand (" + how + ") · +" + pts + " · " + scoreLine());
        phase = score[who] >= target ? Phase.MATCH_OVER : Phase.HAND_OVER;
        if (phase == Phase.MATCH_OVER) record.add(names.get(who) + " wins the match");
    }
    public String scoreLine() { StringBuilder b = new StringBuilder(); for (int p = 0; p < names.size(); p++) { if (p > 0) b.append(", "); b.append(names.get(p)).append(' ').append(score[p]); } return b.toString(); }
}
