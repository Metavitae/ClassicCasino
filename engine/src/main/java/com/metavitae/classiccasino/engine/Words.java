package com.metavitae.classiccasino.engine;

/** Diary lines read right when the player is "You" (founder's diary, Nov 23: "You folds", "You puts"). */
final class Words {
    private Words() {}
    static String you(String line) {
        if (!line.startsWith("You ")) return line;
        int e = line.indexOf(' ', 4); String verb = e < 0 ? line.substring(4) : line.substring(4, e); String rest = e < 0 ? "" : line.substring(e);
        String v;
        switch (verb) {
            case "goes": v = "go"; break;
            case "has": v = "have"; break;
            case "is": v = "are"; break;
            case "does": v = "do"; break;
            default: v = verb.endsWith("es") && (verb.endsWith("shes") || verb.endsWith("ches") || verb.endsWith("xes")) ? verb.substring(0, verb.length() - 2)
                       : verb.endsWith("s") && verb.length() > 2 ? verb.substring(0, verb.length() - 1) : verb;
        }
        return "You " + v + rest;
    }
}
