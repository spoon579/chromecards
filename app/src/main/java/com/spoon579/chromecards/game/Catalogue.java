package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Every game on offer, with the choices that can be made before it starts. */
final class Catalogue {

    static final class Option {
        final String key, label;
        final int[] values;
        final String[] names;
        final int normal;

        Option(String key, String label, int normal, int[] values, String... names) {
            this.key = key;
            this.label = label;
            this.normal = normal;
            this.values = values;
            this.names = names;
        }
    }

    static final class Entry {
        final String key, name, blurb;
        final int min, max;
        final Option[] options;

        Entry(String key, String name, int min, int max, String blurb, Option... options) {
            this.key = key;
            this.name = name;
            this.min = min;
            this.max = max;
            this.blurb = blurb;
            this.options = options;
        }

        /** Why it can't start with this many people, or nothing if it can. */
        String problem(int here) {
            if (here < min) return "Needs " + min + (min == 1 ? " player" : " players") + " or more";
            if (here > max) return "Takes up to " + max + " players";
            return "";
        }
    }

    private static final Option CHIPS = new Option("chips", "Starting chips", 1000,
            new int[]{500, 1000, 2000}, "500", "1,000", "2,000");

    static final Entry[] GAMES = {
            new Entry("holdem", "Texas Hold'em", 2, 10, "No-limit poker until one player has all the chips.", CHIPS,
                    new Option("level", "Blinds go up", 10, new int[]{5, 10, 0}, "Every 5 hands", "Every 10 hands", "Never")),
            new Entry("blackjack", "Blackjack", 1, 7, "Everyone against the dealer. Furthest ahead at the end wins.", CHIPS,
                    new Option("rounds", "Rounds", 10, new int[]{10, 20, 0}, "10", "20", "No limit")),
            new Entry("liarsdice", "Liar's Dice", 2, 8, "Bid on what's under all the cups, and catch the bluffers.",
                    new Option("wild", "Ones are wild", 1, new int[]{1, 0}, "Yes", "No")),
            new Entry("wordspies", "Word Spies", 4, 10, "Two teams race to find their words from one-word clues."),
            new Entry("eights", "Crazy Eights", 2, 8, "Match the suit or number and get rid of your cards. Eights are wild.",
                    new Option("actions", "Action cards", 1, new int[]{1, 0}, "On", "Off"),
                    new Option("target", "Play to", 100, new int[]{0, 100, 200}, "One round", "100 points", "200 points")),
            new Entry("hearts", "Hearts", 3, 5, "Dodge the hearts and the queen of spades. Lowest score wins.",
                    new Option("target", "Play to", 100, new int[]{50, 100}, "50 points", "100 points")),
            new Entry("gofish", "Go Fish", 2, 8, "Ask for cards you hold and collect all four of a rank."),
            new Entry("snap", "Snap", 2, 10, "First to hit Snap on a matching pair takes the pile."),
    };

    private Catalogue() {
    }

    static Entry find(String key) {
        for (Entry e : GAMES) if (e.key.equals(key)) return e;
        return null;
    }

    /** The value chosen for an option, or its usual one. */
    static int value(Entry e, Option o, Map<String, Integer> chosen) {
        Integer v = chosen.get(e.key + "." + o.key);
        return v != null && allowed(o, v) ? v : o.normal;
    }

    static boolean allowed(Option o, int value) {
        for (int v : o.values) if (v == value) return true;
        return false;
    }

    static Game create(Entry e, List<Integer> ids, Map<String, Integer> chosen, Random random, long now) {
        int[] v = new int[2];
        for (int i = 0; i < e.options.length; i++) v[i] = value(e, e.options[i], chosen);
        switch (e.key) {
            case "holdem": return new Holdem(ids, v[0], v[1], random, now);
            case "blackjack": return new Blackjack(ids, v[0], v[1], random);
            case "liarsdice": return new LiarsDice(ids, v[0] == 1, random);
            case "wordspies": return new WordSpies(ids, random);
            case "eights": return new CrazyEights(ids, v[0] == 1, v[1], random);
            case "hearts": return new Hearts(ids, v[0], random);
            case "gofish": return new GoFish(ids, random);
            default: return new Snap(ids, random);
        }
    }

    /** What the lobby shows on the TV and phones. */
    static Map<String, Object> view(Entry chosen, Map<String, Integer> options, int here) {
        List<Object> games = new ArrayList<>(), opts = new ArrayList<>();
        for (Entry e : GAMES) games.add(Json.obj("key", e.key, "name", e.name));
        for (Option o : chosen.options) {
            List<Object> choices = new ArrayList<>();
            for (int i = 0; i < o.values.length; i++) {
                choices.add(Json.obj("value", o.values[i], "name", o.names[i]));
            }
            opts.add(Json.obj("key", o.key, "label", o.label, "value", value(chosen, o, options), "choices", choices));
        }
        return Json.obj("games", games, "choice", chosen.key, "blurb", chosen.blurb, "options", opts,
                "problem", chosen.problem(here));
    }
}
