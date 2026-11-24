package com.metavitae.classiccasino.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Domino on 2-4 phones (see {@link Sync}). Seats sit while the table waits; the host starts the match
 * ("start|seed"), and from then on each player plays only on their own turn.
 * Lines: "domino", "sit|name|0|n", "start|seed", "play|seat|tile|L/R", "draw|seat", "pass|seat", "next", "again|seed".
 */
public class DominoSync implements Sync.Game {
    public Domino game;
    public final List<String> seated = new ArrayList<>();
    private boolean table;
    public static final int TARGET = 100;

    @Override public boolean apply(String e) {
        String[] p = e.split("\\|", -1);
        try {
            switch (p[0]) {
                case "domino": if (table) return false; table = true; return true;
                case "sit": {
                    if (!table || game != null || p.length != 4 || Integer.parseInt(p[3]) != seated.size() || seated.size() >= 4) return false;
                    seated.add(p[1]); return true;
                }
                case "start": case "again": {
                    if (p.length != 2 || seated.size() < 2) return false;
                    if (p[0].equals("start") && game != null) return false;
                    if (p[0].equals("again") && (game == null || game.phase() != Domino.Phase.MATCH_OVER)) return false;
                    game = new Domino(Long.parseLong(p[1]), TARGET, seated.toArray(new String[0])); return true;
                }
                case "play": {
                    if (game == null || p.length != 4 || Integer.parseInt(p[1]) != game.turn()) return false;
                    return game.play(Integer.parseInt(p[2]), p[3].equals("L"));
                }
                case "draw": return game != null && p.length == 2 && Integer.parseInt(p[1]) == game.turn() && game.draw();
                case "pass": return game != null && p.length == 2 && Integer.parseInt(p[1]) == game.turn() && game.pass();
                case "next": return game != null && game.nextHand();
                default: return false;
            }
        } catch (RuntimeException ex) { return false; }
    }

    @Override public String fromGuest(int seat, String move) {
        if (seat < 1 || seat > 3) return null;
        String[] p = move.split("\\|", -1);
        switch (p[0]) {
            case "play": return p.length == 3 && p[1].matches("\\d{1,2}") && (p[2].equals("L") || p[2].equals("R")) ? "play|" + seat + "|" + p[1] + "|" + p[2] : null;
            case "draw": return p.length == 1 ? "draw|" + seat : null;
            case "pass": return p.length == 1 ? "pass|" + seat : null;
            case "next": return p.length == 1 ? "next" : null;
            default: return null;
        }
    }

    @Override public String seatEvent(String name, String extra) { return game != null || seated.size() >= 4 ? null : "sit|" + (name.isEmpty() ? "Guest" : name) + "|0|" + seated.size(); }
}
