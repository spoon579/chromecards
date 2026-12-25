package com.spoon579.chromecards.game;

import java.io.Serializable;

/** Someone who has joined from their phone. */
final class Player implements Serializable {

    private static final long serialVersionUID = 1;

    final int id;
    final String name;
    final int colour;
    /** Secret held by their phone; proves which hand is theirs. */
    String token;
    int wins;
    transient long lastSeen;
    transient boolean online;

    Player(int id, String name, int colour, String token) {
        this.id = id;
        this.name = name;
        this.colour = colour;
        this.token = token;
    }
}
