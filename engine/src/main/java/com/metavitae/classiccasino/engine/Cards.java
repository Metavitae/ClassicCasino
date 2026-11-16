package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A card is a number 0..51: rank = card % 13 (0 = ace ... 12 = king), suit = card / 13. */
public final class Cards {
    private Cards() {}
    private static final String[] RANK = {"A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K"};
    private static final String[] SUIT = {"♠", "♥", "♦", "♣"}; // spade heart diamond club

    public static int rank(int card) { return card % 13; }
    public static int suit(int card) { return card / 13; }
    /** Blackjack value: ace 1 (Hand adds the soft 10), 2-9 face value, 10/J/Q/K ten. */
    public static int value(int card) { int r = rank(card); return r == 0 ? 1 : r >= 9 ? 10 : r + 1; }
    public static boolean isAce(int card) { return rank(card) == 0; }
    public static String name(int card) { return RANK[rank(card)] + SUIT[suit(card)]; }
    /** For tests: a card by rank text and suit index, e.g. of("K", 0) = K of spades. */
    public static int of(String rank, int suit) { for (int i = 0; i < 13; i++) if (RANK[i].equals(rank)) return suit * 13 + i; throw new IllegalArgumentException(rank); }

    /** The shoe: several decks shuffled from a seed, so a whole game can be replayed exactly from its record file. */
    public static class Shoe {
        private final List<Integer> cards = new ArrayList<>();
        private int next = 0;
        private final double penetration;
        private final Random rng;
        private final boolean stacked;
        public final int size;

        public Shoe(int decks, double penetration, long seed) {
            for (int d = 0; d < decks; d++) for (int c = 0; c < 52; c++) cards.add(c);
            this.penetration = penetration; this.rng = new Random(seed); this.stacked = false; this.size = cards.size();
            shuffle();
        }
        /** For tests: cards come out in exactly this order and the shoe never reshuffles. */
        public static Shoe stacked(int... order) { return new Shoe(order); }
        private Shoe(int[] order) { for (int c : order) cards.add(c); penetration = 1; rng = new Random(0); stacked = true; size = cards.size(); }

        public void shuffle() {
            if (stacked) return;
            for (int i = cards.size() - 1; i > 0; i--) { int j = rng.nextInt(i + 1); int t = cards.get(i); cards.set(i, cards.get(j)); cards.set(j, t); }
            next = 0;
        }
        public int draw() {
            if (next >= cards.size()) { if (stacked) throw new IllegalStateException("stacked shoe ran out"); shuffle(); }
            return cards.get(next++);
        }
        public boolean pastCutCard() { return !stacked && next >= size * penetration; }
        public int dealt() { return next; }
        /** For tests: every card of the shoe in order. */
        public List<Integer> all() { return new ArrayList<>(cards); }
    }
}
