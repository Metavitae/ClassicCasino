package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One Blackjack table: one or several guests ("seats") against the house. No graphics, no phone code:
 * the app, the computer checks and (later) the phones-together link all drive this same class.
 * Every step is written to the record (one plain line each), so a game can be read back or replayed.
 */
public class Table {
    public enum Phase { BETTING, PLAYING, DONE }
    public enum Action { HIT, STAND, DOUBLE, SPLIT }

    public static class Seat {
        public final String name;
        public int points;
        public int bet;
        public final List<Hand> hands = new ArrayList<>();
        Seat(String name, int points) { this.name = name; this.points = points; }
    }

    public final Rules rules;
    public final Cards.Shoe shoe;
    public final List<Seat> seats = new ArrayList<>();
    public final Hand house = new Hand();
    private Phase phase = Phase.BETTING;
    private int seatAt = -1, handAt = -1;
    private int round = 0;
    private final List<String> record = new ArrayList<>();
    public final long seed;

    public Table(Rules rules, long seed, String... names) { this(rules, new Cards.Shoe(rules.decks, rules.penetration, seed), seed, names); }
    public Table(Rules rules, Cards.Shoe shoe, long seed, String... names) {
        this.rules = rules; this.shoe = shoe; this.seed = seed;
        for (String n : names) seats.add(new Seat(n, rules.startPoints));
        note("table · seed " + seed + " · " + names.length + " seat(s) · " + rules.describe());
    }

    /** A friend sits down at the table (from another phone). Their first round is the next one dealt. */
    public Seat addSeat(String name, int points) {
        Seat s = new Seat(name, points); seats.add(s);
        note("table · " + name + " sits down with " + points + " points");
        return s;
    }

    public Phase phase() { return phase; }
    public int round() { return round; }
    public List<String> record() { return Collections.unmodifiableList(record); }
    private void note(String s) { record.add(s); }
    private String r() { return "r" + round; }

    // ---------------- betting ----------------
    /** Place (or change) a bet before the cards come. 0 = sit this round out. False if the bet is not allowed. */
    public boolean bet(int seat, int amount) {
        if (phase != Phase.BETTING || seat < 0 || seat >= seats.size()) return false;
        Seat s = seats.get(seat);
        if (amount == 0) { s.bet = 0; return true; }
        if (amount < rules.minBet || amount > rules.maxBet || amount % rules.betStep != 0 || amount > s.points) return false;
        s.bet = amount;
        return true;
    }

    /** Deal the round. False if nobody has bet. */
    public boolean deal() {
        if (phase != Phase.BETTING) return false;
        boolean any = false; for (Seat s : seats) if (s.bet > 0) any = true;
        if (!any) return false;
        round++;
        if (shoe.pastCutCard()) { shoe.shuffle(); note(r() + " · the shoe is reshuffled"); }
        house.cards.clear(); house.stood = false; house.result = ""; house.returned = -1;
        for (Seat s : seats) {
            s.hands.clear();
            if (s.bet > 0) { s.points -= s.bet; s.hands.add(new Hand(s.bet)); note(r() + " · " + s.name + " bets " + s.bet + " · " + s.points + " left"); }
        }
        for (int pass = 0; pass < 2; pass++) {
            for (Seat s : seats) if (!s.hands.isEmpty()) s.hands.get(0).add(shoe.draw());
            house.add(shoe.draw());
        }
        for (Seat s : seats) if (!s.hands.isEmpty()) note(r() + " · " + s.name + " gets " + s.hands.get(0).show());
        note(r() + " · the house shows " + Cards.name(house.cards.get(0)));
        phase = Phase.PLAYING;
        int up = Cards.value(house.cards.get(0));
        if (rules.housePeeks && (up == 1 || up == 10) && house.blackjack()) {
            note(r() + " · the house peeks: blackjack");
            finish();
            return true;
        }
        seatAt = 0; handAt = 0;
        moveOn();
        return true;
    }

    // ---------------- playing ----------------
    public Seat currentSeat() { return phase == Phase.PLAYING && seatAt >= 0 ? seats.get(seatAt) : null; }
    public Hand currentHand() { Seat s = currentSeat(); return s == null ? null : s.hands.get(handAt); }
    public int currentSeatIndex() { return phase == Phase.PLAYING ? seatAt : -1; }

    public List<Action> allowed() {
        List<Action> out = new ArrayList<>();
        Seat s = currentSeat(); Hand h = currentHand();
        if (s == null || h == null || h.done()) return out;
        out.add(Action.HIT); out.add(Action.STAND);
        boolean firstTwo = h.cards.size() == 2;
        if (firstTwo && rules.doubleAnyTwo && s.points >= h.bet && !h.splitAces && (!h.fromSplit || rules.doubleAfterSplit)) out.add(Action.DOUBLE);
        if (firstTwo && h.canSplitByCards() && s.points >= h.bet && s.hands.size() < rules.maxHands && !(h.splitAces && !rules.resplitAces)) out.add(Action.SPLIT);
        return out;
    }

    /** The current hand's guest does something. False if that is not allowed right now. */
    public boolean act(Action a) {
        if (!allowed().contains(a)) return false;
        Seat s = currentSeat(); Hand h = currentHand();
        String who = r() + " · " + s.name + (s.hands.size() > 1 ? " (hand " + (handAt + 1) + ")" : "");
        switch (a) {
            case HIT: { int c = shoe.draw(); h.add(c); note(who + " hits " + Cards.name(c) + " · " + h.show() + (h.bust() ? " · bust" : "")); break; }
            case STAND: h.stood = true; note(who + " stands on " + h.total()); break;
            case DOUBLE: {
                s.points -= h.bet; h.bet *= 2; h.doubled = true; int c = shoe.draw(); h.add(c);
                note(who + " doubles to " + h.bet + " and gets " + Cards.name(c) + " · " + h.show() + (h.bust() ? " · bust" : ""));
                break;
            }
            case SPLIT: {
                boolean aces = Cards.isAce(h.cards.get(0));
                Hand second = new Hand(h.bet); s.points -= h.bet;
                second.add(h.cards.remove(1));
                h.fromSplit = true; second.fromSplit = true;
                if (aces) { h.splitAces = true; second.splitAces = true; }
                h.add(shoe.draw()); second.add(shoe.draw());
                s.hands.add(handAt + 1, second);
                note(who + " splits · " + h.show() + " and " + second.show() + (aces ? " · one card each on split aces" : ""));
                break;
            }
        }
        moveOn();
        return true;
    }

    /** Skip past finished hands; when nobody is left to play, the house plays and the round is settled. */
    private void moveOn() {
        while (seatAt < seats.size()) {
            Seat s = seats.get(seatAt);
            while (handAt < s.hands.size()) { if (!s.hands.get(handAt).done()) return; handAt++; }
            seatAt++; handAt = 0;
        }
        finish();
    }

    private void finish() {
        // The house only draws if some hand is still standing that it has to beat.
        boolean needed = false;
        for (Seat s : seats) for (Hand h : s.hands) if (!h.bust() && !h.blackjack()) needed = true;
        note(r() + " · the house turns over " + Cards.name(house.cards.get(1)) + " · " + house.show());
        if (needed && !house.blackjack()) {
            while (house.total() < 17 || (house.total() == 17 && house.soft() && rules.houseHitsSoft17)) {
                int c = shoe.draw(); house.add(c);
                note(r() + " · the house draws " + Cards.name(c) + " · " + house.show() + (house.bust() ? " · bust" : ""));
            }
            if (!house.bust()) note(r() + " · the house stands on " + house.total());
        }
        settle();
    }

    private void settle() {
        int houseT = house.total();
        for (Seat s : seats) {
            for (int i = 0; i < s.hands.size(); i++) {
                Hand h = s.hands.get(i);
                int back; String res;
                if (h.blackjack() && house.blackjack()) { back = h.bet; res = "push, both blackjack"; }
                else if (h.blackjack()) { back = h.bet + h.bet * rules.blackjackPaysNum / rules.blackjackPaysDen; res = "BLACKJACK"; }
                else if (house.blackjack()) { back = 0; res = "loses to the house's blackjack"; }
                else if (h.bust()) { back = 0; res = "bust"; }
                else if (house.bust()) { back = 2 * h.bet; res = "wins, the house bust"; }
                else if (h.total() > houseT) { back = 2 * h.bet; res = "wins " + h.total() + " to " + houseT; }
                else if (h.total() == houseT) { back = h.bet; res = "push " + h.total(); }
                else { back = 0; res = "loses " + h.total() + " to " + houseT; }
                h.returned = back; h.result = res; s.points += back;
                note(r() + " · " + s.name + (s.hands.size() > 1 ? " (hand " + (i + 1) + ")" : "") + " " + res + " · bet " + h.bet + ", back " + back + " · " + s.points + " points");
            }
        }
        phase = Phase.DONE; seatAt = -1; handAt = -1;
    }

    /** After a round: back to betting. Bets carry over if the guest can still cover them. */
    public void nextRound() {
        if (phase != Phase.DONE) return;
        for (Seat s : seats) {
            if (s.bet > s.points) s.bet = s.points >= rules.minBet ? (s.points / rules.betStep) * rules.betStep : 0;
            if (s.bet > rules.maxBet) s.bet = rules.maxBet;
        }
        phase = Phase.BETTING;
    }
}
