package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Go Fish. Ask someone for a rank you hold; collect all four to make a book.
 * Getting what you asked for, from them or from the pond, earns another go.
 * Anyone who runs out of cards picks up five more while the pond lasts.
 */
final class GoFish extends Game {

    private static final long serialVersionUID = 1;
    private static final long ASK_PAUSE = 2000;

    final LinkedHashMap<Integer, ArrayList<Integer>> hands = new LinkedHashMap<>();
    final LinkedHashMap<Integer, ArrayList<Integer>> books = new LinkedHashMap<>();
    /** Cards each player has just picked up, so their phone can point them out. */
    private final LinkedHashMap<Integer, ArrayList<Integer>> fresh = new LinkedHashMap<>();
    final ArrayList<Integer> pond;
    private int turn;
    String phase = "turn";               // turn, asking
    private int asked, rank;
    private long wakeAt;
    private int lastFrom, lastTo, lastRank, lastGot;
    private String lastResult = "";      // got, fish, lucky

    GoFish(List<Integer> players, Random rng) {
        super(rng);
        pond = Cards.shuffledDeck(rng);
        int each = players.size() <= 3 ? 7 : 5;
        for (int id : players) {
            hands.put(id, new ArrayList<>());
            books.put(id, new ArrayList<>());
            fresh.put(id, new ArrayList<>());
        }
        for (int i = 0; i < each; i++) {
            for (List<Integer> h : hands.values()) h.add(Cards.draw(pond));
        }
        settle();
        for (List<Integer> f : fresh.values()) f.clear();
        turn = players.get(rng.nextInt(players.size()));
        if (hands.get(turn).isEmpty()) nextTurn();
    }

    @Override
    String key() {
        return "gofish";
    }

    @Override
    void act(int player, Map<String, String> in, long now) {
        if (over || !phase.equals("turn") || turn != player) throw new Rejected("It isn't your turn.");
        int who = number(in, "who"), want = number(in, "rank");
        if (who == player || !hands.containsKey(who)) throw new Rejected("Choose someone to ask.");
        if (hands.get(who).isEmpty()) throw new Rejected("They have no cards left.");
        if (count(player, want) == 0) throw new Rejected("You can only ask for a rank you're holding.");
        asked = who;
        rank = want;
        phase = "asking";
        lastFrom = player;
        lastTo = who;
        lastRank = want;
        lastGot = 0;
        lastResult = "";
        wakeAt = now + ASK_PAUSE;
    }

    private int count(int player, int want) {
        int n = 0;
        for (int c : hands.get(player)) if (Cards.rank(c) == want) n++;
        return n;
    }

    @Override
    boolean tick(long now) {
        if (over || !phase.equals("asking") || now < wakeAt) return false;
        phase = "turn";
        for (List<Integer> f : fresh.values()) f.clear();
        List<Integer> mine = hands.get(turn), theirs = hands.get(asked);
        boolean again;
        List<Integer> got = new ArrayList<>();
        for (int c : theirs) if (Cards.rank(c) == rank) got.add(c);
        if (!got.isEmpty()) {
            theirs.removeAll(got);
            mine.addAll(got);
            fresh.get(turn).addAll(got);
            lastResult = "got";
            lastGot = got.size();
            again = true;
        } else {
            again = false;
            lastResult = "fish";
            if (!pond.isEmpty()) {
                int c = Cards.draw(pond);
                mine.add(c);
                fresh.get(turn).add(c);
                again = Cards.rank(c) == rank;
                if (again) lastResult = "lucky";
            }
        }
        settle();
        if (!over && (!again || hands.get(turn).isEmpty())) nextTurn();
        return true;
    }

    /** Lays down finished books, tops up empty hands, and spots the end of the game. */
    private void settle() {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int id : hands.keySet()) {
                List<Integer> h = hands.get(id);
                for (int r = 2; r <= 14; r++) {
                    if (count(id, r) < 4) continue;
                    final int done = r;
                    h.removeIf(c -> Cards.rank(c) == done);
                    fresh.get(id).removeIf(c -> Cards.rank(c) == done);
                    books.get(id).add(r);
                    changed = true;
                }
                if (h.isEmpty() && !pond.isEmpty()) {
                    for (int i = 0; i < 5 && !pond.isEmpty(); i++) {
                        int c = Cards.draw(pond);
                        h.add(c);
                        fresh.get(id).add(c);
                    }
                    changed = true;
                }
            }
        }
        boolean empty = pond.isEmpty();
        for (List<Integer> h : hands.values()) empty &= h.isEmpty();
        if (empty) finish(leaders());
    }

    private void nextTurn() {
        List<Integer> ids = seated();
        int at = ids.indexOf(turn);
        for (int i = 1; i <= ids.size(); i++) {
            int id = ids.get((at + i) % ids.size());
            if (!hands.get(id).isEmpty()) {
                turn = id;
                return;
            }
        }
    }

    @Override
    List<Integer> seated() {
        return new ArrayList<>(hands.keySet());
    }

    @Override
    int turn() {
        return over || !phase.equals("turn") ? 0 : turn;
    }

    @Override
    void autoPlay(long now) {
        if (turn() == 0) return;
        List<Integer> mine = hands.get(turn), others = new ArrayList<>();
        for (int id : hands.keySet()) if (id != turn && !hands.get(id).isEmpty()) others.add(id);
        Map<String, String> in = new LinkedHashMap<>();
        in.put("rank", "" + Cards.rank(mine.get(rng.nextInt(mine.size()))));
        in.put("who", "" + others.get(rng.nextInt(others.size())));
        act(turn, in, now);
    }

    @Override
    void leave(int player, long now) {
        if (!hands.containsKey(player)) return;
        if (phase.equals("asking") && (player == turn || player == asked)) phase = "turn";
        lastResult = "";
        lastFrom = 0;
        if (turn == player) nextTurn();
        pond.addAll(hands.remove(player));
        books.remove(player);
        fresh.remove(player);
        Collections.shuffle(pond, rng);
        if (over) return;
        if (hands.size() <= 1) {
            finish(seated());
            return;
        }
        settle();
        if (!over && (!hands.containsKey(turn) || hands.get(turn).isEmpty())) {
            turn = seated().get(0);
            if (hands.get(turn).isEmpty()) nextTurn();
        }
    }

    @Override
    List<Integer> leaders() {
        List<Integer> scores = new ArrayList<>();
        for (List<Integer> b : books.values()) scores.add(b.size());
        return best(seated(), scores);
    }

    @Override
    Map<String, Object> publicView() {
        List<Object> list = new ArrayList<>();
        for (int id : hands.keySet()) {
            list.add(Json.obj("id", id, "count", hands.get(id).size(), "books", books.get(id)));
        }
        return Json.obj("seats", list, "pond", pond.size(), "phase", phase,
                "last", lastFrom == 0 ? null : Json.obj("from", lastFrom, "to", lastTo,
                        "rank", lastRank, "result", lastResult, "got", lastGot));
    }

    @Override
    Map<String, Object> privateView(int player) {
        if (!hands.containsKey(player)) throw new Rejected("You're not in this game.");
        List<Integer> sorted = new ArrayList<>(hands.get(player));
        Collections.sort(sorted, (a, b) -> Cards.rank(a) != Cards.rank(b)
                ? Cards.rank(a) - Cards.rank(b) : a - b);
        return Json.obj("cards", Cards.codes(sorted), "fresh", Cards.codes(fresh.get(player)));
    }
}
