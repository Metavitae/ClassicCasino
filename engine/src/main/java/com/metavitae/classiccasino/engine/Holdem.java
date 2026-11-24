package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Texas Hold'em, no limit, fun points only. No dealer person: the deal button moves round the table.
 * Seats are taken by the guest, by phone players (bots, see HoldemBot) or later by friends' phones; the engine does
 * not care who sits where. Every step is written to record(), and the same seed + the same moves give the same record.
 *
 * Rules: blinds 10/20, steps of 10. Two players: the button posts the small blind and acts first before the flop.
 * A raise must be at least the last raise (or the big blind); an all-in for less does not reopen the betting.
 * Side pots for all-ins; a split pot's odd 10 goes to the first winner left of the button.
 */
public class Holdem {
    public enum Street { PREFLOP, FLOP, TURN, RIVER, DONE }
    public enum Move { FOLD, CHECK, CALL, RAISE, ALLIN }

    public static final int SMALL = 10, BIG = 20, STEP = 10, START = 1000;

    public static class Player {
        public final String name;
        public final boolean guest;
        public int style;            // HoldemBot style for phone players
        public int stack;
        public int[] hole = new int[0];
        public boolean folded, allIn, acted;
        public int street;           // put in on this street
        public int total;            // put in this hand
        public int won;              // got back this hand
        public long score = -1;      // shown hand's strength at the end
        public String last = "";     // last move, for the table ("Call 20")
        public boolean inHand() { return hole.length == 2 && !folded; }
        public boolean canAct() { return inHand() && !allIn; }
        Player(String name, boolean guest, int style, int stack) { this.name = name; this.guest = guest; this.style = style; this.stack = stack; }
    }

    public final List<Player> seats = new ArrayList<>();
    public final List<Integer> board = new ArrayList<>();
    private final List<String> record = new ArrayList<>();
    private final Random rng;
    private final int[] deck = new int[52];
    private int next;
    private Street street = Street.DONE;
    private int button = -1, toAct = -1, currentBet, lastRaise, hand;
    private boolean showdown;
    private final int[] fixed;   // tests: cards come out in this order (hole cards seat by seat, twice round, then board)

    public Holdem(long seed) { rng = new Random(seed); fixed = null; }
    /** For tests: a fixed deck order and no shuffling. */
    public Holdem(int... order) { rng = new Random(0); fixed = order; }

    public Player sit(String name, boolean guest, int style, int stack) { Player p = new Player(name, guest, style, stack); seats.add(p); return p; }

    public Street street() { return street; }
    public int toAct() { return toAct; }
    public int button() { return button; }
    public int hand() { return hand; }
    public boolean wentToShowdown() { return showdown; }
    public List<String> record() { return record; }
    public Random rng() { return rng; }
    public int pot() { int s = 0; for (Player p : seats) s += p.total; return s; }
    public int toCall(int seat) { Player p = seats.get(seat); return Math.min(p.stack, currentBet - p.street); }
    public int currentBet() { return currentBet; }
    /** The smallest legal "raise to" for this seat (may be more than it has: then only all-in is open). */
    public int minRaiseTo() { return currentBet + Math.max(lastRaise, BIG); }
    public int maxRaiseTo(int seat) { Player p = seats.get(seat); return p.street + p.stack; }

    private void log(String s) { record.add("hand " + hand + " · " + Words.you(s)); }
    private int draw() { return fixed != null ? fixed[next++] : deck[next++]; }
    private int nextSeat(int from, boolean needChips) {
        for (int k = 1; k <= seats.size(); k++) {
            int i = (from + k) % seats.size();
            Player p = seats.get(i);
            if (needChips ? p.stack > 0 : p.canAct()) return i;
        }
        return -1;
    }
    private int withChips() { int n = 0; for (Player p : seats) if (p.stack > 0) n++; return n; }

    /** Starts the next hand: moves the button, posts blinds, deals two cards each. False if fewer than two can play. */
    public boolean startHand() {
        if (withChips() < 2) return false;
        hand++; board.clear(); next = 0; showdown = false;
        if (fixed == null) { for (int i = 0; i < 52; i++) deck[i] = i; for (int i = 51; i > 0; i--) { int j = rng.nextInt(i + 1); int t = deck[i]; deck[i] = deck[j]; deck[j] = t; } }
        for (Player p : seats) { p.hole = new int[0]; p.folded = p.allIn = p.acted = false; p.street = p.total = p.won = 0; p.score = -1; p.last = ""; }
        button = nextSeat(button < 0 ? seats.size() - 1 : button, true);
        boolean headsUp = withChips() == 2;
        int sb = headsUp ? button : nextSeat(button, true);
        int bb = nextSeat(sb, true);
        // two cards each, one at a time, starting left of the button
        List<Integer> order = new ArrayList<>();
        for (int i = nextSeat(button, true), k = 0; k < withChips(); k++, i = nextSeat(i, true)) order.add(i);
        int[][] h = new int[seats.size()][2];
        for (int round = 0; round < 2; round++) for (int i : order) h[i][round] = draw();
        for (int i : order) seats.get(i).hole = h[i];
        street = Street.PREFLOP; currentBet = 0; lastRaise = BIG;
        StringBuilder sb2 = new StringBuilder("deal · button " + seats.get(button).name);
        for (int i : order) sb2.append(" · ").append(seats.get(i).name).append(' ').append(Cards.name(h[i][0])).append(Cards.name(h[i][1]));
        log(sb2.toString());
        post(sb, SMALL, "small blind"); post(bb, BIG, "big blind");
        currentBet = BIG;
        toAct = nextSeat(bb, false);
        // everyone may already be all-in from the blinds
        if (toAct < 0 || roundDone()) advance();
        return true;
    }

    private void post(int seat, int amt, String what) {
        Player p = seats.get(seat);
        int put = Math.min(amt, p.stack);
        p.stack -= put; p.street += put; p.total += put;
        if (p.stack == 0) p.allIn = true;
        p.last = what.equals("small blind") ? "SB" : "BB";
        log(p.name + " " + what + " " + put);
    }

    public List<Move> allowed() {
        List<Move> out = new ArrayList<>();
        if (street == Street.DONE || toAct < 0) return out;
        Player p = seats.get(toAct);
        int call = currentBet - p.street;
        out.add(Move.FOLD);
        if (call <= 0) out.add(Move.CHECK); else if (p.stack > call) out.add(Move.CALL);
        // a raise is open unless this player already acted and nobody has fully raised since
        boolean reopened = !p.acted;
        if (reopened && p.stack + p.street >= minRaiseTo() && p.stack > call) out.add(Move.RAISE);
        if (reopened || p.stack <= call) out.add(Move.ALLIN);
        if (call <= 0) out.remove(Move.FOLD);   // nobody folds when checking is free
        return out;
    }

    /** One move by the seat whose turn it is. raiseTo is the total for this street (only for RAISE). */
    public boolean act(Move m, int raiseTo) {
        if (!allowed().contains(m)) return false;
        Player p = seats.get(toAct);
        int call = currentBet - p.street;
        switch (m) {
            case FOLD: p.folded = true; p.last = "FOLD"; log(p.name + " folds"); break;
            case CHECK: p.last = "CHECK"; log(p.name + " checks"); break;
            case CALL: pay(p, call); p.last = "CALL " + call; log(p.name + " calls " + call); break;
            case RAISE: {
                raiseTo = (raiseTo / STEP) * STEP;
                if (raiseTo < minRaiseTo() || raiseTo > p.street + p.stack) return false;
                if (raiseTo == p.street + p.stack) return act(Move.ALLIN, 0);
                lastRaise = raiseTo - currentBet; currentBet = raiseTo;
                pay(p, raiseTo - p.street); reopen(p);
                p.last = "RAISE " + raiseTo; log(p.name + " raises to " + raiseTo);
                break;
            }
            case ALLIN: {
                int to = p.street + p.stack;
                pay(p, p.stack);
                if (to > currentBet) {
                    // a full raise reopens the betting; a short all-in does not
                    if (to - currentBet >= Math.max(lastRaise, BIG)) { lastRaise = to - currentBet; reopen(p); }
                    currentBet = to;
                }
                p.last = "ALL IN " + to; log(p.name + " all in (" + to + ")");
                break;
            }
        }
        p.acted = true;
        if (p.stack == 0 && m != Move.FOLD) p.allIn = true;
        if (live() == 1 || roundDone()) advance();
        else toAct = nextSeat(toAct, false);
        return true;
    }

    private void pay(Player p, int amt) { amt = Math.min(amt, p.stack); p.stack -= amt; p.street += amt; p.total += amt; }
    private void reopen(Player raiser) { for (Player q : seats) if (q != raiser && q.canAct()) q.acted = false; }
    private int live() { int n = 0; for (Player p : seats) if (p.inHand()) n++; return n; }

    private boolean roundDone() {
        int canAct = 0; boolean allDone = true; Player only = null;
        for (Player p : seats) if (p.canAct()) { canAct++; only = p; if (!p.acted || p.street < currentBet) allDone = false; }
        if (allDone) return true;
        // the last one who can still bet has nobody to bet against: only a call (or nothing) is left
        return canAct == 1 && only.street >= currentBet;
    }

    /** The betting round is over: next street, or the end of the hand. */
    private void advance() {
        if (live() == 1) { finish(); return; }
        for (Player p : seats) { p.street = 0; p.acted = false; }
        currentBet = 0; lastRaise = BIG;
        int canAct = 0; for (Player p : seats) if (p.canAct()) canAct++;
        while (true) {
            if (street == Street.PREFLOP) { burn(); for (int k = 0; k < 3; k++) board.add(draw()); street = Street.FLOP; }
            else if (street == Street.FLOP) { burn(); board.add(draw()); street = Street.TURN; }
            else if (street == Street.TURN) { burn(); board.add(draw()); street = Street.RIVER; }
            else { showdown = true; finish(); return; }
            log(street.name().toLowerCase() + " · " + boardText());
            // with one or nobody left who can bet, the cards just keep coming
            if (canAct >= 2) break;
        }
        toAct = nextSeat(button, false);
    }
    private void burn() { if (fixed == null) next++; }
    private String boardText() { StringBuilder s = new StringBuilder(); for (int c : board) s.append(Cards.name(c)); return s.toString(); }

    /** Hands the pot (and side pots) to the winners. */
    private void finish() {
        street = Street.DONE; toAct = -1;
        List<Player> in = new ArrayList<>();
        for (Player p : seats) if (p.inHand()) in.add(p);
        if (in.size() == 1) {
            Player w = in.get(0); int pot = pot(); w.won = pot; w.stack += pot;
            log(w.name + " wins " + pot + " (everyone else folded)");
        } else {
            int[] seven = new int[7];
            for (Player p : in) { seven[0] = p.hole[0]; seven[1] = p.hole[1]; for (int k = 0; k < 5; k++) seven[2 + k] = board.get(k); p.score = Poker.best7(seven); }
            // layers by how much each still-in player put in: each layer is its own pot
            List<Integer> levels = new ArrayList<>();
            for (Player p : in) if (!levels.contains(p.total)) levels.add(p.total);
            levels.sort(null);
            int prev = 0;
            for (int lv : levels) {
                int amount = 0;
                for (Player p : seats) amount += Math.max(0, Math.min(p.total, lv) - prev);
                long best = -1; List<Player> winners = new ArrayList<>();
                for (Player p : in) if (p.total >= lv) { if (p.score > best) { best = p.score; winners.clear(); } if (p.score == best) winners.add(p); }
                int share = (amount / winners.size() / STEP) * STEP, rest = amount - share * winners.size();
                for (Player w : winners) { w.won += share; w.stack += share; }
                // the odd chips go to the first winner left of the button
                for (int k = 1; k <= seats.size() && rest > 0; k++) { Player q = seats.get((button + k) % seats.size()); if (winners.contains(q)) { q.won += rest; q.stack += rest; rest = 0; } }
                prev = lv;
            }
            // money from folded players above the top level (they put in more than any caller) goes to the top layer's winner
            int paidOut = 0; for (Player p : seats) paidOut += p.won;
            int left = pot() - paidOut;
            if (left > 0) { Player top = null; for (Player p : in) if (top == null || p.score > top.score) top = p; top.won += left; top.stack += left; }
            for (Player p : in) log(p.name + " shows " + Cards.name(p.hole[0]) + Cards.name(p.hole[1]) + " · " + Poker.name(p.score, false) + (p.won > 0 ? " · wins " + p.won : ""));
        }
    }
}
