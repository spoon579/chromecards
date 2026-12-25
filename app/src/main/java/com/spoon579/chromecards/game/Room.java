package com.spoon579.chromecards.game;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.security.SecureRandom;
import java.util.ArrayList;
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
        /** What the lobby is set to. Null in a table saved before the lobby moved to the TV. */
        String choice;
        java.util.HashMap<String, Integer> options;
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
            case "skip":
                Player who = player(Game.number(in, "who"));
                if (g == null || who == null || !g.waitingOn().contains(who.id)) return;    // they've moved on
                if (who.online) throw new Rejected(who.name + " is back.");
                g.autoPlay(who.id, now);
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
                shared(type, in, now);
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

    /** The TV remote: everything a player can do that isn't a move of their own. */
    synchronized void remote(Map<String, String> in, long now) {
        shared(String.valueOf(in.get("type")), in, now);
        settleWins(false);
        changed();
    }

    private void shared(String type, Map<String, String> in, long now) {
        Game g = s.game;
        switch (type) {
            case "choose":
                if (g != null) return;
                choose(in);
                break;
            case "start":
                if (g != null && !g.over) throw new Rejected("A game is already going.");
                start(now);
                break;
            case "next":
                if (g != null && !g.nextLabel().isEmpty()) g.proceed(now);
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
            default:
                throw new Rejected("That didn't come through properly. Try again.");
        }
    }

    private Catalogue.Entry choice() {
        Catalogue.Entry e = Catalogue.find(s.choice);
        return e == null ? Catalogue.GAMES[0] : e;
    }

    private Map<String, Integer> options() {
        if (s.options == null) s.options = new java.util.HashMap<>();
        return s.options;
    }

    /** Picks a game, or changes one of the picked game's options. */
    private void choose(Map<String, String> in) {
        if (in.get("game") != null) {
            if (Catalogue.find(in.get("game")) != null) s.choice = in.get("game");
            return;
        }
        Catalogue.Entry e = choice();
        for (Catalogue.Option o : e.options) {
            int value = Game.number(in, "value");
            if (o.key.equals(in.get("option")) && Catalogue.allowed(o, value)) options().put(e.key + "." + o.key, value);
        }
    }

    private List<Integer> here() {
        List<Integer> ids = new ArrayList<>();
        for (Player p : s.players) if (p.online) ids.add(p.id);
        return ids;
    }

    private void start(long now) {
        Catalogue.Entry e = choice();
        List<Integer> ids = here();
        String problem = e.problem(ids.size());
        if (!problem.isEmpty()) throw new Rejected(e.name + ": " + problem.substring(0, 1).toLowerCase(java.util.Locale.ROOT)
                + problem.substring(1) + ".");
        s.game = Catalogue.create(e, ids, options(), random, now);
        s.counted = false;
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
            game.put("name", Catalogue.find(g.key()).name);
            game.put("turn", g.turn());
            game.put("waiting", g.waitingOn());
            game.put("next", g.nextLabel());
            game.put("message", g.message);
            game.put("over", g.over);
            game.put("abandoned", g.abandoned);
            game.put("winners", g.winners);
            if (me != null && g.seated().contains(me.id)) mine = g.privateView(me.id);
        }
        return Json.write(Json.obj("rev", rev, "url", url, "pages", pages, "players", people, "game", game,
                "lobby", g == null ? Catalogue.view(choice(), options(), here().size()) : null,
                "me", me == null ? 0 : me.id, "mine", mine));
    }
}
