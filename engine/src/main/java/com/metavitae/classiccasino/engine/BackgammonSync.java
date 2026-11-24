package com.metavitae.classiccasino.engine;

/**
 * Backgammon on two phones (see {@link Sync}). The host is White in the first game; colours swap each new game.
 * Lines: "bg|seed" (the table: the dice come from it), "sit|name|0|1", "roll|seat", "step|seat|from|to",
 * "resign|seat", "new|seed".
 */
public class BackgammonSync implements Sync.Game {
    public Backgammon game;
    private int seats = 0;
    /** which seat is White (side 0) this game */
    public int whiteSeat = 0;
    public final int[] score = new int[2];
    private boolean counted;

    public int sideOf(int seat) { return seat == whiteSeat ? 0 : 1; }
    public int seatOf(int side) { return side == 0 ? whiteSeat : 1 - whiteSeat; }

    @Override public boolean apply(String e) {
        String[] p = e.split("\\|", -1);
        try {
            switch (p[0]) {
                case "bg": if (game != null || p.length != 2) return false; game = new Backgammon(Long.parseLong(p[1])); seats = 1; return true;
                case "sit": if (game == null || p.length != 4 || Integer.parseInt(p[3]) != seats || seats >= 2) return false; seats++; return true;
                case "roll": {
                    if (game == null || seats < 2 || p.length != 2) return false;
                    int seat = Integer.parseInt(p[1]);
                    // the very first throw decides who starts, so either player may make it
                    if (!game.opening() && sideOf(seat) != game.turn()) return false;
                    return game.roll() && countWin();
                }
                case "step": {
                    if (game == null || p.length != 4 || sideOf(Integer.parseInt(p[1])) != game.turn()) return false;
                    return game.move(Backgammon.step(Integer.parseInt(p[2]), Integer.parseInt(p[3]))) && countWin();
                }
                case "resign": {
                    if (game == null || p.length != 2 || game.phase() == Backgammon.Phase.DONE) return false;
                    game.resign(sideOf(Integer.parseInt(p[1]))); return countWin();
                }
                case "new": {
                    if (game == null || game.phase() != Backgammon.Phase.DONE || p.length != 2) return false;
                    whiteSeat = 1 - whiteSeat; game = new Backgammon(Long.parseLong(p[1])); counted = false; return true;
                }
                default: return false;
            }
        } catch (RuntimeException ex) { return false; }
    }
    private boolean countWin() {
        if (game.phase() == Backgammon.Phase.DONE && !counted) { counted = true; score[seatOf(game.winner())] += game.worth(); }
        return true;
    }

    @Override public String fromGuest(int seat, String move) {
        if (seat != 1) return null;
        String[] p = move.split("\\|", -1);
        switch (p[0]) {
            case "roll": return p.length == 1 ? "roll|1" : null;
            case "step": return p.length == 3 && p[1].matches("\\d{1,2}") && p[2].matches("\\d{1,2}") ? "step|1|" + p[1] + "|" + p[2] : null;
            case "resign": return p.length == 1 ? "resign|1" : null;
            case "new": return p.length == 2 && p[1].matches("-?\\d{1,19}") ? "new|" + p[1] : null;
            default: return null;
        }
    }

    @Override public String seatEvent(String name, String extra) { return seats >= 2 ? null : "sit|" + (name.isEmpty() ? "Guest" : name) + "|0|" + seats; }
}
