package com.metavitae.classiccasino.engine;

/**
 * Chess on two phones (see {@link Sync}): the host and one friend. The host plays White in the first game; each new
 * game the colours swap. Lines: "chess" (the table), "sit|name|0|1", "move|seat|e2e4", "resign|seat", "new".
 */
public class ChessSync implements Sync.Game {
    public Chess game;
    private boolean table;
    private int seats = 0;
    /** which seat plays White this game */
    public int whiteSeat = 0;
    public int games = 0;

    public int colourOf(int seat) { return seat == whiteSeat ? Chess.WHITE : Chess.BLACK; }

    @Override public boolean apply(String e) {
        String[] p = e.split("\\|", -1);
        try {
            switch (p[0]) {
                case "chess": if (table) return false; table = true; game = new Chess(); seats = 1; games = 1; return true;
                case "sit": if (!table || p.length != 4 || Integer.parseInt(p[3]) != seats || seats >= 2) return false; seats++; return true;
                case "move": {
                    if (game == null || p.length != 3 || seats < 2) return false;
                    int seat = Integer.parseInt(p[1]);
                    if (colourOf(seat) != game.side()) return false;
                    return game.play(p[2]);
                }
                case "resign": {
                    if (game == null || p.length != 2 || game.over()) return false;
                    game.resign(colourOf(Integer.parseInt(p[1]))); return true;
                }
                case "new": if (game == null || !game.over()) return false; whiteSeat = 1 - whiteSeat; game = new Chess(); games++; return true;
                default: return false;
            }
        } catch (RuntimeException ex) { return false; }
    }

    @Override public String fromGuest(int seat, String move) {
        if (seat != 1) return null;
        String[] p = move.split("\\|", -1);
        switch (p[0]) {
            case "move": return p.length == 2 && p[1].matches("[a-h][1-8][a-h][1-8][nbrq]?") ? "move|1|" + p[1] : null;
            case "resign": return p.length == 1 ? "resign|1" : null;
            case "new": return p.length == 1 ? "new" : null;
            default: return null;
        }
    }

    @Override public String seatEvent(String name, String extra) { return seats >= 2 ? null : "sit|" + (name.isEmpty() ? "Guest" : name) + "|0|" + seats; }
}
