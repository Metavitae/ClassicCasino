package com.metavitae.classiccasino.engine;

import java.util.List;

/**
 * Standard "basic strategy" for these rules (6 decks, house stands on soft 17, double after split).
 * Used by the computer checks to play many thousands of hands, and later as a "hint" button if the founder wants one.
 */
public final class Strategy {
    private Strategy() {}

    public static Table.Action pick(Table t) {
        Hand h = t.currentHand();
        List<Table.Action> ok = t.allowed();
        int up = Cards.value(t.house.cards.get(0)); if (up == 1) up = 11;
        Table.Action want = want(h, up, true);
        if (want == Table.Action.SPLIT && !ok.contains(Table.Action.SPLIT)) want = want(h, up, false);
        if (want == Table.Action.DOUBLE && !ok.contains(Table.Action.DOUBLE)) {
            // soft 18 that cannot double stands; everything else that cannot double hits
            want = (h.soft() && h.total() == 18) ? Table.Action.STAND : Table.Action.HIT;
        }
        return ok.contains(want) ? want : Table.Action.STAND;
    }

    private static Table.Action want(Hand h, int up, boolean pairs) {
        final Table.Action H = Table.Action.HIT, S = Table.Action.STAND, D = Table.Action.DOUBLE, P = Table.Action.SPLIT;
        if (pairs && h.cards.size() == 2 && h.canSplitByCards() && !h.splitAces) {
            int v = Cards.value(h.cards.get(0));
            switch (v) {
                case 1: return P;
                case 8: return P;
                case 10: return S;
                case 9: return (up == 7 || up == 10 || up == 11) ? S : P;
                case 7: return up <= 7 ? P : H;
                case 6: return up <= 6 ? P : H;
                case 4: return (up == 5 || up == 6) ? P : H;
                case 3: case 2: return up <= 7 ? P : H;
                default: break; // 5,5 plays as hard 10
            }
        }
        int t = h.total();
        if (h.soft()) {
            if (t >= 20) return S;
            if (t == 19) return S;
            if (t == 18) return (up >= 3 && up <= 6) ? D : (up <= 8 ? S : H);
            if (t == 17) return (up >= 3 && up <= 6) ? D : H;
            if (t == 16 || t == 15) return (up >= 4 && up <= 6) ? D : H;
            return (up == 5 || up == 6) ? D : H;
        }
        if (t >= 17) return S;
        if (t >= 13) return up <= 6 ? S : H;
        if (t == 12) return (up >= 4 && up <= 6) ? S : H;
        if (t == 11) return up == 11 ? H : D;
        if (t == 10) return up <= 9 ? D : H;
        if (t == 9) return (up >= 3 && up <= 6) ? D : H;
        return H;
    }
}
