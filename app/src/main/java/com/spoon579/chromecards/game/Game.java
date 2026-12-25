package com.spoon579.chromecards.game;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * One game in progress. The room looks after people, phones and the lobby;
 * a game only knows its own rules. To add a game, extend this, register it in
 * {@link Catalogue}, and draw it in tv.html and phone.html.
 *
 * Anything secret goes in {@link #privateView} only: the public view is sent
 * to every phone as well as the TV.
 */
abstract class Game implements Serializable {

    private static final long serialVersionUID = 1;

    transient Random rng;
    /** The latest thing that happened, in words, for the TV and phones. */
    String message = "";
    boolean over;
    /** Stopped because someone left, so nobody gets a win for it. */
    boolean abandoned;
    List<Integer> winners = new ArrayList<>();

    Game(Random rng) {
        this.rng = rng;
    }

    private void readObject(java.io.ObjectInputStream in)
            throws java.io.IOException, ClassNotFoundException {
        in.defaultReadObject();
        rng = new java.security.SecureRandom();
    }

    abstract String key();

    /** Ids of everyone still seated in this game. */
    abstract List<Integer> seated();

    /** Whose move it is, or 0 when nobody in particular is being waited for. */
    abstract int turn();

    abstract void act(int player, Map<String, String> in, long now);

    /** Called several times a second. Returns true if something changed. */
    abstract boolean tick(long now);

    /** Makes a safe move for the player whose turn it is, when they are away. */
    abstract void autoPlay(long now);

    /** Everyone the game is waiting for, which can be several people at once. */
    List<Integer> waitingOn() {
        List<Integer> out = new ArrayList<>();
        if (turn() != 0) out.add(turn());
        return out;
    }

    /** As above, for one of the people in {@link #waitingOn}. */
    void autoPlay(int player, long now) {
        autoPlay(now);
    }

    /** The button that moves things along between hands, or nothing if play is under way. */
    String nextLabel() {
        return "";
    }

    /** What that button does. Anyone can press it, or the TV remote can. */
    void proceed(long now) {
    }

    abstract void leave(int player, long now);

    /** Who is ahead right now, used if the game is stopped early. */
    abstract List<Integer> leaders();

    abstract Map<String, Object> publicView();

    abstract Map<String, Object> privateView(int player);

    void finish(List<Integer> winners) {
        this.over = true;
        this.winners = new ArrayList<>(winners);
    }

    static int number(Map<String, String> in, String key) {
        try {
            return Integer.parseInt(in.get(key));
        } catch (NumberFormatException e) {
            throw new Rejected("That didn't come through properly. Try again.");
        }
    }

    /** Whoever scores highest. Several if tied. */
    static List<Integer> best(List<Integer> ids, List<Integer> scores) {
        int max = Integer.MIN_VALUE;
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            if (scores.get(i) > max) {
                max = scores.get(i);
                out.clear();
            }
            if (scores.get(i) == max) out.add(ids.get(i));
        }
        return out;
    }
}
