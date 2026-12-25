package com.spoon579.chromecards.game;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Everyone who has joined, the lobby, and the game being played. All calls are
 * safe from any thread; moves are applied one at a time in the order they arrive.
 */
public final class Room {

    static final int MAX_PLAYERS = 10;
    /** Phones check in every few seconds; after this long they count as away. */
    static final long AWAY_AFTER = 12000;
    private static final int COLOURS = 10;

    /** The part that is saved, so a game survives the app being closed. */
    private static final class Saved implements Serializable {
        private static final long serialVersionUID = 1;
        final ArrayList<Player> players = new ArrayList<>();
        int nextId = 1;
        Game game;
        /** True once the finished game's win has been added, so it only counts once. */
        boolean counted;
    }

    private Saved s = new Saved();
    private final File file;
    private final SecureRandom random = new SecureRandom();
    // Starts from the clock so pages left open across a restart notice the change.
    private long rev = System.currentTimeMillis();
    private long savedRev = rev;
    private String url = "";
    private String pages = "";

    public Room(File file) {
        this.file = file;
        if (file == null || !file.exists()) return;
        try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(file))) {
            s = (Saved) in.readObject();
        } catch (Exception e) {
            s = new Saved();        // saved by a different version; start afresh
        }
    }

    // ---- Time ----

    /** Called several times a second by the server. */
    synchronized void tick(long now) {
        boolean changed = false;
        for (Player p : s.players) {
            boolean online = now - p.lastSeen < AWAY_AFTER;
            changed |= online != p.online;
            p.online = online;
        }
        if (s.game != null && s.game.tick(now)) {
            settleWins(false);
            changed = true;
        }
        if (changed) changed();
    }

    private void changed() {
        rev++;
        notifyAll();
    }

    synchronized long rev() {
        return rev;
    }

    /** Waits until something changes from the given revision, or the time is up. */
    synchronized long await(long have, long millis) throws InterruptedException {
        if (rev == have) wait(millis);
        return rev;
    }

    public synchronized void setUrl(String url) {
        if (url.equals(this.url)) return;
        this.url = url;
        changed();
    }

    /** Identifies the phone page, so phones showing an older one know to reload. */
    synchronized void setPages(String pages) {
        this.pages = pages;
    }

    public synchronized void save() {
        if (file == null || savedRev == rev) return;
        File temp = new File(file.getPath() + ".new");
        try {
            try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(temp))) {
                out.writeObject(s);
            }
            if (temp.renameTo(file)) savedRev = rev;
        } catch (Exception e) {
            // Playing on matters more than saving; the next change tries again.
        }
    }

    // ---- People ----

    /** Adds a player and returns their secret token. */
    synchronized String join(String name, long now) {
        name = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (name.isEmpty()) throw new Rejected("Type your name first.");
        if (name.length() > 12) name = name.substring(0, 12).trim();
        for (Player p : s.players) {
            if (p.name.equalsIgnoreCase(name)) {
                throw new Rejected("There's already a " + p.name + ". Use a different name"
                        + (p.online ? "." : ", or tap " + p.name + " below if that's you."));
            }
        }
        if (s.players.size() >= MAX_PLAYERS) throw new Rejected("The table is full.");
        int colour = 0;
        while (taken(colour)) colour++;
        Player p = new Player(s.nextId++, name, colour % COLOURS, newToken());
        p.lastSeen = now;
        p.online = true;
        s.players.add(p);
        changed();
        return p.token;
    }

    private boolean taken(int colour) {
        for (Player p : s.players) if (p.colour == colour) return true;
        return false;
    }

    /** Takes back the seat of somebody whose phone is away, from another phone. */
    synchronized String reclaim(int id, long now) {
        for (Player p : s.players) {
            if (p.id != id) continue;
            if (p.online) throw new Rejected(p.name + " is still connected on another phone.");
            p.token = newToken();
            p.lastSeen = now;
            p.online = true;
            changed();
            return p.token;
        }
        throw new Rejected("That seat has gone.");
    }

    private String newToken() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) sb.append(String.format("%08x", random.nextInt()));
        return sb.toString();
    }

    private Player find(String token) {
        if (token == null || token.isEmpty()) return null;
        for (Player p : s.players) if (p.token.equals(token)) return p;
        return null;
    }

    private Player player(int id) {
        for (Player p : s.players) if (p.id == id) return p;
        return null;
    }

    /** A phone checking in. Returns false if it doesn't have a seat. */
    synchronized boolean ping(String token, long now) {
        Player p = find(token);
        if (p == null) return false;
        p.lastSeen = now;
        if (!p.online) {
            p.online = true;
            changed();
        }
        return true;
    }

    // ---- Moves ----

    synchronized void act(String token, Map<String, String> in, long now) {
        Player p = find(token);
        if (p == null) throw new Rejected("You're not at the table. Join again.");
        ping(token, now);
        String type = String.valueOf(in.get("type"));
        Game g = s.game;
        switch (type) {
            case "move":
                if (g == null || !g.seated().contains(p.id)) throw new Rejected("You're not in this game.");
                g.act(p.id, in, now);
                break;
            case "start":
                if (g != null && !g.over) throw new Rejected("A game is already going.");
                start(in, now);
                break;
            case "end":
                if (g != null && !g.over) {
                    g.finish(g.leaders());
                    settleWins(true);
                }
                break;
            case "lobby":
                if (g != null && g.over) s.game = null;
                break;
            case "skip":
                Player who = g == null ? null : player(g.turn());
                if (who == null || who.id != Game.number(in, "who")) return;    // they've moved on
                if (who.online) throw new Rejected(who.name + " is back.");
                g.autoPlay(now);
                break;
            case "leave":
                remove(p, now);
                break;
            case "remove":
                Player other = player(Game.number(in, "who"));
                if (other == null) return;
                if (other.online) throw new Rejected(other.name + " is still here.");
                remove(other, now);
                break;
            default:
                throw new Rejected("That didn't come through properly. Try again.");
        }
        settleWins(false);
        changed();
    }

    private void remove(Player p, long now) {
        if (s.game != null && !s.game.over && s.game.seated().contains(p.id)) s.game.leave(p.id, now);
        settleWins(false);
        s.players.remove(p);
        if (s.players.isEmpty()) s.game = null;
    }

    private void start(Map<String, String> in, long now) {
        List<Integer> ids = new ArrayList<>();
        for (Player p : s.players) if (p.online) ids.add(p.id);
        if (ids.size() < 2 && !"blackjack".equals(in.get("game"))) {
            throw new Rejected("You need at least two players.");
        }
        s.game = create(String.valueOf(in.get("game")), ids, in, now);
        s.counted = false;
    }

    private Game create(String key, List<Integer> ids, Map<String, String> in, long now) {
        switch (key) {
            case "holdem":
                return new Holdem(ids, option(in, "chips", 1000, 500, 1000, 2000),
                        option(in, "level", 10, 0, 5, 10), random, now);
            case "gofish":
                if (ids.size() > 8) throw new Rejected("Go Fish takes up to 8 players.");
                return new GoFish(ids, random);
            case "snap":
                return new Snap(ids, random);
            case "blackjack":
                if (ids.size() > 7) throw new Rejected("Blackjack takes up to 7 players.");
                return new Blackjack(ids, option(in, "chips", 1000, 500, 1000, 2000),
                        option(in, "rounds", 10, 0, 10, 20), random);
            case "fivehundred":
                if (ids.size() != 3 && ids.size() != 4) throw new Rejected("500 needs 3 or 4 players.");
                return new FiveHundred(partnered(ids, in), random);
            default:
                throw new Rejected("Choose a game first.");
        }
    }

    /** Seats the first player opposite the partner chosen for them. */
    private static List<Integer> partnered(List<Integer> ids, Map<String, String> in) {
        if (ids.size() != 4 || in.get("partner") == null) return ids;
        Integer partner = Game.number(in, "partner");
        if (ids.indexOf(partner) < 1) return ids;
        List<Integer> out = new ArrayList<>(ids);
        out.remove(partner);
        out.add(2, partner);
        return out;
    }

    private static int option(Map<String, String> in, String key, int normal, Integer... allowed) {
        if (in.get(key) == null) return normal;
        int n = Game.number(in, key);
        return Arrays.asList(allowed).contains(n) ? n : normal;
    }

    private void settleWins(boolean stoppedEarly) {
        if (s.game == null || !s.game.over || s.counted) return;
        s.counted = true;
        if (stoppedEarly || s.game.abandoned) return;       // only games played out count
        for (int id : s.game.winners) {
            Player p = player(id);
            if (p != null) p.wins++;
        }
    }

    // ---- What each screen is told ----

    /** Everything one phone may know. With no token, only what everyone can see. */
    synchronized String view(String token) {
        Player me = find(token);
        Game g = s.game;
        List<Object> people = new ArrayList<>();
        for (Player p : s.players) {
            people.add(Json.obj("id", p.id, "name", p.name, "colour", p.colour,
                    "online", p.online, "wins", p.wins));
        }
        Map<String, Object> game = null, mine = null;
        if (g != null) {
            game = g.publicView();
            game.put("key", g.key());
            game.put("turn", g.turn());
            game.put("message", g.message);
            game.put("over", g.over);
            game.put("abandoned", g.abandoned);
            game.put("winners", g.winners);
            if (me != null && g.seated().contains(me.id)) mine = g.privateView(me.id);
        }
        return Json.write(Json.obj("rev", rev, "url", url, "pages", pages, "players", people, "game", game,
                "me", me == null ? 0 : me.id, "mine", mine));
    }
}
