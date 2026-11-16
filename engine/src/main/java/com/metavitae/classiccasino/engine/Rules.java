package com.metavitae.classiccasino.engine;

/**
 * The exact Blackjack rule set (Gate 2 asks for it written out). Standard Las Vegas-style rules, fun points only:
 * no real money, and points can never be exchanged for anything (founder, Nov 16: points route 1, "fun only").
 * There is no dealer person (Addendum 1): "the house" plays by these fixed rules and its cards just appear.
 */
public class Rules {
    /** Six 52-card decks shuffled together. */
    public int decks = 6;
    /** The shoe is reshuffled between rounds once 75% of it has been dealt (the "cut card"). */
    public double penetration = 0.75;
    /** The house stands on every 17, soft 17 included ("S17"). */
    public boolean houseHitsSoft17 = false;
    /** A natural blackjack (first two cards make 21) pays 3 to 2. */
    public int blackjackPaysNum = 3, blackjackPaysDen = 2;
    /** With an ace or a ten-card showing, the house checks for blackjack before anyone plays; if it has one the round ends at once. */
    public boolean housePeeks = true;
    /** Double down on any first two cards: the bet is doubled and exactly one more card comes. */
    public boolean doubleAnyTwo = true;
    /** Doubling is allowed after a split ("DAS"). */
    public boolean doubleAfterSplit = true;
    /** Two cards of the same value (10, J, Q, K all count as ten) can be split, up to 4 hands per player. */
    public int maxHands = 4;
    /** Split aces get exactly one card each and cannot be split again; an ace and a ten after a split is 21, not blackjack. */
    public boolean resplitAces = false;
    /** Not offered: insurance and surrender (two side rules many tables skip; easy to add later). */
    public final boolean insurance = false, surrender = false;
    /** Fun points: everyone starts with 1000; bets from 10 to 500 in steps of 10 (keeps 3:2 payouts whole). */
    public int startPoints = 1000, minBet = 10, maxBet = 500, betStep = 10;

    public String describe() {
        return decks + " decks, reshuffle at " + Math.round(penetration * 100) + "%; house " + (houseHitsSoft17 ? "hits" : "stands on") + " soft 17; "
            + "blackjack pays " + blackjackPaysNum + ":" + blackjackPaysDen + "; house " + (housePeeks ? "peeks" : "does not peek") + " for blackjack; "
            + "double on any two cards" + (doubleAfterSplit ? ", also after a split" : "") + "; split pairs up to " + maxHands + " hands; "
            + "split aces one card each" + (resplitAces ? ", resplit allowed" : ", no resplit") + "; no insurance, no surrender; "
            + "start " + startPoints + " points, bets " + minBet + "-" + maxBet + " in steps of " + betStep + "; ties are a push (bet back).";
    }
}
