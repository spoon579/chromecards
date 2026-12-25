package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Snap with one pile in the middle. First to snap when the top two cards match
 * takes the pile; a wrong snap costs a card. Run out of cards and you can still
 * save yourself with a snap, but you're out once somebody else wins the pile.
 */
final class Snap extends Game {

    private static final long serialVersionUID = 1;
    private static final long PLAY_GAP = 600;       // so every card can be seen
    private static final long LATE_GRACE = 700;     // no penalty for just missing one
    private static final long WON_PAUSE = 2200;
    private static final long LAST_CHANCE = 3000;

    final LinkedHashMap<Integer, ArrayList<Integer>> piles = new LinkedHashMap<>();
    final List<Integer> out = new ArrayList<>();
    final ArrayList<Integer> middle = new ArrayList<>();
    /** Cards lost to wrong snaps. They go to whoever wins the pile. */
    private final ArrayList<Integer> forfeits = new ArrayList<>();
    private int turn;
    private boolean match;
    private long playedAt, coveredAt;
    String phase = "play";                          // play, won, stuck
    private long wakeAt;
    private int eventId;
    private Map<String, Object> event;

    Snap(List<Integer> players, Random rng) {
        super(rng);
        for (int id : players) piles.put(id, new ArrayList<>());
        dealOut(Cards.shuffledDeck(rng));
        turn = players.get(0);
    }

    private void dealOut(List<Integer> cards) {
        List<Integer> in = playing();
        for (int i = 0; i < cards.size(); i++) piles.get(in.get(i % in.size())).add(cards.get(i));
    }

    private List<Integer> playing() {
        List<Integer> in = seated();
        in.removeAll(out);
        return in;
    }

    @Override
    String key() {
        return "snap";
    }

    private void note(String kind, int who, int cards) {
        event = new LinkedHashMap<>(Json.obj("n", ++eventId, "kind", kind, "who", who, "cards", cards));
    }

    @Override
    void act(int player, Map<String, String> in, long now) {
        if (over) return;
        if (!piles.containsKey(player)) throw new Rejected("You're not in this game.");
        if (out.contains(player)) throw new Rejected("You're out of this one.");
        if ("play".equals(in.get("move"))) play(player, now);
        else if ("snap".equals(in.get("move"))) snap(player, now);
        else throw new Rejected("That isn't a move in this game.");
    }

    private void play(int player, long now) {
        if (player != turn || !phase.equals("play")) throw new Rejected("It isn't your turn.");
        if (now - playedAt < PLAY_GAP) return;
        if (match) coveredAt = now;
        int card = Cards.draw(piles.get(player));
        match = !middle.isEmpty() && Cards.rank(middle.get(middle.size() - 1)) == Cards.rank(card);
        middle.add(card);
        playedAt = now;
        event = null;
        nextTurn(now);
    }

    private void snap(int player, long now) {
        if (phase.equals("won") || middle.isEmpty()) return;    // too late, or nothing to snap
        if (match) {
            int n = middle.size() + forfeits.size();
            List<Integer> won = new ArrayList<>(forfeits);
            won.addAll(middle);
            piles.get(player).addAll(0, won);                   // underneath, face down
            middle.clear();
            forfeits.clear();
            match = false;
            note("won", player, n);
            for (int id : playing()) if (piles.get(id).isEmpty()) out.add(id);
            turn = player;
            if (!checkOver()) {
                phase = "won";
                wakeAt = now + WON_PAUSE;
            }
            return;
        }
        if (now - coveredAt < LATE_GRACE) return;
        ArrayList<Integer> mine = piles.get(player);
        if (mine.isEmpty()) {
            out.add(player);
            note("out", player, 0);
            if (checkOver()) return;
        } else {
            forfeits.add(Cards.draw(mine));
            note("wrong", player, 1);
        }
        if (turn == player && piles.get(player).isEmpty()) nextTurn(now);
    }

    private boolean checkOver() {
        if (playing().size() <= 1) finish(playing());
        return over;
    }

    private void nextTurn(long now) {
        List<Integer> ids = seated();
        int at = ids.indexOf(turn);
        for (int i = 1; i <= ids.size(); i++) {
            int id = ids.get((at + i) % ids.size());
            if (!out.contains(id) && !piles.get(id).isEmpty()) {
                turn = id;
                return;
            }
        }
        // Every card is in the middle: one last look, then it's dealt again.
        phase = "stuck";
        wakeAt = now + LAST_CHANCE;
    }

    @Override
    boolean tick(long now) {
        if (over || phase.equals("play") || now < wakeAt) return false;
        if (phase.equals("stuck")) {
            List<Integer> all = new ArrayList<>(middle);
            all.addAll(forfeits);
            middle.clear();
            forfeits.clear();
            match = false;
            Collections.shuffle(all, rng);
            dealOut(all);
            note("redeal", 0, 0);
            if (!playing().contains(turn)) turn = playing().get(0);
        }
        phase = "play";
        return true;
    }

    @Override
    List<Integer> seated() {
        return new ArrayList<>(piles.keySet());
    }

    @Override
    int turn() {
        return over || !phase.equals("play") ? 0 : turn;
    }

    @Override
    void autoPlay(long now) {
        if (turn() != 0) play(turn, now);
    }

    @Override
    void leave(int player, long now) {
        if (!piles.containsKey(player)) return;
        if (!over && turn == player) nextTurn(now);
        forfeits.addAll(piles.remove(player));
        out.remove((Integer) player);
        if (over || checkOver()) return;
        if (!piles.containsKey(turn)) turn = playing().get(0);
        boolean none = true;
        for (int id : playing()) none &= piles.get(id).isEmpty();
        if (none && phase.equals("play")) {
            phase = "stuck";
            wakeAt = now + LAST_CHANCE;
        }
    }

    @Override
    List<Integer> leaders() {
        List<Integer> scores = new ArrayList<>();
        for (int id : piles.keySet()) scores.add(out.contains(id) ? -1 : piles.get(id).size());
        return best(seated(), scores);
    }

    @Override
    Map<String, Object> publicView() {
        List<Object> list = new ArrayList<>();
        for (int id : piles.keySet()) {
            list.add(Json.obj("id", id, "count", piles.get(id).size(), "out", out.contains(id)));
        }
        int from = Math.max(0, middle.size() - 4);
        return Json.obj("seats", list, "phase", phase, "event", event,
                "middle", Cards.codes(new ArrayList<>(middle.subList(from, middle.size()))),
                "middleCount", middle.size() + forfeits.size(), "played", middle.size());
    }

    @Override
    Map<String, Object> privateView(int player) {
        if (!piles.containsKey(player)) throw new Rejected("You're not in this game.");
        return Json.obj("count", piles.get(player).size(), "out", out.contains(player));
    }
}
