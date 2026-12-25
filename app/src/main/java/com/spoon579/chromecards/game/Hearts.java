package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Hearts for three to five. A heart costs a point and the queen of spades 13.
 * Take all 26 and everyone else gets them instead. With three players the two of
 * diamonds is left out, and with five the two of clubs as well.
 */
final class Hearts extends Game {

    private static final long serialVersionUID = 1;
    private static final long TRICK_PAUSE = 2000;
    private static final int CLUBS = 0, HEARTS = 2, QUEEN = 3 * 13 + 10;     // the queen of spades

    final List<Integer> ids;
    final List<ArrayList<Integer>> hands = new ArrayList<>();
    private final List<ArrayList<Integer>> passed = new ArrayList<>(), fresh = new ArrayList<>();
    final int[] points, scores;
    private final int target;
    int hand;
    String phase = "";                      // pass, play, trick, done
    int turn;
    final ArrayList<Integer> trickSeats = new ArrayList<>(), trickCards = new ArrayList<>();
    boolean broken;
    private int tricksPlayed, trickWinner = -1, moon = -1;
    private long wakeAt;

    Hearts(List<Integer> players, int target, Random rng) {
        super(rng);
        ids = new ArrayList<>(players);
        this.target = target;
        points = new int[ids.size()];
        scores = new int[ids.size()];
        deal();
    }

    @Override
    String key() {
        return "hearts";
    }

    private void deal() {
        hand++;
        ArrayList<Integer> deck = Cards.shuffledDeck(rng);
        if (ids.size() != 4) deck.remove((Integer) 13);
        if (ids.size() == 5) deck.remove((Integer) 0);
        hands.clear();
        passed.clear();
        fresh.clear();
        for (int i = 0; i < ids.size(); i++) {
            hands.add(new ArrayList<>());
            passed.add(new ArrayList<>());
            fresh.add(new ArrayList<>());
            points[i] = 0;
        }
        for (int i = 0; !deck.isEmpty(); i++) hands.get(i % ids.size()).add(Cards.draw(deck));
        trickSeats.clear();
        trickCards.clear();
        trickWinner = moon = -1;
        tricksPlayed = 0;
        broken = false;
        phase = "pass";
        if (passBy() == 0) begin();
    }

    /** How many places to the left cards are passed this hand; 0 means keep them. */
    int passBy() {
        int n = ids.size();
        int[] cycle = n == 4 ? new int[]{1, 3, 2, 0} : new int[]{1, n - 1, 0};
        return cycle[(hand - 1) % cycle.length];
    }

    private void begin() {
        int low = -1;
        for (int i = 0; i < ids.size(); i++) {
            for (int c : hands.get(i)) {
                if (Cards.suit(c) == CLUBS && (low < 0 || c < low)) {
                    low = c;
                    turn = i;
                }
            }
        }
        phase = "play";
    }

    @Override
    void act(int player, Map<String, String> in, long now) {
        int seat = ids.indexOf(player);
        String move = String.valueOf(in.get("move"));
        if (move.equals("pass") && phase.equals("pass")) {
            pass(seat, String.valueOf(in.get("cards")));
        } else if (move.equals("play")) {
            if (turn() != player) throw new Rejected("It isn't your turn.");
            play(seat, card(seat, String.valueOf(in.get("card"))), now);
        } else {
            throw new Rejected("You can't do that just now.");
        }
    }

    private int card(int seat, String code) {
        for (int c : hands.get(seat)) if (Cards.code(c).equals(code)) return c;
        throw new Rejected("You don't have that card.");
    }

    private void pass(int seat, String codes) {
        if (!passed.get(seat).isEmpty()) throw new Rejected("You've already passed your cards.");
        List<Integer> out = new ArrayList<>();
        for (String code : codes.split(",")) {
            int c = card(seat, code);
            if (!out.contains(c)) out.add(c);
        }
        if (out.size() != 3) throw new Rejected("Choose three cards to pass.");
        passed.get(seat).addAll(out);
        for (List<Integer> p : passed) if (p.isEmpty()) return;
        for (int i = 0; i < ids.size(); i++) hands.get(i).removeAll(passed.get(i));
        for (int i = 0; i < ids.size(); i++) {
            int to = (i + passBy()) % ids.size();
            hands.get(to).addAll(passed.get(i));
            fresh.get(to).addAll(passed.get(i));
        }
        begin();
    }

    static int cost(int card) {
        return Cards.suit(card) == HEARTS ? 1 : card == QUEEN ? 13 : 0;
    }

    List<Integer> legal(int seat) {
        List<Integer> h = hands.get(seat), out = new ArrayList<>();
        if (trickCards.isEmpty()) {
            if (tricksPlayed == 0) {
                int low = Integer.MAX_VALUE;
                for (int c : h) low = Math.min(low, c);     // clubs are numbered lowest
                out.add(low);
                return out;
            }
            for (int c : h) if (broken || Cards.suit(c) != HEARTS) out.add(c);
        } else {
            int led = Cards.suit(trickCards.get(0));
            for (int c : h) if (Cards.suit(c) == led) out.add(c);
            if (out.isEmpty() && tricksPlayed == 0) {
                for (int c : h) if (cost(c) == 0) out.add(c);   // no points on the first trick
            }
        }
        return out.isEmpty() ? new ArrayList<>(h) : out;
    }

    private void play(int seat, int card, long now) {
        if (!legal(seat).contains(card)) {
            throw new Rejected(trickCards.isEmpty()
                    ? tricksPlayed == 0 ? "The lowest club starts the hand." : "Hearts can't be led yet."
                    : tricksPlayed == 0 ? "No points on the first trick." : "You have to follow suit.");
        }
        hands.get(seat).remove((Integer) card);
        for (List<Integer> f : fresh) f.clear();
        trickSeats.add(seat);
        trickCards.add(card);
        if (Cards.suit(card) == HEARTS) broken = true;
        if (trickCards.size() < ids.size()) {
            turn = (turn + 1) % ids.size();
            return;
        }
        int best = 0, cost = 0;
        for (int i = 0; i < trickCards.size(); i++) {
            int c = trickCards.get(i), b = trickCards.get(best);
            if (Cards.suit(c) == Cards.suit(b) && c > b) best = i;
            cost += cost(c);
        }
        trickWinner = trickSeats.get(best);
        points[trickWinner] += cost;
        tricksPlayed++;
        phase = "trick";
        wakeAt = now + TRICK_PAUSE;
    }

    @Override
    boolean tick(long now) {
        if (over || !phase.equals("trick") || now < wakeAt) return false;
        turn = trickWinner;
        trickWinner = -1;
        trickSeats.clear();
        trickCards.clear();
        phase = "play";
        if (hands.get(0).isEmpty()) score();
        return true;
    }

    private void score() {
        phase = "done";
        for (int i = 0; i < ids.size(); i++) if (points[i] == 26) moon = i;
        boolean end = false;
        for (int i = 0; i < ids.size(); i++) {
            if (moon >= 0) points[i] = i == moon ? 0 : 26;
            scores[i] += points[i];
            end |= scores[i] >= target;
        }
        if (end) finish(leaders());
    }

    @Override
    String nextLabel() {
        return phase.equals("done") && !over ? "Deal next hand" : "";
    }

    @Override
    void proceed(long now) {
        deal();
    }

    @Override
    List<Integer> seated() {
        return new ArrayList<>(ids);
    }

    @Override
    int turn() {
        return !over && phase.equals("play") ? ids.get(turn) : 0;
    }

    @Override
    List<Integer> waitingOn() {
        if (over || !phase.equals("pass")) return super.waitingOn();
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) if (passed.get(i).isEmpty()) out.add(ids.get(i));
        return out;
    }

    @Override
    void autoPlay(long now) {
        List<Integer> who = waitingOn();
        if (!who.isEmpty()) autoPlay(who.get(0), now);
    }

    @Override
    void autoPlay(int player, long now) {
        int seat = ids.indexOf(player);
        List<Integer> from = new ArrayList<>(phase.equals("pass") ? hands.get(seat) : legal(seat));
        Collections.sort(from, (a, b) -> Cards.rank(b) - Cards.rank(a));
        Map<String, String> in = new LinkedHashMap<>();
        if (phase.equals("pass")) {
            in.put("move", "pass");
            in.put("cards", String.join(",", Cards.codes(from.subList(0, 3))));
        } else {
            in.put("move", "play");
            in.put("card", Cards.code(from.get(from.size() - 1)));
        }
        act(player, in, now);
    }

    @Override
    void leave(int player, long now) {
        if (over) return;
        abandoned = true;
        message = "A player left, so this game of Hearts has stopped";
        finish(new ArrayList<>());
    }

    @Override
    List<Integer> leaders() {
        List<Integer> each = new ArrayList<>();
        for (int s : scores) each.add(-s);
        return best(ids, each);
    }

    @Override
    Map<String, Object> publicView() {
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            list.add(Json.obj("id", ids.get(i), "count", hands.get(i).size(), "points", points[i],
                    "score", scores[i], "ready", !passed.get(i).isEmpty()));
        }
        List<Object> trick = new ArrayList<>();
        for (int i = 0; i < trickCards.size(); i++) {
            trick.add(Json.obj("seat", trickSeats.get(i), "card", Cards.code(trickCards.get(i))));
        }
        int by = passBy();
        return Json.obj("seats", list, "phase", phase, "hand", hand, "target", target, "trick", trick,
                "trickWinner", trickWinner < 0 ? 0 : ids.get(trickWinner), "broken", broken,
                "moon", moon < 0 ? 0 : ids.get(moon),
                "direction", by == 0 ? "" : by == 1 ? "left" : by == ids.size() - 1 ? "right" : "across");
    }

    @Override
    Map<String, Object> privateView(int player) {
        int seat = ids.indexOf(player);
        List<Integer> sorted = new ArrayList<>(hands.get(seat));
        final int[] order = {0, 1, 3, 2};           // clubs, diamonds, spades, hearts
        Collections.sort(sorted, (a, b) -> Cards.suit(a) != Cards.suit(b)
                ? order[Cards.suit(a)] - order[Cards.suit(b)] : a - b);
        return Json.obj("cards", Cards.codes(sorted), "fresh", Cards.codes(fresh.get(seat)),
                "passed", Cards.codes(passed.get(seat)), "to", ids.get((seat + passBy()) % ids.size()),
                "legal", turn() == player ? Cards.codes(legal(seat)) : new ArrayList<>());
    }
}
