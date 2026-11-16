package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.List;

/** One hand of cards and its bet. A player has more than one hand only after splitting. */
public class Hand {
    public final List<Integer> cards = new ArrayList<>();
    public int bet;
    public boolean doubled, fromSplit, splitAces, stood;
    /** Set when the round is settled: what came back (0 = lost, bet = push, 2x bet = won, 2.5x bet = blackjack). */
    public int returned = -1;
    public String result = "";

    public Hand() {}
    public Hand(int bet) { this.bet = bet; }

    public void add(int card) { cards.add(card); }
    private int hard() { int t = 0; for (int c : cards) t += Cards.value(c); return t; }
    private boolean hasAce() { for (int c : cards) if (Cards.isAce(c)) return true; return false; }
    /** The best total: one ace counts 11 when that does not go over 21. */
    public int total() { int h = hard(); return hasAce() && h + 10 <= 21 ? h + 10 : h; }
    /** Soft = an ace is being counted as 11. */
    public boolean soft() { int h = hard(); return hasAce() && h + 10 <= 21; }
    public boolean bust() { return total() > 21; }
    /** A natural: 21 with the first two cards, and not after a split. */
    public boolean blackjack() { return cards.size() == 2 && total() == 21 && !fromSplit; }
    /** Nothing more can happen to this hand. */
    public boolean done() {
        return stood || bust() || total() == 21 || (doubled && cards.size() >= 3) || (splitAces && cards.size() >= 2);
    }
    public boolean canSplitByCards() { return cards.size() == 2 && Cards.value(cards.get(0)) == Cards.value(cards.get(1)); }

    public String show() {
        StringBuilder b = new StringBuilder();
        for (int c : cards) { if (b.length() > 0) b.append(' '); b.append(Cards.name(c)); }
        return b + " (" + (soft() && total() < 21 ? "soft " : "") + total() + ")";
    }
}
