package com.metavitae.classiccasino.engine;

/**
 * Poker hand strength. Cards are Cards' numbers 0..51. score5 gives one number per five cards: a bigger number is a
 * better hand, equal numbers tie. best7 picks the best five of seven (two in the hand + five on the board).
 */
public final class Poker {
    private Poker() {}

    public static final int HIGH = 0, PAIR = 1, TWO_PAIR = 2, TRIPS = 3, STRAIGHT = 4, FLUSH = 5, FULL = 6, QUADS = 7, STRAIGHT_FLUSH = 8;

    /** Poker value of a card: 2..14 (ace high). */
    public static int val(int card) { int r = Cards.rank(card); return r == 0 ? 14 : r + 1; }

    public static int category(long score) { return (int) (score >> 20); }

    /** cat in the top bits, then five ranks 4 bits each, most important first. */
    private static long pack(int cat, int... ranks) {
        long s = cat;
        for (int i = 0; i < 5; i++) s = (s << 4) | (i < ranks.length ? ranks[i] : 0);
        return s;
    }

    public static long score5(int a, int b, int c, int d, int e) {
        int[] cs = {a, b, c, d, e};
        int[] count = new int[15];
        boolean flush = true;
        int suit = Cards.suit(a);
        for (int x : cs) { count[val(x)]++; if (Cards.suit(x) != suit) flush = false; }
        // straight: five different values in a row (A-2-3-4-5 counts, its top card is the 5)
        int top = 0;
        for (int hi = 14; hi >= 5; hi--) {
            boolean run = true;
            for (int k = 0; k < 5; k++) { int v = hi - k; if (v == 1) v = 14; if (count[v] != 1) { run = false; break; } }
            if (run) { top = hi; break; }
        }
        if (top > 0 && flush) return pack(STRAIGHT_FLUSH, top);
        // group by how many of each value, bigger groups first, then higher values
        int[] order = new int[5]; int n = 0;
        for (int want = 4; want >= 1; want--) for (int v = 14; v >= 2; v--) if (count[v] == want) order[n++] = v;
        int g0 = count[order[0]], g1 = n > 1 ? count[order[1]] : 0;
        if (g0 == 4) return pack(QUADS, order[0], order[1]);
        if (g0 == 3 && g1 == 2) return pack(FULL, order[0], order[1]);
        if (flush) return pack(FLUSH, order);
        if (top > 0) return pack(STRAIGHT, top);
        if (g0 == 3) return pack(TRIPS, order[0], order[1], order[2]);
        if (g0 == 2 && g1 == 2) return pack(TWO_PAIR, order[0], order[1], order[2]);
        if (g0 == 2) return pack(PAIR, order[0], order[1], order[2], order[3]);
        return pack(HIGH, order);
    }

    private static final int[][] PICK = new int[21][];
    static {
        int k = 0;
        for (int i = 0; i < 7; i++) for (int j = i + 1; j < 7; j++) {
            int[] keep = new int[5]; int m = 0;
            for (int x = 0; x < 7; x++) if (x != i && x != j) keep[m++] = x;
            PICK[k++] = keep;
        }
    }

    /** Best five of seven cards. */
    public static long best7(int[] seven) {
        long best = -1;
        for (int[] p : PICK) {
            long s = score5(seven[p[0]], seven[p[1]], seven[p[2]], seven[p[3]], seven[p[4]]);
            if (s > best) best = s;
        }
        return best;
    }

    /** Best hand from any 5, 6 or 7 cards (the board may not be complete yet). */
    public static long best(int[] cards, int n) {
        if (n < 5) return -1;
        if (n == 7) return best7(cards);
        long best = -1;
        int[] five = new int[5];
        // all 5-card picks out of n (n is 5 or 6 here)
        for (int skip = 0; skip < (n == 5 ? 1 : n); skip++) {
            int m = 0;
            for (int x = 0; x < n; x++) if (n == 5 || x != skip) five[m++] = cards[x];
            long s = score5(five[0], five[1], five[2], five[3], five[4]);
            if (s > best) best = s;
        }
        return best;
    }

    private static final String[] VAL_EN = {"", "", "twos", "threes", "fours", "fives", "sixes", "sevens", "eights", "nines", "tens", "jacks", "queens", "kings", "aces"};
    private static final String[] VAL_ES = {"", "", "doses", "treses", "cuatros", "cincos", "seises", "sietes", "ochos", "nueves", "dieces", "jotas", "reinas", "reyes", "ases"};
    private static final String[] ONE_EN = {"", "", "2", "3", "4", "5", "6", "7", "8", "9", "10", "jack", "queen", "king", "ace"};
    private static final String[] ONE_ES = {"", "", "2", "3", "4", "5", "6", "7", "8", "9", "10", "jota", "reina", "rey", "as"};

    private static int rankAt(long score, int i) { return (int) ((score >> (16 - 4 * i)) & 15); }

    /** The hand's name as people say it at a table, e.g. "Two pair, kings and sevens" / "Doble par, reyes y sietes". */
    public static String name(long score, boolean es) {
        int a = rankAt(score, 0), b = rankAt(score, 1);
        String[] V = es ? VAL_ES : VAL_EN, O = es ? ONE_ES : ONE_EN;
        switch (category(score)) {
            case STRAIGHT_FLUSH: return a == 14 ? (es ? "Escalera real" : "Royal flush") : (es ? "Escalera de color al " + O[a] : "Straight flush, " + O[a] + " high");
            case QUADS: return es ? "Póker de " + V[a] : "Four " + V[a];
            case FULL: return es ? "Full, " + V[a] + " y " + V[b] : "Full house, " + V[a] + " over " + V[b];
            case FLUSH: return es ? "Color al " + O[a] : "Flush, " + O[a] + " high";
            case STRAIGHT: return es ? "Escalera al " + O[a] : "Straight, " + O[a] + " high";
            case TRIPS: return es ? "Trío de " + V[a] : "Three " + V[a];
            case TWO_PAIR: return es ? "Doble par, " + V[a] + " y " + V[b] : "Two pair, " + V[a] + " and " + V[b];
            case PAIR: return es ? "Par de " + V[a] : "Pair of " + V[a];
            default: return es ? "Carta alta: " + O[a] : O[a].substring(0, 1).toUpperCase() + O[a].substring(1) + " high";
        }
    }
}
