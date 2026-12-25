package com.spoon579.chromecards.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** A card is a number from 0 to 51: suit * 13 + (rank - 2), aces high (14). */
final class Cards {

    private static final String RANKS = "23456789TJQKA";
    private static final String SUITS = "CDHS";
    private static final String[] NAMES = {"two", "three", "four", "five", "six", "seven",
            "eight", "nine", "ten", "jack", "queen", "king", "ace"};

    private Cards() {
    }

    static int rank(int card) {
        return card % 13 + 2;
    }

    static int suit(int card) {
        return card / 13;
    }

    /** Two letters, such as "TH" for the ten of hearts. */
    static String code(int card) {
        return "" + RANKS.charAt(card % 13) + SUITS.charAt(suit(card));
    }

    static int parse(String code) {
        return SUITS.indexOf(code.charAt(1)) * 13 + RANKS.indexOf(code.charAt(0));
    }

    static List<String> codes(List<Integer> cards) {
        List<String> out = new ArrayList<>();
        for (int c : cards) out.add(code(c));
        return out;
    }

    static String name(int rank) {
        return NAMES[rank - 2];
    }

    static String plural(int rank) {
        return rank == 6 ? "sixes" : name(rank) + "s";
    }

    static ArrayList<Integer> shuffledDeck(Random rng) {
        ArrayList<Integer> deck = new ArrayList<>();
        for (int i = 0; i < 52; i++) deck.add(i);
        Collections.shuffle(deck, rng);
        return deck;
    }

    static int draw(List<Integer> deck) {
        return deck.remove(deck.size() - 1);
    }
}
