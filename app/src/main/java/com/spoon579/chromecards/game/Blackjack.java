package com.spoon579.chromecards.game;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Blackjack against an automatic dealer, who stands on every 17. Blackjack pays
 * 3 to 2; double on any first two cards, including after a split; split aces
 * get one card each. The winner is whoever is furthest ahead after the last round.
 */
final class Blackjack extends Game {

    private static final long serialVersionUID = 1;

    static final int MIN_BET = 10;
    private static final int DECKS = 6, MAX_HANDS = 4;
    private static final long DEALER_PAUSE = 1200;

    static final class Hand implements Serializable {
        private static final long serialVersionUID = 1;
        final List<Integer> cards = new ArrayList<>();
        int bet;
        boolean done, split;
        String result = "";         // blackjack, win, push, lose, bust

        Hand(int bet) {
            this.bet = bet;
        }
    }

    static final class Seat implements Serializable {
        private static final long serialVersionUID = 1;
        final int id;
        int chips, bet, bought;     // bought: chips they have been given in all
        final List<Hand> hands = new ArrayList<>();

        Seat(int id, int chips) {
            this.id = id;
            this.chips = this.bought = chips;
        }

        int net() {
            return chips - bought;
        }
    }

    final List<Seat> seats = new ArrayList<>();
    final List<Integer> dealer = new ArrayList<>();
    private ArrayList<Integer> shoe = new ArrayList<>();
    private final int startChips, rounds;       // rounds 0 = keep going until stopped
    int round = 1;
    String phase = "bet";                       // bet, play, dealer, done
    private boolean revealed;
    private int seatIdx, handIdx;
    private long wakeAt;

    Blackjack(List<Integer> players, int startChips, int rounds, Random rng) {
        super(rng);
        this.startChips = startChips;
        this.rounds = rounds;
        for (int id : players) seats.add(new Seat(id, startChips));
    }

    @Override
    String key() {
        return "blackjack";
    }

    // ---- Counting ----

    /** The best total: an ace counts 11 unless that would go over 21. */
    static int total(List<Integer> cards) {
        int sum = 0;
        boolean ace = false;
        for (int c : cards) {
            sum += value(c);
            ace |= Cards.rank(c) == 14;
        }
        return ace && sum + 10 <= 21 ? sum + 10 : sum;
    }

    private static int value(int card) {
        int r = Cards.rank(card);
        return r == 14 ? 1 : Math.min(r, 10);
    }

    private static boolean natural(Hand h) {
        return !h.split && h.cards.size() == 2 && total(h.cards) == 21;
    }

    // ---- Playing ----

    @Override
    void act(int player, Map<String, String> in, long now) {
        Seat s = seat(player);
        String move = String.valueOf(in.get("move"));
        switch (move) {
            case "bet":
                bet(s, number(in, "amount"), now);
                return;
            case "deal":
                if (!phase.equals("bet")) return;
                if (s.bet == 0) throw new Rejected("Place your own bet first.");
                deal(now);
                return;
            case "next":
                if (!phase.equals("done") || over) return;      // someone else got in first
                round++;
                clear();
                return;
            case "rebuy":
                if (over || s.chips > 0 || phase.equals("play") || phase.equals("dealer") || s.bet > 0) {
                    throw new Rejected("You can buy back in between rounds, once you're out of chips.");
                }
                s.chips = startChips;
                s.bought += startChips;
                return;
            default:
        }
        if (turn() != player) throw new Rejected("It isn't your turn.");
        Hand h = s.hands.get(handIdx);
        switch (move) {
            case "hit":
                h.cards.add(Cards.draw(shoe));
                break;
            case "stand":
                h.done = true;
                break;
            case "double":
                if (!canDouble(s, h)) throw new Rejected("You can't double this hand.");
                s.chips -= h.bet;
                h.bet *= 2;
                h.cards.add(Cards.draw(shoe));
                h.done = true;
                break;
            case "split":
                if (!canSplit(s, h)) throw new Rejected("You can't split this hand.");
                s.chips -= h.bet;
                Hand other = new Hand(h.bet);
                other.cards.add(h.cards.remove(1));
                h.cards.add(Cards.draw(shoe));
                other.cards.add(Cards.draw(shoe));
                h.split = other.split = true;
                if (Cards.rank(h.cards.get(0)) == 14) h.done = other.done = true;
                s.hands.add(handIdx + 1, other);
                break;
            default:
                throw new Rejected("That isn't a move in this game.");
        }
        advance(now);
    }

    private void bet(Seat s, int amount, long now) {
        if (!phase.equals("bet")) throw new Rejected("The cards are already out.");
        int have = s.chips + s.bet;
        if (amount > have) throw new Rejected("You don't have that many chips.");
        if (amount <= 0 || amount != have && (amount < MIN_BET || amount % MIN_BET != 0)) {
            throw new Rejected("Bet in tens, or everything you have.");
        }
        s.chips = have - amount;
        s.bet = amount;
        dealIfReady(now);
    }

    private void dealIfReady(long now) {
        boolean any = false;
        for (Seat s : seats) {
            if (s.bet == 0 && s.chips > 0) return;
            any |= s.bet > 0;
        }
        if (any) deal(now);
    }

    private void deal(long now) {
        if (shoe.size() < 52 * DECKS / 4) {
            shoe.clear();
            for (int i = 0; i < DECKS; i++) shoe.addAll(Cards.shuffledDeck(rng));
            Collections.shuffle(shoe, rng);
        }
        for (Seat s : seats) {
            if (s.bet > 0) s.hands.add(new Hand(s.bet));
        }
        for (int i = 0; i < 2; i++) {
            for (Seat s : seats) for (Hand h : s.hands) h.cards.add(Cards.draw(shoe));
            dealer.add(Cards.draw(shoe));
        }
        begin(now);
    }

    /** Starts play once the first cards are out. */
    void begin(long now) {
        phase = "play";
        seatIdx = handIdx = 0;
        if (total(dealer) == 21) {          // the dealer checks before anyone plays
            for (Seat s : seats) for (Hand h : s.hands) h.done = true;
        }
        advance(now);
    }

    /** Finds the next hand that still needs a decision, or hands over to the dealer. */
    private void advance(long now) {
        for (; seatIdx < seats.size(); seatIdx++, handIdx = 0) {
            List<Hand> hands = seats.get(seatIdx).hands;
            for (; handIdx < hands.size(); handIdx++) {
                Hand h = hands.get(handIdx);
                int t = total(h.cards);
                if (t > 21) h.result = "bust";
                if (t >= 21) h.done = true;
                if (!h.done) return;
            }
        }
        phase = "dealer";
        wakeAt = now + DEALER_PAUSE;
    }

    @Override
    boolean tick(long now) {
        if (!phase.equals("dealer") || now < wakeAt) return false;
        wakeAt = now + DEALER_PAUSE;
        if (!revealed) {
            revealed = true;
            return true;
        }
        boolean contest = false;            // is there a hand the dealer still has to beat?
        for (Seat s : seats) for (Hand h : s.hands) contest |= !h.result.equals("bust") && !natural(h);
        if (contest && total(dealer) < 17) {
            dealer.add(Cards.draw(shoe));
            return true;
        }
        settle();
        return true;
    }

    private void settle() {
        int d = total(dealer);
        boolean dealerNatural = d == 21 && dealer.size() == 2;
        for (Seat s : seats) {
            for (Hand h : s.hands) {
                int t = total(h.cards);
                if (t > 21) h.result = "bust";
                else if (natural(h) && !dealerNatural) h.result = "blackjack";
                else if (dealerNatural && !natural(h)) h.result = "lose";
                else h.result = d > 21 || t > d ? "win" : t == d ? "push" : "lose";
                s.chips += paid(h);
            }
            s.bet = 0;
        }
        phase = "done";
        if (rounds > 0 && round >= rounds) finish(leaders());
    }

    /** What comes back to the player, including their own bet. */
    static int paid(Hand h) {
        switch (h.result) {
            case "blackjack": return h.bet * 5 / 2;
            case "win": return h.bet * 2;
            case "push": return h.bet;
            default: return 0;
        }
    }

    private void clear() {
        phase = "bet";
        revealed = false;
        dealer.clear();
        for (Seat s : seats) s.hands.clear();
    }

    private static boolean canDouble(Seat s, Hand h) {
        return h.cards.size() == 2 && s.chips >= h.bet;
    }

    private static boolean canSplit(Seat s, Hand h) {
        return h.cards.size() == 2 && s.chips >= h.bet && s.hands.size() < MAX_HANDS
                && value(h.cards.get(0)) == value(h.cards.get(1));
    }

    // ---- Everything else ----

    private Seat seat(int player) {
        for (Seat s : seats) if (s.id == player) return s;
        throw new Rejected("You're not in this game.");
    }

    @Override
    List<Integer> seated() {
        List<Integer> out = new ArrayList<>();
        for (Seat s : seats) out.add(s.id);
        return out;
    }

    @Override
    int turn() {
        return phase.equals("play") && seatIdx < seats.size() ? seats.get(seatIdx).id : 0;
    }

    @Override
    void autoPlay(long now) {
        if (turn() == 0) return;
        boolean low = total(seats.get(seatIdx).hands.get(handIdx).cards) < 12;
        act(turn(), Collections.singletonMap("move", low ? "hit" : "stand"), now);
    }

    @Override
    String nextLabel() {
        return phase.equals("done") && !over ? "Next round" : "";
    }

    @Override
    void proceed(long now) {
        round++;
        clear();
    }

    @Override
    void leave(int player, long now) {
        int at = seats.indexOf(seat(player));
        seats.remove(at);
        if (over) return;
        if (seats.isEmpty()) {
            finish(new ArrayList<>());
        } else if (phase.equals("play")) {
            if (at < seatIdx) seatIdx--;
            else if (at == seatIdx) handIdx = 0;
            advance(now);
        } else if (phase.equals("bet")) {
            dealIfReady(now);
        }
    }

    @Override
    List<Integer> leaders() {
        List<Integer> scores = new ArrayList<>();
        for (Seat s : seats) {
            int riding = 0;
            if (!phase.equals("done")) {
                if (s.hands.isEmpty()) riding = s.bet;
                for (Hand h : s.hands) riding += h.bet;
            }
            scores.add(s.net() + riding);
        }
        return best(seated(), scores);
    }

    @Override
    Map<String, Object> publicView() {
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            List<Object> hands = new ArrayList<>();
            int back = 0, bet = 0;
            for (int j = 0; j < s.hands.size(); j++) {
                Hand h = s.hands.get(j);
                hands.add(Json.obj("cards", Cards.codes(h.cards), "bet", h.bet, "total", total(h.cards),
                        "natural", natural(h), "result", h.result,
                        "now", turn() == s.id && j == handIdx));
                back += paid(h);
                bet += h.bet;
            }
            list.add(Json.obj("id", s.id, "chips", s.chips, "bet", s.hands.isEmpty() ? s.bet : bet,
                    "hands", hands, "net", s.net(), "won", phase.equals("done") ? back - bet : 0));
        }
        // The face-down card is left out entirely until it is turned over.
        List<Object> cards = new ArrayList<>(Cards.codes(dealer));
        if (!revealed && cards.size() > 1) cards.set(1, null);
        return Json.obj("seats", list, "dealer", cards, "dealerTotal", revealed ? total(dealer) : 0,
                "phase", phase, "round", round, "rounds", rounds);
    }

    @Override
    Map<String, Object> privateView(int player) {
        Seat s = seat(player);
        Map<String, Object> v = Json.obj("chips", s.chips, "bet", s.bet,
                "canRebuy", !over && s.chips == 0 && s.bet == 0
                        && (phase.equals("bet") || phase.equals("done")), "rebuy", startChips);
        if (turn() == player) {
            Hand h = s.hands.get(handIdx);
            v.put("canDouble", canDouble(s, h));
            v.put("canSplit", canSplit(s, h));
            v.put("stake", h.bet);
        }
        return v;
    }
}
