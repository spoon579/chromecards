package com.spoon579.chromecards.game;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;

/** No-limit Texas Hold'em, played for chips until one player has them all. */
final class Holdem extends Game {

    private static final long serialVersionUID = 1;

    private static final int[] BIG_BLINDS =
            {20, 40, 60, 100, 150, 200, 300, 400, 600, 1000, 1500, 2000, 3000, 5000, 10000};
    private static final long STREET_PAUSE = 1100;
    private static final long RUNOUT_PAUSE = 2200;

    static final class Seat implements Serializable {
        private static final long serialVersionUID = 1;
        final int id;
        int chips;
        int bet;            // put in on this street
        int total;          // put in over the whole hand
        List<Integer> hole = new ArrayList<>();
        boolean inHand, folded, acted, shown, gone;
        String did = "";    // last action, in words
        int won;
        String handName = "";

        Seat(int id, int chips) {
            this.id = id;
            this.chips = chips;
        }

        boolean live() {
            return inHand && !folded;
        }

        boolean canBet() {
            return live() && chips > 0;
        }
    }

    final List<Seat> seats = new ArrayList<>();
    final List<Integer> board = new ArrayList<>();
    private final int startChips;
    private final int handsPerLevel;     // 0 = blinds never go up
    private List<Integer> deck;
    int button = -1;
    private int turnIdx = -1;
    int hand = 0;
    int bigBlind;
    int toMatch;
    int minRaise;
    String phase = "done";               // bet, pause (between streets), done
    private long wakeAt;
    /** Who won each pot of the last hand. Null in a game saved before this was added. */
    private ArrayList<Object> results = new ArrayList<>();

    Holdem(List<Integer> players, int startChips, int handsPerLevel, Random rng, long now) {
        super(rng);
        this.startChips = startChips;
        this.handsPerLevel = handsPerLevel;
        for (int id : players) seats.add(new Seat(id, startChips));
        button = rng.nextInt(seats.size());
        deal(now);
    }

    @Override
    String key() {
        return "holdem";
    }

    // ---- Dealing ----

    private void deal(long now) {
        hand++;
        int level = handsPerLevel == 0 ? 0 : (hand - 1) / handsPerLevel;
        bigBlind = BIG_BLINDS[Math.min(level, BIG_BLINDS.length - 1)];
        deck = Cards.shuffledDeck(rng);
        board.clear();
        results = new ArrayList<>();
        int playing = 0;
        for (Seat s : seats) {
            s.inHand = !s.gone && s.chips > 0;
            s.folded = s.acted = s.shown = false;
            s.bet = s.total = s.won = 0;
            s.did = s.handName = "";
            s.hole.clear();
            if (s.inHand) playing++;
        }
        button = nextInHand(button);
        for (int round = 0; round < 2; round++) {
            for (Seat s : seats) if (s.inHand) s.hole.add(Cards.draw(deck));
        }
        // With two players the dealer posts the small blind and acts first.
        int small = playing == 2 ? button : nextInHand(button);
        int big = nextInHand(small);
        put(seats.get(small), bigBlind / 2);
        seats.get(small).did = "Small blind";
        put(seats.get(big), bigBlind);
        seats.get(big).did = "Big blind";
        toMatch = bigBlind;
        minRaise = bigBlind;
        phase = "bet";
        message = "Hand " + hand + ". Blinds " + bigBlind / 2 + " and " + bigBlind + ".";
        turnIdx = big;
        advance(now);
    }

    private int nextInHand(int from) {
        for (int i = 1; i <= seats.size(); i++) {
            int idx = (from + i) % seats.size();
            if (seats.get(idx).inHand) return idx;
        }
        return from;
    }

    private static void put(Seat s, int amount) {
        int n = Math.min(amount, s.chips);
        s.chips -= n;
        s.bet += n;
        s.total += n;
    }

    // ---- Betting ----

    @Override
    void act(int player, Map<String, String> in, long now) {
        Seat s = seat(player);
        String move = String.valueOf(in.get("move"));
        switch (move) {
            case "deal":
                if (!phase.equals("done") || over) return;   // someone else got in first
                deal(now);
                return;
            case "rebuy":
                if (over || s.chips > 0 || s.live()) throw new Rejected("You still have chips.");
                s.chips = startChips;
                return;
            case "show":
                if (phase.equals("done") && s.inHand) s.shown = true;
                return;
            default:
        }
        if (!phase.equals("bet") || turnIdx < 0 || seats.get(turnIdx) != s) {
            throw new Rejected("It isn't your turn.");
        }
        int owed = toMatch - s.bet;
        switch (move) {
            case "fold":
                s.folded = true;
                s.did = "Fold";
                break;
            case "check":
                if (owed > 0) throw new Rejected("There's a bet to call.");
                s.did = "Check";
                break;
            case "call":
                if (owed <= 0) throw new Rejected("There's nothing to call.");
                put(s, owed);
                s.did = s.chips == 0 ? "All in" : "Call";
                break;
            case "raise":
                raiseTo(s, number(in, "to"));
                break;
            default:
                throw new Rejected("That isn't a move in this game.");
        }
        s.acted = true;
        advance(now);
    }

    private void raiseTo(Seat s, int to) {
        if (!mayRaise(s)) throw new Rejected("You can only call or fold here.");
        int most = s.bet + s.chips;
        if (to > most) throw new Rejected("You don't have that many chips.");
        if (to <= toMatch || to < toMatch + minRaise && to != most) {
            throw new Rejected("The least you can make it is " + Math.min(most, toMatch + minRaise) + ".");
        }
        boolean first = toMatch == 0;
        int by = to - toMatch;
        put(s, to - s.bet);
        toMatch = to;
        // A short all-in doesn't let people who have already acted raise again.
        if (by >= minRaise) {
            minRaise = by;
            for (Seat o : seats) if (o != s) o.acted = false;
        }
        s.did = s.chips == 0 ? "All in" : (first ? "Bet" : "Raise");
    }

    private boolean mayRaise(Seat s) {
        if (s.acted || s.bet + s.chips <= toMatch) return false;
        for (Seat o : seats) if (o != s && o.canBet()) return true;
        return false;       // everyone else is all in
    }

    private boolean owesAction(Seat s) {
        if (!s.canBet() || s.acted && s.bet >= toMatch) return false;
        int most = 0, bettors = 0;
        for (Seat o : seats) {
            if (o.canBet()) bettors++;
            if (o != s && o.live()) most = Math.max(most, o.bet);
        }
        // Nobody left to bet against, and nothing owed.
        return bettors > 1 || s.bet < most;
    }

    /** Moves on to the next player, the next street, or the end of the hand. */
    private void advance(long now) {
        int live = 0;
        Seat last = null;
        for (Seat s : seats) {
            if (s.live()) {
                live++;
                last = s;
            }
        }
        if (live <= 1) {
            payOut(false, last, now);
            return;
        }
        for (int i = 1; i <= seats.size(); i++) {
            int idx = (turnIdx + i) % seats.size();
            if (owesAction(seats.get(idx))) {
                turnIdx = idx;
                return;
            }
        }
        turnIdx = -1;
        returnUncalled();
        phase = "pause";
        wakeAt = now + (allIn() ? RUNOUT_PAUSE : STREET_PAUSE);
    }

    /** Gives back the part of the biggest bet that nobody matched. */
    private void returnUncalled() {
        Seat top = null;
        int second = 0;
        for (Seat s : seats) {
            if (!s.inHand) continue;
            if (top == null || s.total > top.total) {
                if (top != null) second = Math.max(second, top.total);
                top = s;
            } else {
                second = Math.max(second, s.total);
            }
        }
        if (top == null || !top.live() || top.total == second) return;
        int extra = top.total - second;
        top.total -= extra;
        top.bet -= Math.min(extra, top.bet);
        top.chips += extra;
    }

    /** No more betting is possible, so the remaining cards are just dealt out. */
    private boolean allIn() {
        int bettors = 0;
        for (Seat s : seats) if (s.canBet()) bettors++;
        return bettors <= 1;
    }

    @Override
    boolean tick(long now) {
        if (!phase.equals("pause") || now < wakeAt) return false;
        for (Seat s : seats) {
            s.bet = 0;
            s.acted = false;
            if (s.live() && s.chips > 0) s.did = "";
        }
        toMatch = 0;
        minRaise = bigBlind;
        if (board.size() == 5) {
            payOut(true, null, now);
            return true;
        }
        int n = board.isEmpty() ? 3 : 1;
        for (int i = 0; i < n; i++) board.add(Cards.draw(deck));
        message = n == 3 ? "The flop" : board.size() == 4 ? "The turn" : "The river";
        phase = "bet";
        turnIdx = button;
        advance(now);
        return true;
    }

    // ---- Paying out ----

    private void payOut(boolean showdown, Seat only, long now) {
        results = new ArrayList<>();
        phase = "done";
        turnIdx = -1;
        List<Integer> order = new ArrayList<>();        // clockwise from the dealer's left
        for (int i = 1; i <= seats.size(); i++) order.add((button + i) % seats.size());

        // Slice the chips into a main pot and side pots at each amount put in.
        TreeSet<Integer> levels = new TreeSet<>();
        for (Seat s : seats) if (s.inHand && s.total > 0) levels.add(s.total);
        int below = 0, carried = 0;
        List<Integer> potSizes = new ArrayList<>();
        List<List<Seat>> potSeats = new ArrayList<>();
        for (int level : levels) {
            int size = 0, payers = 0;
            List<Seat> can = new ArrayList<>();
            for (int idx : order) {
                Seat s = seats.get(idx);
                if (!s.inHand) continue;
                int part = Math.min(s.total, level) - Math.min(s.total, below);
                if (part > 0) {
                    size += part;
                    payers++;
                }
                if (s.live() && s.total >= level) can.add(s);
            }
            below = level;
            if (can.isEmpty()) {
                carried += size;            // only from someone who left mid-hand
            } else if (payers == 1 && can.size() == 1) {
                can.get(0).chips += size;   // the part of a bet nobody could call
                can.get(0).total -= size;
            } else if (!potSeats.isEmpty() && potSeats.get(potSeats.size() - 1).equals(can)) {
                int last = potSizes.size() - 1;     // same people can win it, so it's the same pot
                potSizes.set(last, potSizes.get(last) + size);
            } else {
                potSizes.add(size);
                potSeats.add(can);
            }
        }
        if (carried > 0) {
            if (potSizes.isEmpty()) {
                List<Seat> can = new ArrayList<>();
                for (int idx : order) if (seats.get(idx).live()) can.add(seats.get(idx));
                potSizes.add(carried);
                potSeats.add(can);
            } else {
                potSizes.set(0, potSizes.get(0) + carried);
            }
        }

        if (showdown) {
            for (Seat s : seats) {
                if (!s.live()) continue;
                s.shown = true;
                s.handName = best(s).name;
            }
        }
        for (int p = 0; p < potSizes.size(); p++) {
            List<Seat> winners = new ArrayList<>();
            long top = -1;
            for (Seat s : potSeats.get(p)) {
                long score = showdown ? best(s).score : 0;
                if (score > top) {
                    top = score;
                    winners.clear();
                }
                if (score == top) winners.add(s);
            }
            if (winners.isEmpty()) continue;
            int share = potSizes.get(p) / winners.size(), odd = potSizes.get(p) % winners.size();
            for (Seat s : winners) {
                int n = share + (odd-- > 0 ? 1 : 0);
                s.chips += n;
                s.won += n;
            }
            List<Integer> ids = new ArrayList<>();
            for (Seat s : winners) ids.add(s.id);
            results.add(new LinkedHashMap<>(Json.obj("size", potSizes.get(p), "winners", ids,
                    "handName", winners.get(0).handName)));
        }
        for (Seat s : seats) s.bet = 0;
        message = "";

        List<Integer> left = new ArrayList<>();
        for (Seat s : seats) if (!s.gone && s.chips > 0) left.add(s.id);
        if (left.size() <= 1) finish(left);
    }

    /** Their own two cards first, then the table's. */
    private List<Integer> cards(Seat s) {
        List<Integer> all = new ArrayList<>(s.hole);
        all.addAll(board);
        return all;
    }

    private HandRank best(Seat s) {
        return HandRank.of(cards(s));
    }

    // ---- Everything else ----

    private Seat seat(int player) {
        for (Seat s : seats) if (s.id == player && !s.gone) return s;
        throw new Rejected("You're not in this game.");
    }

    @Override
    List<Integer> seated() {
        List<Integer> out = new ArrayList<>();
        for (Seat s : seats) if (!s.gone) out.add(s.id);
        return out;
    }

    @Override
    int turn() {
        return phase.equals("bet") && turnIdx >= 0 ? seats.get(turnIdx).id : 0;
    }

    @Override
    void autoPlay(long now) {
        if (turn() == 0) return;
        boolean free = seats.get(turnIdx).bet >= toMatch;
        act(turn(), java.util.Collections.singletonMap("move", free ? "check" : "fold"), now);
    }

    @Override
    String nextLabel() {
        return phase.equals("done") && !over ? "Deal next hand" : "";
    }

    @Override
    void proceed(long now) {
        deal(now);
    }

    @Override
    void leave(int player, long now) {
        Seat s = seat(player);
        boolean wasTurn = turn() == player;
        boolean wasLive = s.live();
        s.gone = true;
        s.folded = true;
        s.chips = 0;
        s.did = "Left";
        if (phase.equals("done")) {
            List<Integer> left = new ArrayList<>();
            for (Seat o : seats) if (!o.gone && o.chips > 0) left.add(o.id);
            if (!over && left.size() <= 1) finish(left);
        } else if (wasLive) {
            int live = 0;
            for (Seat o : seats) if (o.live()) live++;
            if (wasTurn || live <= 1) {
                advance(now);
            } else if (phase.equals("bet") && !owesAction(seats.get(turnIdx))) {
                advance(now);
            }
        }
    }

    @Override
    List<Integer> leaders() {
        List<Integer> ids = new ArrayList<>(), chips = new ArrayList<>();
        for (Seat s : seats) {
            if (s.gone) continue;
            ids.add(s.id);
            chips.add(s.chips + s.total * (phase.equals("done") ? 0 : 1));
        }
        return best(ids, chips);
    }

    @Override
    Map<String, Object> publicView() {
        boolean runout = phase.equals("pause") && allIn();
        List<Object> list = new ArrayList<>();
        int pot = 0;
        long top = -1;
        for (Seat s : seats) if (wonShowdown(s)) top = Math.max(top, best(s).score);
        for (int i = 0; i < seats.size(); i++) {
            Seat s = seats.get(i);
            pot += s.total;
            boolean open = s.inHand && !s.gone && (s.shown || runout && !s.folded);
            if (s.gone) continue;
            Map<String, Object> v = Json.obj("id", s.id, "chips", s.chips, "bet", s.bet, "did", s.did,
                    "inHand", s.inHand, "folded", s.folded, "allIn", s.live() && s.chips == 0
                            && !phase.equals("done"),
                    "dealer", i == button, "won", s.won, "handName", s.handName,
                    "cards", open ? Cards.codes(s.hole) : null);
            if (wonShowdown(s)) {
                v.put("core", Cards.codes(HandRank.core(cards(s))));
                v.put("five", Cards.codes(HandRank.five(cards(s))));
                v.put("best", best(s).score == top);    // not someone who only won a side pot
            }
            list.add(v);
        }
        return Json.obj("seats", list, "board", Cards.codes(board), "pot", pot, "phase", phase,
                "pots", phase.equals("done") ? new ArrayList<>() : potsSoFar(),
                "results", results == null || !phase.equals("done") ? new ArrayList<>() : results,
                "hand", hand, "small", bigBlind / 2, "big", bigBlind);
    }

    /**
     * The main pot and side pots so far. A new one starts at each amount somebody
     * is all in for, listing who is still able to win it.
     */
    private List<Object> potsSoFar() {
        TreeSet<Integer> caps = new TreeSet<>();
        for (Seat s : seats) if (s.live() && s.chips == 0) caps.add(s.total);
        List<Object> out = new ArrayList<>();
        if (caps.isEmpty()) return out;
        caps.add(Integer.MAX_VALUE);
        int below = 0;
        for (int cap : caps) {
            int size = 0;
            List<Integer> can = new ArrayList<>();
            for (Seat s : seats) {
                if (!s.inHand) continue;
                size += Math.min(s.total, cap) - Math.min(s.total, below);
                if (s.live() && (s.chips > 0 || s.total >= cap)) can.add(s.id);
            }
            below = cap;
            if (size > 0) out.add(Json.obj("size", size, "can", can));
        }
        return out;
    }

    private boolean wonShowdown(Seat s) {
        return phase.equals("done") && !s.gone && s.won > 0 && !s.handName.isEmpty();
    }

    @Override
    Map<String, Object> privateView(int player) {
        Seat s = seat(player);
        Map<String, Object> v = Json.obj("cards", Cards.codes(s.hole), "chips", s.chips,
                "folded", s.folded, "inHand", s.inHand, "shown", s.shown, "total", s.total,
                "canRebuy", !over && s.chips == 0 && !s.live(), "rebuy", startChips);
        if (s.inHand && !s.hole.isEmpty()) {
            v.put("handName", best(s).name);
            v.put("core", Cards.codes(HandRank.core(cards(s))));
        }
        if (turn() == player) {
            int most = s.bet + s.chips;
            v.put("owed", Math.min(toMatch - s.bet, s.chips));
            v.put("mayRaise", mayRaise(s));
            v.put("minTo", Math.min(most, toMatch + minRaise));
            v.put("maxTo", most);
            v.put("bet", s.bet);
            v.put("toMatch", toMatch);
        }
        return v;
    }
}
