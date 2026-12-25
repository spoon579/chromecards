package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Crazy Eights. Match the top card's suit or rank; an eight goes on anything and
 * names a suit. With action cards on, a two makes the next player pick up two and
 * miss a turn, a queen skips them, and an ace turns play around.
 */
final class CrazyEights extends Game {

    private static final long serialVersionUID = 1;
    private static final String SUITS = "CDHS";

    final List<Integer> ids;
    final LinkedHashMap<Integer, ArrayList<Integer>> hands = new LinkedHashMap<>();
    final LinkedHashMap<Integer, Integer> scores = new LinkedHashMap<>();
    private final boolean actions;
    private final int target;               // 0 = a single round
    ArrayList<Integer> stock = new ArrayList<>();
    final ArrayList<Integer> pile = new ArrayList<>();
    int suit, turn, direction = 1;
    private int starter, round = 1, stuck;
    int drew = -1;                          // the card just picked up, while deciding whether to play it
    String phase = "play";                  // play, done
    private int roundWinner, gained;
    private LinkedHashMap<String, Object> last;

    CrazyEights(List<Integer> players, boolean actions, int target, Random rng) {
        super(rng);
        ids = new ArrayList<>(players);
        this.actions = actions;
        this.target = target;
        for (int id : ids) scores.put(id, 0);
        starter = rng.nextInt(ids.size());
        deal();
    }

    @Override
    String key() {
        return "eights";
    }

    private void deal() {
        stock = Cards.shuffledDeck(rng);
        if (ids.size() > 5) stock.addAll(Cards.shuffledDeck(rng));
        Collections.shuffle(stock, rng);
        pile.clear();
        hands.clear();
        for (int id : ids) hands.put(id, new ArrayList<>());
        for (int i = 0; i < (ids.size() == 2 ? 7 : 5); i++) {
            for (List<Integer> h : hands.values()) h.add(Cards.draw(stock));
        }
        // Start on a plain card, so nobody is skipped before they begin.
        int first = stock.size() - 1;
        while (special(stock.get(first))) first--;
        pile.add(stock.remove(first));
        suit = Cards.suit(pile.get(0));
        direction = 1;
        stuck = 0;
        drew = -1;
        last = null;
        phase = "play";
        turn = starter % ids.size();
    }

    private boolean special(int card) {
        int r = Cards.rank(card);
        return r == 8 || r == 2 || r == 12 || r == 14;
    }

    boolean fits(int card) {
        int top = pile.get(pile.size() - 1);
        return Cards.rank(card) == 8 || Cards.suit(card) == suit
                || Cards.rank(top) != 8 && Cards.rank(card) == Cards.rank(top);
    }

    /** Takes a card from the stock, turning the pile over when it runs out. */
    private boolean pickUp(int id) {
        if (stock.isEmpty()) {
            if (pile.size() < 2) return false;
            int top = Cards.draw(pile);
            stock.addAll(pile);
            pile.clear();
            pile.add(top);
            Collections.shuffle(stock, rng);
        }
        hands.get(id).add(Cards.draw(stock));
        return true;
    }

    private void step(int places) {
        turn = Math.floorMod(turn + direction * places, ids.size());
        drew = -1;
    }

    @Override
    void act(int player, Map<String, String> in, long now) {
        if (turn() != player) throw new Rejected("It isn't your turn.");
        switch (String.valueOf(in.get("move"))) {
            case "play":
                play(player, in);
                break;
            case "draw":
                if (drew >= 0) throw new Rejected("You've already picked up.");
                draw(player);
                break;
            case "keep":
                if (drew < 0) throw new Rejected("Pick up a card first.");
                step(1);
                break;
            default:
                throw new Rejected("That isn't a move in this game.");
        }
    }

    private void draw(int player) {
        if (!pickUp(player)) {
            // Every card is in someone's hand. If nobody can move, the round is over.
            for (int c : hands.get(player)) if (fits(c)) throw new Rejected("Nothing left to pick up. Play a card.");
            note("pass", player, 0, -1);
            if (++stuck >= ids.size()) endRound(0);
            else step(1);
            return;
        }
        stuck = 0;
        List<Integer> h = hands.get(player);
        int c = h.get(h.size() - 1);
        note("draw", player, 1, -1);
        if (fits(c)) drew = c;
        else step(1);
    }

    private void play(int player, Map<String, String> in) {
        List<Integer> h = hands.get(player);
        int card = -1;
        for (int c : h) if (Cards.code(c).equals(in.get("card"))) card = c;
        if (card < 0) throw new Rejected("You don't have that card.");
        if (drew >= 0 && card != drew) throw new Rejected("You can only play the card you picked up.");
        if (!fits(card)) throw new Rejected("Match the suit or the number, or play an eight.");
        int rank = Cards.rank(card), called = Cards.suit(card);
        if (rank == 8 && h.size() > 1) {
            called = in.get("suit") == null || in.get("suit").length() != 1 ? -1 : SUITS.indexOf(in.get("suit"));
            if (called < 0) throw new Rejected("Choose a suit for your eight.");
        }
        h.remove((Integer) card);
        pile.add(card);
        suit = called;
        stuck = 0;
        note(rank == 8 ? "eight" : "play", player, 0, -1);
        if (h.isEmpty()) {
            endRound(player);
            return;
        }
        int places = 1;
        if (actions && rank == 2) {
            int next = ids.get(Math.floorMod(turn + direction, ids.size()));
            for (int i = 0; i < 2; i++) pickUp(next);
            note("two", player, 2, next);
            places = 2;
        } else if (actions && rank == 12) {
            note("skip", player, 0, ids.get(Math.floorMod(turn + direction, ids.size())));
            places = 2;
        } else if (actions && rank == 14) {
            direction = -direction;
            note("turn", player, 0, -1);
            if (ids.size() == 2) places = 2;        // with two, turning around means another go
        }
        step(places);
    }

    private void note(String kind, int who, int n, int other) {
        last = new LinkedHashMap<>(Json.obj("kind", kind, "who", who, "n", n, "other", other));
    }

    static int points(List<Integer> cards) {
        int n = 0;
        for (int c : cards) {
            int r = Cards.rank(c);
            n += r == 8 ? 50 : r == 14 ? 1 : Math.min(r, 10);
        }
        return n;
    }

    /** The winner scores what everyone else is left holding. Player 0 means nobody could move. */
    private void endRound(int winner) {
        if (winner == 0) {
            for (int id : ids) {
                if (winner == 0 || points(hands.get(id)) < points(hands.get(winner))) winner = id;
            }
            gained = -points(hands.get(winner)) * ids.size();
        } else {
            gained = 0;
        }
        for (int id : ids) gained += points(hands.get(id));
        gained = Math.max(0, gained);
        roundWinner = winner;
        scores.put(winner, scores.get(winner) + gained);
        phase = "done";
        if (target == 0) finish(Collections.singletonList(winner));
        else if (scores.get(winner) >= target) finish(leaders());
    }

    @Override
    String nextLabel() {
        return phase.equals("done") && !over ? "Deal next round" : "";
    }

    @Override
    void proceed(long now) {
        round++;
        starter = (starter + 1) % ids.size();
        deal();
    }

    @Override
    boolean tick(long now) {
        return false;
    }

    @Override
    List<Integer> seated() {
        return new ArrayList<>(ids);
    }

    @Override
    int turn() {
        return over || !phase.equals("play") ? 0 : ids.get(turn);
    }

    @Override
    void autoPlay(long now) {
        int id = turn();
        if (id == 0) return;
        Map<String, String> in = new LinkedHashMap<>();
        int pick = -1;
        for (int c : hands.get(id)) {
            if (fits(c) && (drew < 0 || c == drew) && (pick < 0 || Cards.rank(pick) == 8)) pick = c;
        }
        in.put("move", pick >= 0 ? "play" : drew >= 0 ? "keep" : "draw");
        if (pick >= 0) {
            in.put("card", Cards.code(pick));
            in.put("suit", SUITS.substring(suit, suit + 1));
        }
        act(id, in, now);
    }

    @Override
    void leave(int player, long now) {
        int at = ids.indexOf(player);
        if (at < 0 || over) return;
        ids.remove(at);
        scores.remove(player);
        stock.addAll(hands.remove(player));
        Collections.shuffle(stock, rng);
        if (ids.size() == 1) {
            finish(ids);
            return;
        }
        if (at == turn) {
            drew = -1;
            if (direction < 0) turn--;
        } else if (at < turn) {
            turn--;
        }
        turn = Math.floorMod(turn, ids.size());
        stuck = 0;
        last = null;
    }

    @Override
    List<Integer> leaders() {
        List<Integer> each = new ArrayList<>();
        boolean any = false;
        for (int id : ids) any |= scores.get(id) > 0;
        // Before anyone has scored, the shortest hand is in front.
        for (int id : ids) each.add(any ? scores.get(id) : -hands.get(id).size());
        return best(ids, each);
    }

    @Override
    Map<String, Object> publicView() {
        boolean done = phase.equals("done");
        List<Object> list = new ArrayList<>();
        for (int id : ids) {
            list.add(Json.obj("id", id, "count", hands.get(id).size(), "score", scores.get(id),
                    "cards", done ? Cards.codes(sorted(hands.get(id))) : null));
        }
        return Json.obj("seats", list, "phase", phase, "top", Cards.code(pile.get(pile.size() - 1)),
                "suit", SUITS.substring(suit, suit + 1), "stock", stock.size(), "direction", direction,
                "round", round, "target", target, "actions", actions, "last", last, "played", pile.size(),
                "roundWinner", done ? roundWinner : 0, "gained", gained);
    }

    private static List<Integer> sorted(List<Integer> cards) {
        List<Integer> out = new ArrayList<>(cards);
        final String order = "SHCD";
        Collections.sort(out, (a, b) -> Cards.suit(a) != Cards.suit(b)
                ? order.indexOf(SUITS.charAt(Cards.suit(a))) - order.indexOf(SUITS.charAt(Cards.suit(b)))
                : Cards.rank(b) - Cards.rank(a));
        return out;
    }

    @Override
    Map<String, Object> privateView(int player) {
        List<String> can = new ArrayList<>();
        if (turn() == player) {
            for (int c : hands.get(player)) if (fits(c) && (drew < 0 || c == drew)) can.add(Cards.code(c));
        }
        return Json.obj("cards", Cards.codes(sorted(hands.get(player))), "legal", can,
                "drew", turn() == player && drew >= 0 ? Cards.code(drew) : "");
    }
}
