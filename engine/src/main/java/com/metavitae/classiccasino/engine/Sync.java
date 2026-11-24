package com.metavitae.classiccasino.engine;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Playing one table on several phones (founder, Nov 23: "a way to play it with others through their own devices").
 *
 * The HOST's phone runs the game. Every step of the game is one short line (an "event": "bet|1|100", "deal",
 * "act|1|HIT"...), kept in order in the host's list. Friends' phones keep the same game by playing the same lines in
 * the same order: the shoe/deck is shuffled from a seed that is the table's first line, so they end up with exactly
 * the host's cards.
 *
 * What a friend's phone may send is tiny and checked: "join" with a name, "do" with ONE move of its own seat, and
 * "got up to line N". The host never takes an event from a friend as it is: it asks the game to turn the move into
 * that friend's own seat's event ({@link Game#fromGuest}), so nobody can move for another seat, and a move that is not
 * allowed right now is simply refused. Everything that does not read right is dropped. (The link around this seals
 * every message with the table's key from the QR code: see Kithe Link's Seal.)
 *
 * Messages may be lost on Wi-Fi, so the host keeps sending each friend the lines it has not confirmed, and a friend
 * keeps sending its move until it sees it was used. No phone code here: plain Java, checked on the computer (SyncTests).
 */
public class Sync {
    /** The game behind the table (Blackjack, Chess...). */
    public interface Game {
        /** play one event; false = not allowed now (the host then does not keep it) */
        boolean apply(String event);
        /** host: turn a friend's move into an event for its own seat, or null when it is not allowed */
        String fromGuest(int seat, String move);
        /** host: a friend asks to sit; the event that seats them (e.g. "sit|Ana|1000"), or null when the table is full */
        String seatEvent(String name, String extra);
    }
    /** How messages leave this phone (Kithe Link in the app, a fake link in the checks). to = peer id, or 0 = the host. */
    public interface Out { void send(long to, byte[] message); }

    public static final int MAX_GUESTS = 5;
    public static final int MAX_MESSAGE = 1700;
    private static final int MAX_NAME = 14;
    private static final int MAX_EVENT = 120;

    public final boolean host;
    private final Game game;
    private final Out out;
    private final List<String> log = new ArrayList<>();

    // ---------------- host side
    private static class Guest { int seat = -1; String name = ""; int acked = -1; long lastAid = 0; long heard; }
    private final Map<Long, Guest> guests = new LinkedHashMap<>();

    // ---------------- guest side
    private String myName = "", myExtra = "";
    private int mySeat = -1;
    private String gameName = "";
    private long aidNext = 1, pendingAid = 0, hostLastAid = 0;
    private String pending;
    /** moves made while one is still on its way (quick chip taps): sent one after another, in order */
    private final java.util.ArrayDeque<String> queued = new java.util.ArrayDeque<>();
    private long hostHeard;
    private boolean refused;
    private String refusedWhy = "";

    private Sync(boolean host, Game game, Out out) { this.host = host; this.game = game; this.out = out; }

    /** The host's table. [first] = the opening events (the seed, the host's own seat). */
    public static Sync host(Game game, Out out, String gameName, String... first) {
        Sync s = new Sync(true, game, out); s.gameName = clean(gameName, 20);
        for (String e : first) s.hostDo(e);
        return s;
    }
    /** A friend's phone, joining with a name and something the game wants to know (e.g. the points it brings). */
    public static Sync guest(Game game, Out out, String name, String extra) {
        Sync s = new Sync(false, game, out); s.myName = clean(name, MAX_NAME); s.myExtra = clean(extra, 20);
        return s;
    }

    public List<String> log() { return Collections.unmodifiableList(log); }
    public int seat() { return host ? 0 : mySeat; }
    public boolean joined() { return host || mySeat >= 0; }
    public boolean refused() { return refused; }
    public String refusedWhy() { return refusedWhy; }
    public String gameName() { return gameName; }
    /** guest: a move sent and not yet used by the host */
    public boolean waiting() { return pending != null; }
    /** guest: forget moves not yet sent (e.g. the turn moved on) */
    public void dropQueued() { queued.clear(); }
    public long hostSilentMs(long now) { return host ? 0 : (hostHeard == 0 ? 0 : now - hostHeard); }

    /** host: the friends at the table: seat -> name */
    public Map<Integer, String> guestSeats() {
        Map<Integer, String> m = new LinkedHashMap<>();
        for (Guest g : guests.values()) if (g.seat >= 0) m.put(g.seat, g.name);
        return m;
    }
    /** host: how long since a seat's phone was heard (ms), or -1 for the host's own seat / nobody there */
    public long seatSilentMs(int seat, long now) {
        for (Guest g : guests.values()) if (g.seat == seat) return now - g.heard;
        return -1;
    }

    // ------------------------------------------------------------------ doing things
    /** host: play an event of its own (deal, its own moves, a stand for a friend whose phone went quiet...) */
    public boolean hostDo(String event) {
        if (!host || event == null || event.length() > MAX_EVENT || event.indexOf('\n') >= 0) return false;
        if (!game.apply(event)) return false;
        log.add(event);
        return true;
    }
    /** guest: one move of its own seat (e.g. "act|HIT"). It is applied when it comes back from the host. */
    public boolean guestDo(String move) {
        if (host || mySeat < 0 || move == null || move.length() > MAX_EVENT || move.indexOf('\n') >= 0) return false;
        if (pending != null) { if (queued.size() >= 20) return false; queued.add(move); return true; }
        pending = move; pendingAid = aidNext++;
        sendPending();
        return true;
    }
    /** what the host's phone does with its own seat, and a friend's phone with its: one call for both */
    public boolean doMine(String hostEvent, String guestMove) { return host ? hostDo(hostEvent) : guestDo(guestMove); }

    // ------------------------------------------------------------------ the clock (about 3 times a second)
    public void tick(long now) {
        if (host) {
            for (Map.Entry<Long, Guest> e : guests.entrySet()) if (e.getValue().seat >= 0) sendLines(e.getKey(), e.getValue());
        } else {
            if (refused) return;
            if (mySeat < 0) send(0, "J\n" + myName + "\n" + myExtra);
            else { send(0, "K\n" + (log.size() - 1)); if (pending != null) sendPending(); }
        }
    }

    private void sendPending() { if (pending != null) send(0, "A\n" + pendingAid + "\n" + pending); }

    private void sendLines(long to, Guest g) {
        StringBuilder sb = new StringBuilder("E\n").append(g.acked + 1).append('\n').append(g.lastAid);
        for (int i = g.acked + 1; i < log.size(); i++) {
            String e = log.get(i);
            if (sb.length() + e.length() + 1 > MAX_MESSAGE) break;
            sb.append('\n').append(e);
        }
        send(to, sb.toString());
    }

    private void send(long to, String s) { out.send(to, s.getBytes(StandardCharsets.UTF_8)); }

    // ------------------------------------------------------------------ what arrives
    /** A message from the link. [from] = the sender's peer id. Anything that does not read right is dropped. */
    public void onMessage(long from, byte[] bytes, long now) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_MESSAGE + 200) return;
        String[] p;
        try { p = new String(bytes, StandardCharsets.UTF_8).split("\n", -1); } catch (RuntimeException e) { return; }
        try {
            if (host) hostGot(from, p, now); else guestGot(p, now);
        } catch (RuntimeException e) { /* a broken message: dropped */ }
    }

    private void hostGot(long from, String[] p, long now) {
        switch (p[0]) {
            case "J": {
                if (p.length != 3) return;
                Guest g = guests.get(from);
                if (g == null) {
                    if (guests.size() >= MAX_GUESTS * 2) return;     // nobody floods the host's memory
                    g = new Guest(); guests.put(from, g);
                }
                g.heard = now;
                if (g.seat < 0) {
                    int seated = 0; for (Guest o : guests.values()) if (o.seat >= 0) seated++;
                    String ev = seated >= MAX_GUESTS ? null : game.seatEvent(clean(p[1], MAX_NAME), clean(p[2], 20));
                    if (ev == null || !hostDo(ev)) { send(from, "X\nfull"); guests.remove(from); return; }
                    g.seat = seatOf(ev); g.name = clean(p[1], MAX_NAME);
                    if (g.seat < 0) { send(from, "X\nfull"); guests.remove(from); return; }
                }
                send(from, "W\n" + g.seat + "\n" + gameName);
                sendLines(from, g);
                break;
            }
            case "K": {
                Guest g = guests.get(from); if (g == null || g.seat < 0 || p.length != 2) return;
                int n = Integer.parseInt(p[1]);
                if (n >= -1 && n < log.size() && n > g.acked) g.acked = n;
                g.heard = now;
                break;
            }
            case "A": {
                Guest g = guests.get(from); if (g == null || g.seat < 0 || p.length != 3) return;
                g.heard = now;
                long aid = Long.parseLong(p[1]);
                if (aid <= g.lastAid) { sendLines(from, g); return; }   // already used (or refused): just remind it
                if (p[2].length() > MAX_EVENT) return;
                String ev = game.fromGuest(g.seat, p[2]);
                g.lastAid = aid;                                           // used or refused, it is answered either way
                if (ev != null) hostDo(ev);
                sendLines(from, g);
                break;
            }
            default: // nothing else is listened to
        }
    }

    /** "sit|name|points" style events name the seat at the end when the game adds it ("sit|Ana|1000|2") */
    private static int seatOf(String ev) {
        int k = ev.lastIndexOf('|');
        try { return Integer.parseInt(ev.substring(k + 1)); } catch (RuntimeException e) { return -1; }
    }

    private void guestGot(String[] p, long now) {
        switch (p[0]) {
            case "W": {
                if (p.length < 3) return;
                int s = Integer.parseInt(p[1]); if (s < 1 || s > MAX_GUESTS + 1) return;
                mySeat = s; gameName = clean(p[2], 20); hostHeard = now;
                break;
            }
            case "X": refused = true; refusedWhy = p.length > 1 ? clean(p[1], 20) : ""; break;
            case "E": {
                if (mySeat < 0 || p.length < 3) return;
                hostHeard = now;
                int from = Integer.parseInt(p[1]);
                long lastAid = Long.parseLong(p[2]);
                for (int i = 3; i < p.length; i++) {
                    int seq = from + (i - 3);
                    if (seq < log.size()) continue;               // had it
                    if (seq > log.size()) break;                  // a gap: wait for the host to resend
                    String e = p[i];
                    if (e.length() > MAX_EVENT || !game.apply(e)) { refused = true; refusedWhy = "out of step"; return; }
                    log.add(e);
                }
                if (lastAid > hostLastAid) hostLastAid = lastAid;
                if (pending != null && hostLastAid >= pendingAid) {
                    pending = null;
                    if (!queued.isEmpty()) { pending = queued.poll(); pendingAid = aidNext++; sendPending(); }
                }
                send(0, "K\n" + (log.size() - 1));
                break;
            }
            default:
        }
    }

    /** a name or word as it may travel: letters, digits, spaces and a few marks, no separators */
    public static String clean(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length() && b.length() < max; i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '.' || c == '\'') b.append(c);
        }
        return b.toString().trim();
    }
}
