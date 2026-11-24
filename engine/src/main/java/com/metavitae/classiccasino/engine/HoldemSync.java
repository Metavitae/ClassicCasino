package com.metavitae.classiccasino.engine;

/**
 * Hold'em on several phones (see {@link Sync}): the host and up to 3 friends; when the host deals the first hand,
 * the empty seats fill with the house's players (careful Vera, bold Rafa, bluffer Nico), whose moves the host's phone
 * makes. Lines: "holdem|seed", "sit|name|points|seat", "bots", "hand", "act|seat|MOVE|raiseTo", "refill|seat".
 */
public class HoldemSync implements Sync.Game {
    public Holdem game;
    private boolean dealt;
    private static final String[] BOTS = {"Vera", "Rafa", "Nico"};
    private static final int[] STYLES = {HoldemBot.CAREFUL, HoldemBot.BOLD, HoldemBot.BLUFFER};

    public boolean isHouse(int seat) { return game != null && seat < game.seats.size() && !game.seats.get(seat).guest; }
    public boolean dealt() { return dealt; }

    @Override public boolean apply(String e) {
        String[] p = e.split("\\|", -1);
        try {
            switch (p[0]) {
                case "holdem": if (game != null || p.length != 2) return false; game = new Holdem(Long.parseLong(p[1])); return true;
                case "sit": {
                    if (game == null || dealt || p.length != 4 || Integer.parseInt(p[3]) != game.seats.size() || game.seats.size() >= 4) return false;
                    int pts = Integer.parseInt(p[2]); if (pts < Holdem.BIG || pts > 1_000_000) pts = Holdem.START;
                    game.sit(p[1], true, HoldemBot.CAREFUL, pts); return true;
                }
                case "bots": {
                    if (game == null || dealt) return false;
                    for (int k = 0; game.seats.size() < 4; k++) game.sit(BOTS[k], false, STYLES[k], Holdem.START);
                    return true;
                }
                case "hand": {
                    if (game == null || game.seats.size() < 2 || (game.hand() > 0 && game.street() != Holdem.Street.DONE)) return false;
                    // a house player out of points is given a fresh 1,000 (the same on every phone)
                    for (Holdem.Player pl : game.seats) if (!pl.guest && pl.stack < Holdem.BIG) pl.stack = Holdem.START;
                    if (!game.startHand()) return false;
                    dealt = true; return true;
                }
                case "act": {
                    if (game == null || p.length != 4 || game.toAct() != Integer.parseInt(p[1])) return false;
                    return game.act(Holdem.Move.valueOf(p[2]), Integer.parseInt(p[3]));
                }
                case "refill": {
                    if (game == null || p.length != 2 || (game.hand() > 0 && game.street() != Holdem.Street.DONE)) return false;
                    Holdem.Player pl = game.seats.get(Integer.parseInt(p[1]));
                    if (!pl.guest || pl.stack >= Holdem.BIG) return false;
                    pl.stack = Holdem.START; return true;
                }
                default: return false;
            }
        } catch (RuntimeException ex) { return false; }
    }

    @Override public String fromGuest(int seat, String move) {
        if (game == null || seat < 1 || seat >= game.seats.size() || isHouse(seat)) return null;
        String[] p = move.split("\\|", -1);
        switch (p[0]) {
            case "act": try { Holdem.Move.valueOf(p.length == 3 ? p[1] : ""); return p[2].matches("\\d{1,7}") ? "act|" + seat + "|" + p[1] + "|" + p[2] : null; } catch (RuntimeException e) { return null; }
            case "hand": return p.length == 1 && dealt ? "hand" : null;
            case "refill": return p.length == 1 ? "refill|" + seat : null;
            default: return null;
        }
    }

    @Override public String seatEvent(String name, String extra) {
        if (game == null || dealt || game.seats.size() >= 4) return null;
        int pts; try { pts = Integer.parseInt(extra); } catch (RuntimeException e) { pts = Holdem.START; }
        return "sit|" + (name.isEmpty() ? "Guest" : name) + "|" + pts + "|" + game.seats.size();
    }
}
