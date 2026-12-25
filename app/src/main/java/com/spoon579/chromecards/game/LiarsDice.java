package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Liar's Dice. Everyone rolls in secret and bids on how many of a number there
 * are under all the cups. Call a bid, and whoever is wrong loses a die.
 */
final class LiarsDice extends Game {

    private static final long serialVersionUID = 1;
    private static final int DICE = 5;

    final LinkedHashMap<Integer, ArrayList<Integer>> dice = new LinkedHashMap<>();
    private final LinkedHashMap<Integer, String> bids = new LinkedHashMap<>();
    private final boolean wild;             // ones count as every number
    private int turn, round = 1;
    int count, face, bidder;                // the bid to beat; count 0 when there isn't one
    String phase = "bid";                   // bid, reveal
    int caller, found, loser;
    private String note = "";

    LiarsDice(List<Integer> players, boolean wild, Random rng) {
        super(rng);
        this.wild = wild;
        for (int id : players) {
            dice.put(id, new ArrayList<>());
            for (int i = 0; i < DICE; i++) dice.get(id).add(1);
        }
        turn = players.get(rng.nextInt(players.size()));
        roll();
    }

    @Override
    String key() {
        return "liarsdice";
    }

    private void roll() {
        for (List<Integer> d : dice.values()) {
            for (int i = 0; i < d.size(); i++) d.set(i, 1 + rng.nextInt(6));
            Collections.sort(d);
        }
        bids.clear();
        count = face = bidder = caller = found = loser = 0;
        phase = "bid";
    }

    int total() {
        int n = 0;
        for (List<Integer> d : dice.values()) n += d.size();
        return n;
    }

    @Override
    void act(int player, Map<String, String> in, long now) {
        if (turn() != player) throw new Rejected("It isn't your turn.");
        String move = String.valueOf(in.get("move"));
        if (move.equals("bid")) {
            int n = number(in, "count"), f = number(in, "face");
            if (f < (wild ? 2 : 1) || f > 6 || n < 1) throw new Rejected("That isn't a bid you can make.");
            if (n > total()) throw new Rejected("There are only " + total() + " dice on the table.");
            if (n < count || n == count && f <= face) {
                throw new Rejected("Bid more dice, or the same number of a higher face.");
            }
            count = n;
            face = f;
            bidder = player;
            bids.put(player, n + "x" + f);
            note = "";
            turn = after(player);
        } else if (move.equals("liar")) {
            if (count == 0) throw new Rejected("There's no bid to call yet.");
            caller = player;
            found = 0;
            for (List<Integer> d : dice.values()) for (int x : d) if (counts(x)) found++;
            loser = found >= count ? caller : bidder;
            phase = "reveal";
            if (dice.get(loser).size() == 1 && playing().size() == 2) {
                List<Integer> left = playing();
                left.remove((Integer) loser);
                finish(left);
            }
        } else {
            throw new Rejected("That isn't a move in this game.");
        }
    }

    private boolean counts(int die) {
        return die == face || wild && die == 1;
    }

    private List<Integer> playing() {
        List<Integer> out = new ArrayList<>();
        for (int id : dice.keySet()) if (!dice.get(id).isEmpty()) out.add(id);
        return out;
    }

    private int after(int player) {
        List<Integer> ids = seated();
        int at = ids.indexOf(player);
        for (int i = 1; i <= ids.size(); i++) {
            int id = ids.get((at + i) % ids.size());
            if (!dice.get(id).isEmpty()) return id;
        }
        return player;
    }

    @Override
    String nextLabel() {
        return phase.equals("reveal") && !over ? "Roll again" : "";
    }

    @Override
    void proceed(long now) {
        if (dice.containsKey(loser)) {
            dice.get(loser).remove(0);
            turn = dice.get(loser).isEmpty() ? after(loser) : loser;
        }
        if (playing().size() <= 1) {        // others left while the dice were showing
            finish(playing());
            return;
        }
        round++;
        roll();
    }

    @Override
    boolean tick(long now) {
        return false;
    }

    @Override
    List<Integer> seated() {
        return new ArrayList<>(dice.keySet());
    }

    @Override
    int turn() {
        return over || !phase.equals("bid") ? 0 : turn;
    }

    @Override
    void autoPlay(long now) {
        if (turn() == 0) return;
        Map<String, String> in = new LinkedHashMap<>();
        // Call anything beyond what's likely; otherwise nudge the bid up.
        if (count >= total() || count > total() / (wild ? 3 : 6) + 1) {
            in.put("move", "liar");
        } else {
            in.put("move", "bid");
            in.put("count", "" + (count + 1));
            in.put("face", "" + (face == 0 ? 2 + rng.nextInt(5) : face));
        }
        act(turn, in, now);
    }

    @Override
    void leave(int player, long now) {
        if (!dice.containsKey(player) || over) return;
        int next = after(player);
        dice.remove(player);
        if (playing().size() <= 1) {
            finish(playing());
            return;
        }
        if (turn == player) turn = next;
        if (phase.equals("bid")) {
            roll();
            note = "A player left, so everyone rolls again";
        } else if (loser == player) {
            turn = next;
        }
    }

    @Override
    List<Integer> leaders() {
        List<Integer> each = new ArrayList<>();
        for (List<Integer> d : dice.values()) each.add(d.size());
        return best(seated(), each);
    }

    @Override
    Map<String, Object> publicView() {
        boolean open = phase.equals("reveal");
        List<Object> list = new ArrayList<>();
        for (int id : dice.keySet()) {
            List<Object> hits = new ArrayList<>();
            if (open) for (int x : dice.get(id)) hits.add(counts(x));
            list.add(Json.obj("id", id, "count", dice.get(id).size(), "bid", bids.get(id),
                    "dice", open ? new ArrayList<>(dice.get(id)) : null, "hits", hits));
        }
        return Json.obj("seats", list, "phase", phase, "round", round, "total", total(), "wild", wild,
                "count", count, "face", face, "bidder", bidder, "caller", caller, "found", found,
                "loser", loser, "note", note);
    }

    @Override
    Map<String, Object> privateView(int player) {
        return Json.obj("dice", new ArrayList<>(dice.get(player)));
    }
}
