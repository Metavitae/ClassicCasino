package com.metavitae.classiccasino.engine;

/**
 * Roulette on several phones (see {@link Sync}): everyone bets on their own phone, the host spins, the ball lands on
 * the same number on every phone (the wheel's dice come from the table's seed). Friends may sit at any time (up to 6).
 * Lines: "roulette|seed", "sit|name|points|seat", "bet|seat|spot id|amount", "undo|seat", "clear|seat", "spin",
 * "refill|seat". A spot is named by its id ("17", "split 1-2", "red"...) and made again by the engine's own rules,
 * so no phone can invent a spot that pays more than it should.
 */
public class RouletteSync implements Sync.Game {
    public Roulette game;

    /** a spot from its id, made only through Roulette's own rules (null if it is not a real spot) */
    public static Roulette.Spot spot(String id) {
        try {
            Roulette.Spot s;
            if (id.matches("\\d{1,2}")) s = Roulette.straight(Integer.parseInt(id));
            else if (id.startsWith("split ")) { String[] n = id.substring(6).split("-"); s = Roulette.split(Integer.parseInt(n[0]), Integer.parseInt(n[1])); }
            else if (id.startsWith("street ")) s = Roulette.street(Integer.parseInt(id.substring(7).split("-")[0]));
            else if (id.equals("trio 0-1-2")) s = Roulette.trio(1);
            else if (id.equals("trio 0-2-3")) s = Roulette.trio(3);
            else if (id.startsWith("corner ")) s = Roulette.corner(Integer.parseInt(id.substring(7).split("-")[0]));
            else if (id.equals("first four 0-3")) s = Roulette.firstFour();
            else if (id.startsWith("line ")) s = Roulette.line(Integer.parseInt(id.substring(5).split("-")[0]));
            else if (id.startsWith("column ")) s = Roulette.column(Integer.parseInt(id.substring(7)));
            else if (id.startsWith("dozen ")) s = Roulette.dozen(Integer.parseInt(id.substring(6)));
            else switch (id) {
                case "red": s = Roulette.red(); break; case "black": s = Roulette.black(); break;
                case "odd": s = Roulette.odd(); break; case "even": s = Roulette.even(); break;
                case "1-18": s = Roulette.low(); break; case "19-36": s = Roulette.high(); break;
                default: s = null;
            }
            return s != null && s.id.equals(id) ? s : null;
        } catch (RuntimeException e) { return null; }
    }

    @Override public boolean apply(String e) {
        String[] p = e.split("\\|", -1);
        try {
            switch (p[0]) {
                case "roulette": if (game != null || p.length != 2) return false; game = new Roulette(Long.parseLong(p[1])); return true;
                case "sit": {
                    if (game == null || p.length != 4 || Integer.parseInt(p[3]) != game.seats.size() || game.seats.size() >= 6) return false;
                    int pts = Integer.parseInt(p[2]); if (pts < 0 || pts > 1_000_000) pts = 1000;
                    game.sit(p[1], true, pts); return true;
                }
                case "bet": {
                    if (game == null || p.length != 4) return false;
                    int seat = Integer.parseInt(p[1]); if (seat < 0 || seat >= game.seats.size()) return false;
                    Roulette.Spot s = spot(p[2]); if (s == null) return false;
                    return game.place(seat, s, Integer.parseInt(p[3]));
                }
                case "undo": return game != null && p.length == 2 && game.undo(Integer.parseInt(p[1]));
                case "clear": return game != null && p.length == 2 && game.clear(Integer.parseInt(p[1])) > 0;
                case "spin": {
                    if (game == null || p.length != 1) return false;
                    boolean any = false; for (Roulette.Seat st : game.seats) if (!st.bets.isEmpty()) any = true;
                    if (!any) return false;
                    game.spin(); return true;
                }
                case "refill": {
                    if (game == null || p.length != 2) return false;
                    Roulette.Seat st = game.seats.get(Integer.parseInt(p[1]));
                    if (st.points >= Roulette.STEP || !st.bets.isEmpty()) return false;
                    st.points = 1000; return true;
                }
                default: return false;
            }
        } catch (RuntimeException ex) { return false; }
    }

    @Override public String fromGuest(int seat, String move) {
        if (game == null || seat < 1 || seat >= game.seats.size()) return null;
        String[] p = move.split("\\|", -1);
        switch (p[0]) {
            case "bet": return p.length == 3 && spot(p[1]) != null && p[2].matches("\\d{1,6}") ? "bet|" + seat + "|" + p[1] + "|" + p[2] : null;
            case "undo": return p.length == 1 ? "undo|" + seat : null;
            case "clear": return p.length == 1 ? "clear|" + seat : null;
            case "refill": return p.length == 1 ? "refill|" + seat : null;
            default: return null;   // only the host spins
        }
    }

    @Override public String seatEvent(String name, String extra) {
        if (game == null || game.seats.size() >= 6) return null;
        int pts; try { pts = Integer.parseInt(extra); } catch (RuntimeException e) { pts = 1000; }
        return "sit|" + (name.isEmpty() ? "Guest" : name) + "|" + pts + "|" + game.seats.size();
    }
}
