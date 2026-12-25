package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Two teams and 25 words. Each team's clue-giver can see which words are theirs
 * and gives a one-word clue and a number; their team taps the words it points to.
 * One word is a trap that loses the game on the spot.
 */
final class WordSpies extends Game {

    private static final long serialVersionUID = 1;
    static final int SIZE = 25, NOBODY = 2, TRAP = 3;
    static final int NO_LIMIT = 10;

    /** Each player's team, 0 or 1, in the order they sat down. */
    final LinkedHashMap<Integer, Integer> teams = new LinkedHashMap<>();
    final int[] givers = new int[2];                // player ids; 0 when a team has none
    final String[] words = new String[SIZE];
    final int[] kinds = new int[SIZE];              // 0 or 1 for a team, else NOBODY or TRAP
    final boolean[] shown = new boolean[SIZE];
    String phase = "setup";                         // setup, clue, guess
    int side;
    private String clue = "";
    private int number, left, guesses;
    private int lastWord = -1, lastPlayer;
    private final ArrayList<Object> clues = new ArrayList<>();

    WordSpies(List<Integer> players, Random rng) {
        super(rng);
        List<Integer> mixed = new ArrayList<>(players);
        Collections.shuffle(mixed, rng);
        for (int id : players) teams.put(id, mixed.indexOf(id) % 2);
        givers[0] = mixed.get(0);
        givers[1] = mixed.get(1);

        List<String> all = new ArrayList<>(Words.ALL);
        Collections.shuffle(all, rng);
        side = rng.nextInt(2);
        List<Integer> key = new ArrayList<>();
        for (int i = 0; i < 9; i++) key.add(side);          // whoever goes first has one more to find
        for (int i = 0; i < 8; i++) key.add(1 - side);
        for (int i = 0; i < 7; i++) key.add(NOBODY);
        key.add(TRAP);
        Collections.shuffle(key, rng);
        for (int i = 0; i < SIZE; i++) {
            words[i] = all.get(i);
            kinds[i] = key.get(i);
        }
    }

    @Override
    String key() {
        return "wordspies";
    }

    private List<Integer> members(int team) {
        List<Integer> out = new ArrayList<>();
        for (int id : teams.keySet()) if (teams.get(id) == team) out.add(id);
        return out;
    }

    private boolean ready() {
        return givers[0] != 0 && givers[1] != 0 && members(0).size() > 1 && members(1).size() > 1;
    }

    int remaining(int team) {
        int n = 0;
        for (int i = 0; i < SIZE; i++) if (kinds[i] == team && !shown[i]) n++;
        return n;
    }

    @Override
    void act(int player, Map<String, String> in, long now) {
        String move = String.valueOf(in.get("move"));
        int team = teams.get(player);
        if (phase.equals("setup")) {
            if (!move.equals("team")) throw new Rejected("Pick the teams first.");
            int to = number(in, "team") == 0 ? 0 : 1;
            if (givers[team] == player) givers[team] = 0;
            teams.put(player, to);
            if ("1".equals(in.get("giver"))) givers[to] = player;
            return;
        }
        if (over || team != side) throw new Rejected("It's the other team's turn.");
        boolean giver = givers[team] == player;
        if (move.equals("clue") && phase.equals("clue")) {
            if (!giver) throw new Rejected("Only your clue-giver can do that.");
            giveClue(String.valueOf(in.get("word")), number(in, "number"));
        } else if (move.equals("guess") && phase.equals("guess")) {
            if (giver) throw new Rejected("Your team does the guessing.");
            guess(player, number(in, "word"));
        } else if (move.equals("stop") && phase.equals("guess")) {
            if (giver) throw new Rejected("Your team decides when to stop.");
            if (guesses == 0) throw new Rejected("Make at least one guess first.");
            endTurn();
        } else {
            throw new Rejected("You can't do that just now.");
        }
    }

    private void giveClue(String word, int n) {
        word = word.trim().toUpperCase(Locale.ROOT);
        if (word.isEmpty()) throw new Rejected("Type a clue first.");
        if (word.contains(" ")) throw new Rejected("Clues are one word only.");
        if (word.length() > 18 || !word.matches("[\\p{L}\\p{N}'’-]+")) throw new Rejected("That isn't a word.");
        if (n < 0 || n > NO_LIMIT) throw new Rejected("Choose how many words it's for.");
        for (int i = 0; i < SIZE; i++) {
            if (!shown[i] && (word.contains(words[i]) || words[i].contains(word) && word.length() > 2)) {
                throw new Rejected("That's too close to " + words[i] + ", which is on the board.");
            }
        }
        clue = word;
        number = n;
        left = n == 0 || n == NO_LIMIT ? SIZE : n + 1;
        guesses = 0;
        lastWord = -1;
        clues.add(new LinkedHashMap<>(Json.obj("team", side, "word", word, "number", n)));
        phase = "guess";
    }

    private void guess(int player, int at) {
        if (at < 0 || at >= SIZE || shown[at]) throw new Rejected("Choose a word that's still covered.");
        shown[at] = true;
        guesses++;
        lastWord = at;
        lastPlayer = player;
        if (kinds[at] == TRAP) {
            finish(members(1 - side));
            return;
        }
        for (int t = 0; t < 2; t++) {
            if (remaining(t) == 0) {
                finish(members(t));
                return;
            }
        }
        if (kinds[at] != side || --left == 0) endTurn();
    }

    private void endTurn() {
        side = 1 - side;
        clue = "";
        phase = "clue";
    }

    @Override
    String nextLabel() {
        return phase.equals("setup") && ready() ? "Start with these teams" : "";
    }

    @Override
    void proceed(long now) {
        phase = "clue";
    }

    @Override
    boolean tick(long now) {
        return false;
    }

    @Override
    List<Integer> seated() {
        return new ArrayList<>(teams.keySet());
    }

    /** The clue-giver, or the guesser when a team has just the one. */
    @Override
    int turn() {
        if (over || phase.equals("setup")) return 0;
        if (phase.equals("clue")) return givers[side];
        List<Integer> team = members(side);
        team.remove((Integer) givers[side]);
        return team.size() == 1 ? team.get(0) : 0;
    }

    /** Nobody can guess for someone who is away, so their team misses the turn. */
    @Override
    void autoPlay(long now) {
        if (turn() != 0) endTurn();
    }

    @Override
    void leave(int player, long now) {
        if (over || !teams.containsKey(player)) return;
        int team = teams.remove(player);
        if (givers[team] == player) givers[team] = 0;
        if (phase.equals("setup") ? teams.size() < 4 : members(team).size() < 2) {
            abandoned = true;
            message = "There aren't enough players left for Word Spies";
            finish(new ArrayList<>());
        } else if (givers[team] == 0 && !phase.equals("setup")) {
            givers[team] = members(team).get(0);
        }
    }

    @Override
    List<Integer> leaders() {
        int a = remaining(0), b = remaining(1);
        return a == b ? seated() : members(a < b ? 0 : 1);
    }

    @Override
    Map<String, Object> publicView() {
        List<Object> list = new ArrayList<>(), grid = new ArrayList<>();
        for (int id : teams.keySet()) {
            list.add(Json.obj("id", id, "team", teams.get(id), "giver", givers[teams.get(id)] == id));
        }
        // The key is only sent for words that have been guessed, until the game ends.
        if (!phase.equals("setup")) {
            for (int i = 0; i < SIZE; i++) {
                grid.add(Json.obj("word", words[i], "kind", shown[i] || over ? kinds[i] : -1, "shown", shown[i]));
            }
        }
        return Json.obj("seats", list, "grid", grid, "phase", phase, "side", side, "clue", clue,
                "number", number, "left", left, "guesses", guesses, "lastWord", lastWord, "lastPlayer", lastPlayer,
                "clues", new ArrayList<>(clues), "remaining", java.util.Arrays.asList(remaining(0), remaining(1)));
    }

    @Override
    Map<String, Object> privateView(int player) {
        int team = teams.get(player);
        boolean giver = givers[team] == player;
        List<Integer> key = new ArrayList<>();
        if (giver && !phase.equals("setup")) for (int k : kinds) key.add(k);
        return Json.obj("team", team, "giver", giver, "key", key);
    }
}
