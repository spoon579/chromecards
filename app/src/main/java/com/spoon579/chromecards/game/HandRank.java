package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.List;

/** The best five-card poker hand in up to seven cards. A higher score wins. */
final class HandRank {

    final long score;
    final String name;

    private HandRank(int category, String name, int... kickers) {
        long s = category;
        for (int i = 0; i < 5; i++) s = s * 16 + (i < kickers.length ? kickers[i] : 0);
        this.score = s;
        this.name = name;
    }

    static HandRank of(List<Integer> cards) {
        int[] count = new int[15];
        int[] suitCount = new int[4];
        int[] suitMask = new int[4];
        int mask = 0;
        for (int c : cards) {
            int r = Cards.rank(c), s = Cards.suit(c);
            count[r]++;
            suitCount[s]++;
            suitMask[s] |= 1 << r;
            mask |= 1 << r;
        }

        int flush = -1;
        for (int s = 0; s < 4; s++) if (suitCount[s] >= 5) flush = s;
        if (flush >= 0) {
            int top = straightTop(suitMask[flush]);
            if (top == 14) return new HandRank(8, "a royal flush", 14);
            if (top > 0) return new HandRank(8, "a straight flush to the " + Cards.name(top), top);
        }

        int quad = 0, trip = 0, pair = 0, pair2 = 0;
        for (int r = 14; r >= 2; r--) {
            if (count[r] == 4 && quad == 0) quad = r;
            else if (count[r] == 3 && trip == 0) trip = r;
            else if (count[r] >= 2 && pair == 0) pair = r;     // a second triple fills a house
            else if (count[r] >= 2 && pair2 == 0) pair2 = r;
        }

        if (quad > 0) {
            return new HandRank(7, "four " + Cards.plural(quad), quad, top(mask, 1, quad, 0)[0]);
        }
        if (trip > 0 && pair > 0) {
            return new HandRank(6, "a full house, " + Cards.plural(trip) + " over "
                    + Cards.plural(pair), trip, pair);
        }
        if (flush >= 0) {
            int[] k = top(suitMask[flush], 5, 0, 0);
            return new HandRank(5, "a flush, " + Cards.name(k[0]) + " high", k);
        }
        int straight = straightTop(mask);
        if (straight > 0) {
            return new HandRank(4, "a straight to the " + Cards.name(straight), straight);
        }
        if (trip > 0) {
            int[] k = top(mask, 2, trip, 0);
            return new HandRank(3, "three " + Cards.plural(trip), trip, k[0], k[1]);
        }
        if (pair2 > 0) {
            return new HandRank(2, "two pair, " + Cards.plural(pair) + " and " + Cards.plural(pair2),
                    pair, pair2, top(mask, 1, pair, pair2)[0]);
        }
        if (pair > 0) {
            int[] k = top(mask, 3, pair, 0);
            return new HandRank(1, "a pair of " + Cards.plural(pair), pair, k[0], k[1], k[2]);
        }
        int[] k = top(mask, 5, 0, 0);
        return new HandRank(0, Cards.name(k[0]) + " high", k);
    }

    /**
     * The five cards that make the best hand, or all of them if there are fewer.
     * Between equal choices, cards earlier in the list are used first.
     */
    static List<Integer> five(List<Integer> cards) {
        if (cards.size() <= 5) return new ArrayList<>(cards);
        long target = of(cards).score;
        for (int set = 1; ; set++) {
            // Counting in binary with card 0 as the lowest bit tries early cards first.
            if (Integer.bitCount(set) != 5) continue;
            List<Integer> pick = new ArrayList<>();
            for (int i = 0; i < cards.size(); i++) if ((set & 1 << i) != 0) pick.add(cards.get(i));
            if (of(pick).score == target) return pick;
        }
    }

    /** The cards that give the hand its name: just the two for a pair, without the kickers. */
    static List<Integer> core(List<Integer> cards) {
        List<Integer> five = five(cards);
        long category = of(cards).score >> 20;
        if (category >= 4 && category != 7) return five;    // straights, flushes, full houses
        List<Integer> out = new ArrayList<>();
        int high = 0;
        for (int c : five) high = Math.max(high, Cards.rank(c));
        for (int c : five) {
            int same = 0;
            for (int o : five) if (Cards.rank(o) == Cards.rank(c)) same++;
            if (category == 0 ? Cards.rank(c) == high : same > 1) out.add(c);
        }
        return out;
    }

    private static int straightTop(int mask) {
        if ((mask & 1 << 14) != 0) mask |= 1 << 1;     // ace also plays low
        for (int hi = 14; hi >= 5; hi--) {
            int run = 0x1f << (hi - 4);
            if ((mask & run) == run) return hi;
        }
        return 0;
    }

    /** The n highest ranks present, leaving out two given ones; padded with zeros. */
    private static int[] top(int mask, int n, int not1, int not2) {
        int[] out = new int[n];
        int i = 0;
        for (int r = 14; r >= 2 && i < n; r--) {
            if ((mask & 1 << r) != 0 && r != not1 && r != not2) out[i++] = r;
        }
        return out;
    }
}
