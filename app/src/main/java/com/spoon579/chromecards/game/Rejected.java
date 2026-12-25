package com.spoon579.chromecards.game;

/** A move that isn't allowed. The message is shown to the player who tried it. */
final class Rejected extends RuntimeException {

    private static final long serialVersionUID = 1;

    Rejected(String message) {
        super(message);
    }
}
