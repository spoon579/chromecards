package com.spoon579.chromecards.game;

import java.io.File;
import java.io.FileInputStream;

/** Runs the game on a computer, without a Chromecast. See the README. */
public final class DevServer {

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        String host = args.length > 1 ? args[1] : "localhost";
        Room room = new Room(null);
        room.setUrl("http://" + host + ":" + port);
        new Server(room, name -> new FileInputStream(new File("app/src/main/assets", name))).start(port);
        System.out.println("TV: http://" + host + ":" + port + "/tv   Phones: http://" + host + ":" + port);
        Thread.currentThread().join();
    }
}
