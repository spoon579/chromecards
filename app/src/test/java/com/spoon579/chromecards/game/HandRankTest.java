package com.spoon579.chromecards.game;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class HandRankTest {

    static List<Integer> cards(String s) {
        List<Integer> out = new ArrayList<>();
        for (String c : s.split(" ")) out.add(Cards.parse(c));
        return out;
    }

    private static HandRank rank(String s) {
        return HandRank.of(cards(s));
    }

    @Test
    public void namesEachKindOfHand() {
        assertEquals("a royal flush", rank("AS KS QS JS TS 2D 3C").name);
        assertEquals("a straight flush to the five", rank("AH 2H 3H 4H 5H KD KC").name);
        assertEquals("four nines", rank("9H 9S 9D 9C KH KD 2C").name);
        assertEquals("a full house, kings over fours", rank("KH KS KD 4C 4H 2D 3C").name);
        assertEquals("a full house, kings over fours", rank("KH KS KD 4C 4H 4D 3C").name);
        assertEquals("a flush, ace high", rank("AH 9H 7H 4H 2H KD KC").name);
        assertEquals("a straight to the five", rank("AH 2S 3D 4C 5H KD KC").name);
        assertEquals("three sixes", rank("6H 6S 6D KC 2H 9D TC").name);
        assertEquals("two pair, aces and nines", rank("AH AS 9D 9C 4H 4D 2C").name);
        assertEquals("a pair of twos", rank("2H 2S").name);
        assertEquals("queen high", rank("QH 2S").name);
    }

    @Test
    public void everyHandBeatsTheOnesBelow() {
        String[] best = {"AS KS QS JS TS", "9H 8H 7H 6H 5H", "AH 2H 3H 4H 5H", "2H 2S 2D 2C 3H",
                "3H 3S 3D 2C 2H", "2H 3H 4H 5H 7H", "6H 5S 4D 3C 2H", "AH 2S 3D 4C 5H",
                "2H 2S 2D 3C 4H", "3H 3S 2D 2C 4H", "AH AS KD QC JH", "AH AS KD QC TH",
                "2H 2S AD KC QH", "AH KS QD JC 9H", "7H 5S 4D 3C 2H"};
        for (int i = 1; i < best.length; i++) {
            assertTrue(best[i - 1] + " beats " + best[i], rank(best[i - 1]).score > rank(best[i]).score);
        }
    }

    @Test
    public void suitsAndSpareCardsDoNotBreakTies() {
        assertEquals(rank("AH KS QD JC 9H 2D 3C").score, rank("AS KD QC JH 9S 4D 5C").score);
        // Three pairs: the kicker is the best card left, even if it is part of the third pair.
        assertEquals(rank("AH AS KD KC QH QD 2C").score, rank("AH AS KD KC QH 3D 2C").score);
    }

    private static String core(String s) {
        return String.join(" ", Cards.codes(HandRank.core(cards(s))));
    }

    @Test
    public void picksOutTheCardsThatMakeTheHand() {
        assertEquals("7S 7H", core("7S 2D 7H KC 9D 4S 3C"));
        assertEquals("AH AS 9D 9C", core("AH AS 9D 9C 4H 4D 2C"));
        assertEquals("4C 4D 4H 4S", core("4C 4D 4H 4S KC KD 2C"));
        assertEquals("AH 2S 3D 4C 5H", core("AH KD 2S 3D 4C 5H KC"));
        assertEquals("KD", core("KD 2S 9C 7H 4D"));
        assertEquals("QH QS", core("QH QS"));
        // A player's own cards come first, so they are preferred when equal.
        assertEquals("[KS, AH, AS, KD, QC]", Cards.codes(HandRank.five(cards("KS 2D AH AS KD QC QH"))).toString());
    }

    @Test
    public void bestFiveAlwaysScoresTheSameAsAllSeven() {
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < 20000; i++) {
            List<Integer> seven = Cards.shuffledDeck(r).subList(0, 7);
            List<Integer> five = HandRank.five(seven);
            assertEquals(5, five.size());
            assertEquals(HandRank.of(seven).score, HandRank.of(five).score);
            assertTrue(five.containsAll(HandRank.core(seven)));
            assertEquals(HandRank.of(seven).score >> 20, HandRank.of(HandRank.core(seven)).score >> 20);
        }
    }

    /** Known counts for all 2,598,960 five-card hands. */
    @Test
    public void countsOfAllFiveCardHands() {
        int[] seen = new int[9];
        Integer[] h = new Integer[5];
        for (int a = 0; a < 52; a++) for (int b = a + 1; b < 52; b++) for (int c = b + 1; c < 52; c++)
            for (int d = c + 1; d < 52; d++) for (int e = d + 1; e < 52; e++) {
                h[0] = a; h[1] = b; h[2] = c; h[3] = d; h[4] = e;
                seen[(int) (HandRank.of(java.util.Arrays.asList(h)).score >> 20)]++;
            }
        org.junit.Assert.assertArrayEquals(
                new int[]{1302540, 1098240, 123552, 54912, 10200, 5108, 3744, 624, 40}, seen);
    }
}
