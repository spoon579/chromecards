package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 500, by the usual Australian rules. Four play in pairs, sitting opposite each
 * other, with 43 cards; three play for themselves with 33.
 */
final class FiveHundred extends Game {

    private static final long serialVersionUID = 1;
    private static final long TRICK_PAUSE = 2000;
    private static final int NONE = -1;
    /** Suits by number, as in Cards: clubs, diamonds, hearts, spades. */
    private static final String SUITS = "CDHS";

    /** Every bid from lowest to highest. Misere sits above the sevens. */
    static final List<String> BIDS = Collections.unmodifiableList(Arrays.asList(
            "6S", "6C", "6D", "6H", "6N", "7S", "7C", "7D", "7H", "7N", "MI",
            "8S", "8C", "8D", "8H", "8N", "9S", "9C", "9D", "9H", "9N", "10S", "10C", "10D", "OM", "10H", "10N"));

    final List<Integer> ids;
    private final int teams;
    final int[] scores;                     // by team
    final List<ArrayList<Integer>> hands = new ArrayList<>();
    final ArrayList<Integer> kitty = new ArrayList<>();
    private final ArrayList<Integer> fresh = new ArrayList<>();
    int dealer;
    int hand = 0;
    String phase = "";                      // bid, kitty, play, trick, done
    int turn;
    String[] bids;                          // each player's latest bid, "Pass" or ""
    String contract = "";
    int contractor = NONE;
    int jokerSuit = NONE;                   // named by the contractor when there are no trumps
    int[] tricks;
    private int played;                     // tricks finished
    final ArrayList<Integer> trickSeats = new ArrayList<>(), trickCards = new ArrayList<>();
    private int led = NONE;
    private final ArrayList<Integer> ledSuits = new ArrayList<>();
    private int trickWinner = NONE;
    private long wakeAt;
    private LinkedHashMap<String, Object> result;
    private String note = "";

    FiveHundred(List<Integer> players, Random rng) {
        super(rng);
        ids = new ArrayList<>(players);
        teams = ids.size() == 4 ? 2 : 3;
        scores = new int[teams];
        dealer = rng.nextInt(ids.size());
        deal();
    }

    @Override
    String key() {
        return "fivehundred";
    }

    int team(int seat) {
        return seat % teams;
    }

    // ---- What a bid means ----

    static int value(String bid) {
        if (bid.equals("MI")) return 250;
        if (bid.equals("OM")) return 500;
        return (level(bid) - 6) * 100 + 40 + 20 * "SCDHN".indexOf(bid.charAt(bid.length() - 1));
    }

    private static int level(String bid) {
        return bid.equals("MI") || bid.equals("OM") ? 0 : Integer.parseInt(bid.substring(0, bid.length() - 1));
    }

    private boolean misere() {
        return contract.equals("MI") || contract.equals("OM");
    }

    private int trumps() {
        // Nothing is settled until the bidding ends.
        return contract.isEmpty() || phase.equals("bid") || misere() ? NONE : SUITS.indexOf(contract.charAt(contract.length() - 1));
    }

    private boolean mayBid(String bid) {
        int at = BIDS.indexOf(bid);
        if (at < 0 || at <= BIDS.indexOf(contract)) return false;
        // Misere needs a seven to have been bid first.
        return !bid.equals("MI") || !contract.isEmpty() && level(contract) == 7;
    }

    // ---- What a card means ----

    /** The suit a card counts as: the joker and left bower belong to trumps. */
    int suitOf(int card) {
        int trumps = trumps();
        if (card == Cards.JOKER) return trumps != NONE ? trumps : jokerSuit;
        if (trumps != NONE && Cards.rank(card) == 11 && Cards.suit(card) == 3 - trumps) return trumps;
        return Cards.suit(card);
    }

    /** How strong a card is in a trick; below zero can't win it. */
    int power(int card, int ledSuit) {
        int trumps = trumps(), suit = suitOf(card);
        if (card == Cards.JOKER) return suit == NONE || suit == trumps || suit == ledSuit ? 200 : -1;
        int rank = Cards.rank(card);
        if (suit == trumps) {
            return rank == 11 ? (Cards.suit(card) == trumps ? 150 : 140) : 100 + rank;
        }
        return suit == ledSuit ? rank : -1;
    }

    private boolean looseJoker(int card) {
        return card == Cards.JOKER && suitOf(card) == NONE;
    }

    List<Integer> legal(int seat) {
        List<Integer> h = hands.get(seat), out = new ArrayList<>();
        if (trickCards.isEmpty()) {
            for (int c : h) {
                // Leading the joker without trumps means naming a suit nobody has led yet.
                if (!looseJoker(c) || ledSuits.size() < 4 || h.size() == 1) out.add(c);
            }
            return out;
        }
        for (int c : h) if (led != NONE && suitOf(c) == led) out.add(c);
        if (!out.isEmpty()) return out;
        if (misere()) for (int c : h) if (looseJoker(c)) return new ArrayList<>(Collections.singletonList(c));
        return new ArrayList<>(h);
    }

    // ---- Dealing and bidding ----

    private void deal() {
        hand++;
        dealer = (dealer + 1) % ids.size();
        ArrayList<Integer> deck = new ArrayList<>();
        for (int c = 0; c < 52; c++) {
            int r = Cards.rank(c);
            boolean red = Cards.suit(c) == 1 || Cards.suit(c) == 2;
            if (r >= (ids.size() == 3 ? 7 : red ? 4 : 5)) deck.add(c);
        }
        deck.add(Cards.JOKER);
        Collections.shuffle(deck, rng);
        hands.clear();
        for (int i = 0; i < ids.size(); i++) {
            ArrayList<Integer> h = new ArrayList<>();
            for (int k = 0; k < 10; k++) h.add(Cards.draw(deck));
            hands.add(h);
        }
        kitty.clear();
        kitty.addAll(deck);
        fresh.clear();
        bids = new String[ids.size()];
        Arrays.fill(bids, "");
        contract = "";
        contractor = NONE;
        jokerSuit = NONE;
        tricks = new int[ids.size()];
        played = 0;
        clearTrick();
        ledSuits.clear();
        result = null;
        phase = "bid";
        turn = (dealer + 1) % ids.size();
    }

    private void clearTrick() {
        trickSeats.clear();
        trickCards.clear();
        led = NONE;
        trickWinner = NONE;
    }

    @Override
    void act(int player, Map<String, String> in, long now) {
        int seat = ids.indexOf(player);
        if (seat < 0) throw new Rejected("You're not in this game.");
        String move = String.valueOf(in.get("move"));
        if (move.equals("deal")) {
            if (phase.equals("done") && !over) {
                note = "";
                deal();
            }
            return;
        }
        if (turn() != player) throw new Rejected("It isn't your turn.");
        if (move.equals("bid") && phase.equals("bid")) bid(seat, String.valueOf(in.get("bid")));
        else if (move.equals("discard") && phase.equals("kitty")) discard(seat, in);
        else if (move.equals("play") && phase.equals("play")) play(seat, in, now);
        else throw new Rejected("You can't do that just now.");
    }

    private void bid(int seat, String bid) {
        if (bid.equals("Pass")) {
            bids[seat] = bid;
        } else {
            if (!mayBid(bid)) throw new Rejected("That isn't higher than the last bid.");
            bids[seat] = contract = bid;
            contractor = seat;
        }
        note = "";
        int in = 0;
        for (String b : bids) if (!b.equals("Pass")) in++;
        if (in == 0) {
            deal();
            note = "Everyone passed, so the cards are dealt again";
            return;
        }
        if (in == 1 && contractor != NONE) {
            phase = "kitty";
            turn = contractor;
            hands.get(contractor).addAll(kitty);
            fresh.addAll(kitty);
            kitty.clear();
            return;
        }
        do turn = (turn + 1) % ids.size(); while (bids[turn].equals("Pass"));
    }

    private void discard(int seat, Map<String, String> in) {
        List<Integer> out = new ArrayList<>();
        for (String code : String.valueOf(in.get("cards")).split(",")) {
            int c = card(seat, code);
            if (!out.contains(c)) out.add(c);
        }
        if (out.size() != 3) throw new Rejected("Choose three cards to throw away.");
        int named = in.get("suit") == null || in.get("suit").length() != 1 ? NONE : SUITS.indexOf(in.get("suit"));
        hands.get(seat).removeAll(out);
        kitty.addAll(out);
        fresh.clear();
        if (trumps() == NONE && hands.get(seat).contains(Cards.JOKER)) jokerSuit = named;
        phase = "play";
    }

    private int card(int seat, String code) {
        for (int c : hands.get(seat)) if (Cards.code(c).equals(code)) return c;
        throw new Rejected("You don't have that card.");
    }

    // ---- Tricks ----

    private boolean sittingOut(int seat) {
        return misere() && !phase.equals("bid") && seat != contractor && team(seat) == team(contractor);
    }

    private void play(int seat, Map<String, String> in, long now) {
        int c = card(seat, String.valueOf(in.get("card")));
        if (!legal(seat).contains(c)) {
            throw new Rejected(trickCards.isEmpty() ? "You can't lead the joker now. Every suit has been led."
                    : looseJoker(c) || suitOf(c) != led ? "You have to play a card that's allowed. Follow suit if you can."
                    : "You can't play that card.");
        }
        if (trickCards.isEmpty()) {
            if (looseJoker(c)) {
                if (ledSuits.size() < 4) {
                    int named = in.get("suit") == null || in.get("suit").length() != 1
                            ? NONE : SUITS.indexOf(in.get("suit"));
                    if (named == NONE || ledSuits.contains(named)) {
                        throw new Rejected("Name a suit that hasn't been led yet.");
                    }
                    led = named;
                }
            } else {
                led = suitOf(c);
            }
            if (led != NONE && !ledSuits.contains(led)) ledSuits.add(led);
        }
        hands.get(seat).remove((Integer) c);
        trickSeats.add(seat);
        trickCards.add(c);
        int players = ids.size() - (misere() && teams == 2 ? 1 : 0);
        if (trickCards.size() < players) {
            do turn = (turn + 1) % ids.size(); while (sittingOut(turn));
            return;
        }
        int best = 0;
        for (int i = 1; i < trickCards.size(); i++) {
            if (power(trickCards.get(i), led) > power(trickCards.get(best), led)) best = i;
        }
        trickWinner = trickSeats.get(best);
        tricks[trickWinner]++;
        played++;
        phase = "trick";
        wakeAt = now + TRICK_PAUSE;
    }

    @Override
    boolean tick(long now) {
        if (over || !phase.equals("trick") || now < wakeAt) return false;
        turn = trickWinner;
        clearTrick();
        if (played == 10 || misere() && tricks[contractor] > 0) score();
        else phase = "play";
        return true;
    }

    private void score() {
        phase = "done";
        int value = value(contract), mine = team(contractor), took = 0;
        int[] change = new int[teams];
        for (int i = 0; i < ids.size(); i++) {
            if (team(i) == mine) took += tricks[i];
            else if (!misere()) change[team(i)] += 10 * tricks[i];
        }
        boolean made = misere() ? took == 0 : took >= level(contract);
        change[mine] = !made ? -value : !misere() && took == 10 ? Math.max(value, 250) : value;
        List<Integer> changes = new ArrayList<>();
        for (int t = 0; t < teams; t++) {
            scores[t] += change[t];
            changes.add(change[t]);
        }
        result = new LinkedHashMap<>(Json.obj("made", made, "took", took, "changes", changes));
        // 500 only counts when you get there on your own bid.
        if (made && scores[mine] >= 500) finish(members(mine));
        else if (scores[mine] <= -500) finish(leaders());
    }

    private List<Integer> members(int team) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) if (team(i) == team) out.add(ids.get(i));
        return out;
    }

    // ---- Everything else ----

    @Override
    List<Integer> seated() {
        return new ArrayList<>(ids);
    }

    @Override
    int turn() {
        return !over && (phase.equals("bid") || phase.equals("kitty") || phase.equals("play")) ? ids.get(turn) : 0;
    }

    @Override
    void autoPlay(long now) {
        if (turn() == 0) return;
        Map<String, String> in = new LinkedHashMap<>();
        if (phase.equals("bid")) {
            in.put("move", "bid");
            in.put("bid", "Pass");
        } else if (phase.equals("kitty")) {
            List<Integer> h = weakestFirst(hands.get(turn));
            in.put("move", "discard");
            in.put("cards", String.join(",", Cards.codes(h.subList(0, 3))));
        } else {
            int c = weakestFirst(legal(turn)).get(0);
            in.put("move", "play");
            in.put("card", Cards.code(c));
            for (int s = 0; s < 4; s++) if (!ledSuits.contains(s)) in.put("suit", SUITS.substring(s, s + 1));
        }
        act(turn(), in, now);
    }

    private List<Integer> weakestFirst(List<Integer> cards) {
        List<Integer> out = new ArrayList<>(cards);
        Collections.sort(out, (a, b) -> Integer.compare(power(a, suitOf(a)), power(b, suitOf(b))));
        return out;
    }

    /** Nobody can carry on a hand of 500 with a player missing, so the game stops. */
    @Override
    void leave(int player, long now) {
        if (over) return;
        abandoned = true;
        message = "A player left, so this game of 500 has stopped";
        finish(new ArrayList<>());
    }

    @Override
    List<Integer> leaders() {
        List<Integer> each = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) each.add(scores[team(i)]);
        return best(ids, each);
    }

    /** Trumps first, then the other suits in alternating colours, high cards first. */
    private List<Integer> sorted(List<Integer> cards) {
        final int trumps = trumps();
        final String order = "SHCD";
        List<Integer> out = new ArrayList<>(cards);
        Collections.sort(out, (a, b) -> {
            int sa = suitOf(a), sb = suitOf(b);
            if (sa != sb) {
                if (sa == NONE || sb == NONE) return sa == NONE ? -1 : 1;
                if (sa == trumps || sb == trumps) return sa == trumps ? -1 : 1;
                return order.indexOf(SUITS.charAt(sa)) - order.indexOf(SUITS.charAt(sb));
            }
            return power(b, sb) - power(a, sa);
        });
        return out;
    }

    @Override
    Map<String, Object> publicView() {
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            boolean open = contract.equals("OM") && i == contractor && played > 0;
            list.add(Json.obj("id", ids.get(i), "team", team(i), "count", hands.get(i).size(),
                    "bid", bids[i], "tricks", tricks[i], "dealer", i == dealer, "out", sittingOut(i),
                    "cards", open ? Cards.codes(sorted(hands.get(i))) : null));
        }
        List<Object> trick = new ArrayList<>();
        for (int i = 0; i < trickCards.size(); i++) {
            trick.add(Json.obj("seat", trickSeats.get(i), "card", Cards.code(trickCards.get(i))));
        }
        List<Integer> totals = new ArrayList<>();
        for (int s : scores) totals.add(s);
        return Json.obj("seats", list, "phase", phase, "hand", hand, "scores", totals,
                "contract", contract, "contractor", contractor == NONE ? 0 : ids.get(contractor),
                "value", contract.isEmpty() ? 0 : value(contract), "trick", trick,
                "led", led == NONE ? "" : SUITS.substring(led, led + 1),
                "jokerSuit", jokerSuit == NONE ? "" : SUITS.substring(jokerSuit, jokerSuit + 1),
                "trickWinner", trickWinner == NONE ? 0 : ids.get(trickWinner), "result", result, "note", note);
    }

    @Override
    Map<String, Object> privateView(int player) {
        int seat = ids.indexOf(player);
        if (seat < 0) throw new Rejected("You're not in this game.");
        Map<String, Object> v = Json.obj("cards", Cards.codes(sorted(hands.get(seat))),
                "fresh", seat == contractor ? Cards.codes(fresh) : new ArrayList<>(), "out", sittingOut(seat));
        if (turn() != player) return v;
        if (phase.equals("bid")) {
            List<Object> can = new ArrayList<>();
            for (String b : BIDS) if (mayBid(b)) can.add(b);
            v.put("bids", can);
        } else if (phase.equals("play")) {
            v.put("legal", Cards.codes(legal(seat)));
            List<Object> free = new ArrayList<>();
            for (int s = 0; s < 4; s++) if (!ledSuits.contains(s)) free.add(SUITS.substring(s, s + 1));
            // Only needed when leading a joker that has no suit.
            v.put("nameSuit", trickCards.isEmpty() && trumps() == NONE && jokerSuit == NONE ? free : new ArrayList<>());
        }
        return v;
    }
}
