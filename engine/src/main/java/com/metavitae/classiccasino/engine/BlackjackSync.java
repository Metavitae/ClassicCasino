package com.metavitae.classiccasino.engine;

/**
 * Blackjack on several phones: the lines that make up a game, and which moves a friend's phone may make.
 * See {@link Sync}. Every phone holds the same {@link Table}, made from the table's first line ("table|seed").
 */
public class BlackjackSync implements Sync.Game {
    public final Rules rules;
    public Table table;

    public BlackjackSync(Rules rules) { this.rules = rules; }

    public static String tableEvent(long seed) { return "table|" + seed; }

    @Override public boolean apply(String e) {
        String[] p = e.split("\\|", -1);
        try {
            switch (p[0]) {
                case "table":
                    if (table != null || p.length != 2) return false;
                    table = new Table(rules, Long.parseLong(p[1]));
                    return true;
                case "sit": {
                    if (table == null || p.length != 4) return false;
                    int pts = Integer.parseInt(p[2]); int seat = Integer.parseInt(p[3]);
                    if (seat != table.seats.size() || pts < 0 || pts > 1_000_000 || p[1].isEmpty()) return false;
                    table.addSeat(p[1], pts);
                    return true;
                }
                case "bet": return table != null && p.length == 3 && table.bet(Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                case "deal": return table != null && p.length == 1 && table.deal();
                case "act": {
                    if (table == null || p.length != 3) return false;
                    if (table.currentSeatIndex() != Integer.parseInt(p[1])) return false;
                    return table.act(Table.Action.valueOf(p[2]));
                }
                case "next":
                    if (table == null || table.phase() != Table.Phase.DONE) return false;
                    table.nextRound(); return true;
                case "refill": {
                    if (table == null || p.length != 2 || table.phase() != Table.Phase.BETTING) return false;
                    int s = Integer.parseInt(p[1]); if (s < 0 || s >= table.seats.size()) return false;
                    Table.Seat st = table.seats.get(s); if (st.points >= rules.minBet) return false;
                    st.points = rules.startPoints; return true;
                }
                default: return false;
            }
        } catch (RuntimeException ex) { return false; }
    }

    @Override public String fromGuest(int seat, String move) {
        if (table == null || seat < 1 || seat >= table.seats.size()) return null;
        String[] p = move.split("\\|", -1);
        switch (p[0]) {
            case "bet": return p.length == 2 && p[1].matches("\\d{1,6}") ? "bet|" + seat + "|" + p[1] : null;
            case "act": try { Table.Action.valueOf(p.length == 2 ? p[1] : ""); return "act|" + seat + "|" + p[1]; } catch (RuntimeException e) { return null; }
            case "deal": return p.length == 1 ? "deal" : null;
            case "next": return p.length == 1 ? "next" : null;
            case "refill": return p.length == 1 ? "refill|" + seat : null;
            default: return null;
        }
    }

    @Override public String seatEvent(String name, String extra) {
        if (table == null || table.seats.size() >= 6) return null;
        int pts; try { pts = Integer.parseInt(extra); } catch (RuntimeException e) { pts = rules.startPoints; }
        if (pts < 0 || pts > 1_000_000) pts = rules.startPoints;
        return "sit|" + (name.isEmpty() ? "Guest" : name) + "|" + pts + "|" + table.seats.size();
    }
}
