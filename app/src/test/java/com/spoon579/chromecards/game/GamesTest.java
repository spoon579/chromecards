package com.spoon579.chromecards.game;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class GamesTest {

    private static Map<String, String> move(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private static List<Integer> ids(int n) {
        List<Integer> l = new ArrayList<>();
        for (int i = 1; i <= n; i++) l.add(i);
        return l;
    }

    private static void rejects(Runnable r) {
        try {
            r.run();
        } catch (Rejected e) {
            return;
        }
        fail("should have been rejected");
    }

    // ---- Hold'em ----

    private static Holdem.Seat seat(Holdem g, int id) {
        return g.seats.get(id - 1);
    }

    private static void run(Holdem g) {
        for (int i = 0; i < 20 && g.phase.equals("pause"); i++) g.tick(Long.MAX_VALUE);
    }

    private static int chips(Holdem g) {
        int n = 0;
        for (Holdem.Seat s : g.seats) n += s.chips + (g.phase.equals("done") ? 0 : s.total);
        return n;
    }

    @Test
    public void headsUpDealerPostsSmallBlindAndActsFirst() {
        Holdem g = new Holdem(ids(2), 1000, 0, new Random(1), 0);
        int dealer = g.button + 1;
        assertEquals(10, seat(g, dealer).bet);
        assertEquals(dealer, g.turn());
        g.act(dealer, move("move", "call"), 0);
        assertEquals("big blind still gets a turn", 3 - dealer, g.turn());
        g.act(3 - dealer, move("move", "check"), 0);
        g.tick(Long.MAX_VALUE);
        assertEquals(3, g.board.size());
        assertEquals("the other player opens after the flop", 3 - dealer, g.turn());
    }

    @Test
    public void raisesMustBeBigEnoughAndShortAllInDoesNotReopenBetting() {
        Holdem g = new Holdem(ids(3), 1000, 0, new Random(2), 0);
        int a = g.turn();
        rejects(() -> g.act(a, move("move", "raise", "to", "30"), 0));
        rejects(() -> g.act(a, move("move", "check"), 0));
        rejects(() -> g.act(a % 3 + 1, move("move", "call"), 0));
        g.act(a, move("move", "raise", "to", "100"), 0);
        int b = g.turn();
        seat(g, b).chips = 140 - seat(g, b).bet;              // can only make it 140
        g.act(b, move("move", "raise", "to", "140"), 0);
        int c = g.turn();
        g.act(c, move("move", "call"), 0);
        assertEquals(a, g.turn());
        assertEquals(false, g.privateView(a).get("mayRaise"));
        rejects(() -> g.act(a, move("move", "raise", "to", "500"), 0));
        g.act(a, move("move", "call"), 0);
        assertEquals("pause", g.phase);
    }

    @Test
    public void sidePotsGoToTheRightPlayers() {
        Holdem g = new Holdem(ids(3), 1000, 0, new Random(3), 0);
        int a = g.turn(), b = a % 3 + 1, c = b % 3 + 1;
        seat(g, a).chips = 100;
        seat(g, b).chips = 300 - seat(g, b).bet;
        seat(g, c).chips = 1000 - seat(g, c).bet;
        seat(g, a).hole = HandRankTest.cards("AS AH");
        seat(g, b).hole = HandRankTest.cards("KS KH");
        seat(g, c).hole = HandRankTest.cards("7S 2H");
        g.act(a, move("move", "raise", "to", "100"), 0);
        g.act(b, move("move", "raise", "to", "300"), 0);
        g.act(c, move("move", "call"), 0);
        assertEquals("[{size=300, can=[1, 2, 3]}, {size=400, can=" + (b < c ? "[" + b + ", " + c : "[" + c + ", " + b)
                + "]}]", g.publicView().get("pots").toString());
        g.board.addAll(HandRankTest.cards("3C 4D 9H JC QD"));
        run(g);
        assertEquals(300, seat(g, a).chips);
        assertEquals(400, seat(g, b).chips);
        assertEquals(700, seat(g, c).chips);
        assertEquals("[{size=300, winners=[" + a + "], handName=a pair of aces}, "
                + "{size=400, winners=[" + b + "], handName=a pair of kings}]", g.publicView().get("results").toString());
        assertFalse(g.over);
    }

    @Test
    public void uncalledChipsComeBackAndSplitPotsShare() {
        Holdem g = new Holdem(ids(2), 1000, 0, new Random(4), 0);
        int a = g.turn(), b = 3 - a;
        seat(g, b).chips = 200 - seat(g, b).bet;
        seat(g, a).hole = HandRankTest.cards("2S 3H");
        seat(g, b).hole = HandRankTest.cards("2H 3S");
        g.act(a, move("move", "raise", "to", "1000"), 0);
        g.act(b, move("move", "call"), 0);
        assertEquals("the uncalled 800 is back before the cards come", 800, seat(g, a).chips);
        g.board.addAll(HandRankTest.cards("AC KD QH JC TD"));
        run(g);
        assertEquals(1000, seat(g, a).chips);
        assertEquals(200, seat(g, b).chips);
        assertEquals(200, seat(g, a).won);
        assertEquals("the uncalled part isn't counted as bet", 200, g.privateView(a).get("total"));
    }

    @Test
    public void privateCardsStayPrivate() {
        Holdem g = new Holdem(ids(3), 1000, 0, new Random(5), 0);
        for (Object s : (List<?>) g.publicView().get("seats")) assertNull(((Map<?, ?>) s).get("cards"));
        g.act(g.turn(), move("move", "fold"), 0);
        g.act(g.turn(), move("move", "fold"), 0);
        assertEquals("done", g.phase);
        assertFalse(Json.write(g.publicView()).contains("\"core\""));
        assertFalse("winning without a call shows nothing", Json.write(g.publicView()).contains("\"cards\":["));
    }

    /** Thousands of random games: chips never appear or vanish, and every game ends. */
    @Test
    public void randomHoldemGamesAlwaysBalance() throws Exception {
        for (int seed = 0; seed < 1500; seed++) {
            Random r = new Random(seed);
            int n = 2 + r.nextInt(9), total = n * 1000;
            Holdem g = new Holdem(ids(n), 1000, 5, new Random(seed), 0);
            long now = 0;
            boolean leavers = seed % 5 == 0;
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 60000);
                now += 5000;
                if (step % 97 == 0) g = copy(g);
                if (g.turn() == 0) {
                    if (g.phase.equals("done")) g.act(g.seated().get(0), move("move", "deal"), now);
                    else assertTrue(g.tick(now));
                } else {
                    int p = g.turn();
                    Map<String, Object> v = g.privateView(p);
                    int owed = (Integer) v.get("owed");
                    assertTrue(owed >= 0);
                    int pick = r.nextInt(10);
                    if (leavers && r.nextInt(40) == 0) {
                        List<Integer> in = g.seated();
                        g.leave(in.get(r.nextInt(in.size())), now);
                        total = chips(g);
                    } else if (pick < 3 && (Boolean) v.get("mayRaise")) {
                        int lo = (Integer) v.get("minTo"), hi = (Integer) v.get("maxTo");
                        int to = pick == 0 ? hi : Math.min(hi, lo + r.nextInt(100));
                        g.act(p, move("move", "raise", "to", "" + to), now);
                    } else if (owed == 0) {
                        g.act(p, move("move", "check"), now);
                    } else {
                        g.act(p, move("move", pick < 7 ? "call" : "fold"), now);
                    }
                }
                assertEquals("game " + seed, total, chips(g));
                Map<String, Object> pub = g.publicView();
                int inPots = 0;
                for (Object o : (List<?>) pub.get("pots")) inPots += (Integer) ((Map<?, ?>) o).get("size");
                if (inPots > 0) assertEquals("game " + seed, pub.get("pot"), inPots);
                int paid = 0, won = 0;
                for (Object o : (List<?>) pub.get("results")) paid += (Integer) ((Map<?, ?>) o).get("size");
                for (Holdem.Seat s : g.seats) won += g.phase.equals("done") ? s.won : 0;
                assertEquals("game " + seed, won, paid);
                for (int id : g.seated()) g.privateView(id);
            }
            assertEquals(1, g.winners.size());
        }
    }

    // ---- Go Fish ----

    @Test
    public void goFishRules() {
        GoFish g = new GoFish(ids(3), new Random(1));
        int me = g.turn();
        int held = Cards.rank(g.hands.get(me).get(0));
        int other = me % 3 + 1;
        int missing = 0;
        for (int rk = 2; rk <= 14 && missing == 0; rk++) {
            final int k = rk;
            if (g.hands.get(me).stream().noneMatch(c -> Cards.rank(c) == k)) missing = rk;
        }
        final int notHeld = missing;
        rejects(() -> g.act(me, move("who", "" + other, "rank", "" + notHeld), 0));
        rejects(() -> g.act(other, move("who", "" + me, "rank", "" + held), 0));
        rejects(() -> g.act(me, move("who", "" + me, "rank", "" + held), 0));
        g.act(me, move("who", "" + other, "rank", "" + held), 0);
        assertFalse(g.tick(100));
        assertTrue(g.tick(100000));
        assertTrue(g.hands.get(other).stream().noneMatch(c -> Cards.rank(c) == held));
    }

    @Test
    public void randomGoFishGamesFinishWithEveryBook() throws Exception {
        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            GoFish g = new GoFish(ids(2 + r.nextInt(7)), new Random(seed));
            boolean leavers = seed % 4 == 0;
            int gone = 0;
            long now = 0;
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 20000);
                now += 10000;
                if (step % 23 == 0) g = copy(g);
                if (leavers && r.nextInt(60) == 0) {
                    List<Integer> in = g.seated();
                    int who = in.get(r.nextInt(in.size()));
                    gone += g.books.get(who).size();
                    g.leave(who, now);
                } else if (g.turn() != 0) {
                    assertFalse(g.hands.get(g.turn()).isEmpty());
                    g.autoPlay(now);
                } else {
                    assertTrue(g.tick(now));
                }
                int cards = g.pond.size();
                for (int id : g.seated()) cards += g.hands.get(id).size() + 4 * g.books.get(id).size();
                assertEquals(52, cards + 4 * gone);
            }
            assertFalse(g.winners.isEmpty());
        }
    }

    // ---- Snap ----

    @Test
    public void snapRewardsMatchesAndPunishesMistakes() {
        Snap g = new Snap(ids(2), new Random(1));
        g.piles.get(1).clear();
        g.piles.get(2).clear();
        g.piles.get(1).addAll(HandRankTest.cards("2C 3C 9C KD"));      // last is played first
        g.piles.get(2).addAll(HandRankTest.cards("4C 9D"));
        g.act(1, move("move", "play"), 10000);
        g.act(1, move("move", "snap"), 11000);                         // wrong: loses the 9
        assertEquals(2, g.piles.get(1).size());
        g.act(2, move("move", "play"), 12000);
        g.act(1, move("move", "play"), 12100);                         // too soon, ignored
        assertEquals(2, g.piles.get(1).size());
        g.act(1, move("move", "play"), 13000);
        assertFalse(g.over);
        g.piles.get(2).set(0, Cards.parse("3H"));
        g.act(2, move("move", "play"), 14000);                         // 3 on 3, and 2 has none left
        g.act(2, move("move", "snap"), 14500);
        assertEquals("takes the pile and the forfeit", 5, g.piles.get(2).size());
        g.act(1, move("move", "snap"), 14600);                         // a moment late: no penalty
        assertEquals(1, g.piles.get(1).size());
        assertFalse(g.over);
    }

    @Test
    public void emptyHandedPlayerIsOutWhenSomeoneElseWins() {
        Snap g = new Snap(ids(3), new Random(1));
        for (List<Integer> p : g.piles.values()) p.clear();
        g.piles.get(1).addAll(HandRankTest.cards("5C"));
        g.piles.get(2).addAll(HandRankTest.cards("8C 5D"));
        g.piles.get(3).addAll(HandRankTest.cards("9C"));
        g.act(1, move("move", "play"), 10000);
        g.act(2, move("move", "play"), 11000);
        g.act(3, move("move", "snap"), 11500);
        assertEquals(Arrays.asList(1), g.out);
        assertEquals(3, g.piles.get(3).size());
        rejects(() -> g.act(1, move("move", "snap"), 12000));
    }

    @Test
    public void randomSnapGamesFinish() throws Exception {
        for (int seed = 0; seed < 2000; seed++) {
            Random r = new Random(seed);
            Snap g = new Snap(ids(2 + r.nextInt(9)), new Random(seed));
            long now = 100000;
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 200000);
                now += 100 + r.nextInt(900);
                if (step % 211 == 0) g = copy(g);
                List<Integer> in = g.seated();
                in.removeAll(g.out);
                boolean leaving = seed % 4 == 0 && r.nextInt(300) == 0;
                int c = r.nextInt(100);
                int who = in.get(r.nextInt(in.size()));
                List<Integer> m = g.middle;
                boolean pair = m.size() > 1
                        && Cards.rank(m.get(m.size() - 1)) == Cards.rank(m.get(m.size() - 2));
                if (leaving) g.leave(who, now);
                else if (pair && c < 70 || c < 1) g.act(who, move("move", "snap"), now);
                else if (g.turn() != 0) g.autoPlay(now);
                else g.tick(now);
                int cards = g.middle.size();
                for (List<Integer> p : g.piles.values()) cards += p.size();
                assertTrue(cards <= 52);
                if (!g.over && g.turn() != 0) assertFalse(g.piles.get(g.turn()).isEmpty());
            }
            assertEquals(1, g.winners.size());
        }
    }

    // ---- Blackjack ----

    private static Blackjack dealt(String dealer, String... hands) {
        Blackjack g = new Blackjack(ids(hands.length), 1000, 0, new Random(1));
        for (int i = 1; i <= hands.length; i++) g.act(i, move("move", "bet", "amount", "100"), 0);
        g.dealer.clear();
        g.dealer.addAll(HandRankTest.cards(dealer));
        for (int i = 0; i < hands.length; i++) {
            Blackjack.Hand h = g.seats.get(i).hands.get(0);
            h.cards.clear();
            h.cards.addAll(HandRankTest.cards(hands[i]));
            h.done = false;
            h.result = "";
        }
        g.begin(0);
        return g;
    }

    private static void finishRound(Blackjack g) {
        for (int i = 0; i < 30 && g.phase.equals("dealer"); i++) g.tick(Long.MAX_VALUE / 2 + i * 100000L);
        assertEquals("done", g.phase);
    }

    @Test
    public void blackjackPayouts() {
        Blackjack g = dealt("TS 9D", "AS KS", "TH TD", "TC 9C", "TC 8C");
        assertEquals("a natural needs no decision", 2, g.turn());
        assertTrue("hole card hidden", g.publicView().get("dealer").toString().equals("[TS, null]"));
        assertFalse(Json.write(g.publicView()).contains("9D"));
        for (int i = 2; i <= 4; i++) g.act(i, move("move", "stand"), 0);
        finishRound(g);
        assertEquals(1150, g.seats.get(0).chips);
        assertEquals(1100, g.seats.get(1).chips);
        assertEquals(1000, g.seats.get(2).chips);
        assertEquals(900, g.seats.get(3).chips);
    }

    @Test
    public void dealerBlackjackEndsTheRoundAtOnce() {
        Blackjack g = dealt("AS KD", "AH KH", "TH TD");
        assertEquals("dealer", g.phase);
        finishRound(g);
        assertEquals(1000, g.seats.get(0).chips);
        assertEquals(900, g.seats.get(1).chips);
    }

    @Test
    public void doublingAndSplitting() {
        Blackjack g = dealt("TS 7D", "8S 8D", "5S 6D");
        rejects(() -> g.act(2, move("move", "hit"), 0));
        g.act(1, move("move", "split"), 0);
        assertEquals(2, g.seats.get(0).hands.size());
        assertEquals(800, g.seats.get(0).chips);
        while (g.turn() == 1) g.act(1, move("move", "stand"), 0);
        g.act(2, move("move", "double"), 0);
        assertEquals(200, g.seats.get(1).hands.get(0).bet);
        assertEquals("dealer", g.phase);
        // Split aces get one card each, and 21 that way isn't a blackjack.
        Blackjack a = dealt("TS 7D", "AS AD");
        a.act(1, move("move", "split"), 0);
        assertEquals("dealer", a.phase);
        a.seats.get(0).hands.get(0).cards.set(1, Cards.parse("KD"));
        finishRound(a);
        assertEquals("win", a.seats.get(0).hands.get(0).result);
        assertEquals(15, Blackjack.total(HandRankTest.cards("AS AD 3C")));
        assertEquals(12, Blackjack.total(HandRankTest.cards("AS AD KC")));
    }

    @Test
    public void randomBlackjackBalances() throws Exception {
        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            Blackjack g = new Blackjack(ids(1 + r.nextInt(7)), 500, 20, new Random(seed));
            long now = 0;
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 5000);
                now += 5000;
                if (step % 31 == 0) g = copy(g);
                for (Blackjack.Seat s : g.seats) assertTrue(s.chips >= 0);
                if (seed % 5 == 0 && r.nextInt(60) == 0) {
                    g.leave(g.seated().get(r.nextInt(g.seats.size())), now);
                } else if (g.phase.equals("bet")) {
                    for (int id : g.seated()) {
                        if (!g.phase.equals("bet")) break;
                        Map<String, Object> v = g.privateView(id);
                        if ((Boolean) v.get("canRebuy")) g.act(id, move("move", "rebuy"), now);
                        int have = (Integer) g.privateView(id).get("chips") + (Integer) v.get("bet");
                        int bet = have < 10 || r.nextInt(5) == 0 ? have : 10 * (1 + r.nextInt(have / 10));
                        g.act(id, move("move", "bet", "amount", "" + bet), now);
                    }
                } else if (g.phase.equals("done")) {
                    for (Blackjack.Seat s : g.seats) for (Blackjack.Hand h : s.hands) assertFalse(h.result.isEmpty());
                    g.act(g.seated().get(0), move("move", "next"), now);
                } else if (g.turn() != 0) {
                    Map<String, Object> v = g.privateView(g.turn());
                    if ((Boolean) v.get("canSplit")) g.act(g.turn(), move("move", "split"), now);
                    else if ((Boolean) v.get("canDouble") && r.nextInt(4) == 0) g.act(g.turn(), move("move", "double"), now);
                    else g.act(g.turn(), move("move", r.nextBoolean() ? "hit" : "stand"), now);
                } else {
                    g.tick(now);
                }
                Json.write(g.publicView());
            }
        }
    }

    // ---- Liar's Dice ----

    private static LiarsDice dice(boolean wild, int[]... rolls) {
        LiarsDice g = new LiarsDice(ids(rolls.length), wild, new Random(1));
        for (int i = 0; i < rolls.length; i++) {
            g.dice.get(i + 1).clear();
            for (int d : rolls[i]) g.dice.get(i + 1).add(d);
        }
        return g;
    }

    private static void bid(LiarsDice g, int count, int face) {
        g.act(g.turn(), move("move", "bid", "count", "" + count, "face", "" + face), 0);
    }

    @Test
    public void liarsDiceBiddingAndCalling() {
        LiarsDice g = dice(true, new int[]{1, 4, 4}, new int[]{4, 5, 6}, new int[]{1, 2, 3});
        rejects(() -> g.act(g.turn(), move("move", "liar"), 0));
        rejects(() -> bid(g, 2, 1));                    // ones are wild, so they can't be bid
        bid(g, 3, 4);
        rejects(() -> bid(g, 3, 4));
        rejects(() -> bid(g, 3, 3));
        rejects(() -> bid(g, 10, 5));
        bid(g, 5, 4);
        assertFalse("dice stay hidden", Json.write(g.publicView()).contains("\"dice\":["));
        int caller = g.turn();
        g.act(caller, move("move", "liar"), 0);
        assertEquals("three fours and two wild ones", 5, g.found);
        assertEquals("the bid was good", caller, g.loser);
        g.proceed(0);
        assertEquals(2, g.dice.get(caller).size());
        assertEquals("the loser starts", caller, g.turn());

        LiarsDice plain = dice(false, new int[]{1, 4}, new int[]{4});
        bid(plain, 3, 1);
        int bluffer = plain.bidder;
        plain.act(plain.turn(), move("move", "liar"), 0);
        assertEquals(1, plain.found);
        assertEquals(bluffer, plain.loser);
    }

    @Test
    public void randomLiarsDiceGamesFinish() throws Exception {
        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            LiarsDice g = new LiarsDice(ids(2 + r.nextInt(7)), seed % 2 == 0, new Random(seed));
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 5000);
                if (step % 17 == 0) g = copy(g);
                Json.write(g.publicView());
                List<Integer> in = g.seated();
                if (seed % 5 == 0 && r.nextInt(50) == 0) g.leave(in.get(r.nextInt(in.size())), 0);
                else if (!g.nextLabel().isEmpty()) g.proceed(0);
                else {
                    assertFalse(g.dice.get(g.turn()).isEmpty());
                    if (g.count > 0 && r.nextInt(6) == 0) g.act(g.turn(), move("move", "liar"), 0);
                    else g.autoPlay(0);
                }
            }
            assertEquals(1, g.winners.size());
        }
    }

    // ---- Word Spies ----

    private static int find(WordSpies g, int kind) {
        for (int i = 0; i < WordSpies.SIZE; i++) if (g.kinds[i] == kind && !g.shown[i]) return i;
        throw new AssertionError();
    }

    private static int guesser(WordSpies g) {
        for (int id : g.teams.keySet()) if (g.teams.get(id) == g.side && g.givers[g.side] != id) return id;
        throw new AssertionError();
    }

    private static void guess(WordSpies g, int kind) {
        g.act(guesser(g), move("move", "guess", "word", "" + find(g, kind)), 0);
    }

    private static void clue(WordSpies g, int n) {
        g.act(g.givers[g.side], move("move", "clue", "word", "zzz", "number", "" + n), 0);
    }

    @Test
    public void wordSpiesTurnsAndGuesses() {
        WordSpies g = new WordSpies(ids(6), new Random(1));
        g.proceed(0);
        int first = g.side;
        assertEquals(9, g.remaining(first));
        assertEquals(8, g.remaining(1 - first));
        rejects(() -> g.act(guesser(g), move("move", "clue", "word", "zzz", "number", "1"), 0));
        rejects(() -> g.act(g.givers[first], move("move", "clue", "word", "two words", "number", "1"), 0));
        rejects(() -> g.act(g.givers[first], move("move", "clue", "word", g.words[0] + "s", "number", "1"), 0));
        clue(g, 1);
        rejects(() -> g.act(guesser(g), move("move", "stop"), 0));
        rejects(() -> g.act(g.givers[first], move("move", "guess", "word", "0"), 0));
        guess(g, first);
        assertEquals("one extra guess", first, g.side);
        guess(g, first);
        assertEquals(1 - first, g.side);
        clue(g, 3);
        guess(g, WordSpies.NOBODY);
        assertEquals("a miss ends the turn", first, g.side);
        clue(g, 2);
        guess(g, 1 - first);
        assertEquals(7, g.remaining(1 - first));
        clue(g, 2);
        guess(g, WordSpies.TRAP);
        assertTrue(g.over);
        assertEquals("the trap hands the other team the win", first, (int) g.teams.get(g.winners.get(0)));
        assertEquals(3, g.winners.size());
    }

    @Test
    public void wordSpiesKeyIsOnlyForClueGivers() {
        WordSpies g = new WordSpies(ids(4), new Random(2));
        g.proceed(0);
        for (Object o : (List<?>) g.publicView().get("grid")) assertEquals(-1, ((Map<?, ?>) o).get("kind"));
        for (int id : g.seated()) {
            assertEquals(id == g.givers[0] || id == g.givers[1] ? 25 : 0, ((List<?>) g.privateView(id).get("key")).size());
        }
        WordSpies s = new WordSpies(ids(4), new Random(2));
        assertFalse(s.nextLabel().isEmpty());
        s.act(s.givers[0], move("move", "team", "team", "1"), 0);
        assertTrue("a team without a clue-giver can't start", s.nextLabel().isEmpty());
        s.act(guesserOf(s, 1), move("move", "team", "team", "0", "giver", "1"), 0);
        assertFalse(s.nextLabel().isEmpty());
    }

    private static int guesserOf(WordSpies g, int team) {
        for (int id : g.teams.keySet()) if (g.teams.get(id) == team && g.givers[team] != id) return id;
        throw new AssertionError();
    }

    @Test
    public void randomWordSpiesGamesFinish() throws Exception {
        for (int seed = 0; seed < 2000; seed++) {
            Random r = new Random(seed);
            WordSpies g = new WordSpies(ids(4 + r.nextInt(7)), new Random(seed));
            g.proceed(0);
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 500);
                if (step % 5 == 0) g = copy(g);
                Json.write(g.publicView());
                List<Integer> in = g.seated();
                if (seed % 4 == 0 && r.nextInt(30) == 0) g.leave(in.get(r.nextInt(in.size())), 0);
                else if (g.phase.equals("clue")) clue(g, r.nextInt(11));
                else {
                    int at = r.nextInt(25);
                    if (!g.shown[at]) g.act(guesser(g), move("move", "guess", "word", "" + at), 0);
                }
            }
            assertTrue(g.abandoned || g.winners.size() > 1);
        }
        assertEquals("no repeats", Words.ALL.size(), new java.util.HashSet<>(Words.ALL).size());
    }

    // ---- Crazy Eights ----

    private static CrazyEights eights(int target, String top, String... hands) {
        CrazyEights g = new CrazyEights(ids(hands.length), true, target, new Random(1));
        for (int i = 0; i < hands.length; i++) g.hands.put(i + 1, new ArrayList<>(HandRankTest.cards(hands[i])));
        g.pile.clear();
        g.pile.add(Cards.parse(top));
        g.suit = Cards.suit(g.pile.get(0));
        g.turn = 0;
        return g;
    }

    private static void play8(CrazyEights g, String card, String suit) {
        g.act(g.turn(), move("move", "play", "card", card, "suit", suit), 0);
    }

    @Test
    public void crazyEightsMatchingAndActions() {
        CrazyEights g = eights(100, "5H", "5S 8C 9D 2S", "TS QD 3C 4C", "KD 7C 6H");
        rejects(() -> play8(g, "9D", null));
        play8(g, "5S", null);
        assertEquals(2, g.turn());
        play8(g, "TS", null);
        rejects(() -> play8(g, "KD", null));
        g.act(3, move("move", "draw"), 0);
        if (g.turn() == 3) g.act(3, move("move", "keep"), 0);
        assertEquals(1, g.turn());
        rejects(() -> play8(g, "8C", null));                  // an eight needs a suit
        play8(g, "8C", "D");
        rejects(() -> play8(g, "3C", null));                  // clubs, but diamonds were called
        play8(g, "QD", null);                                 // skips player 3
        assertEquals(1, g.turn());

        CrazyEights two = eights(100, "5S", "2S 9D", "3C", "KD");
        play8(two, "2S", null);
        assertEquals("picks up two", 3, two.hands.get(2).size());
        assertEquals("and misses a turn", 3, two.turn());

        CrazyEights ace = eights(100, "5S", "AS 9D", "3C", "KD");
        play8(ace, "AS", null);
        assertEquals("play turns around", 3, ace.turn());
    }

    @Test
    public void crazyEightsScoring() {
        CrazyEights g = eights(200, "5S", "9S", "8C KD AC", "7H");
        play8(g, "9S", null);
        assertEquals(68, (int) g.scores.get(1));
        assertFalse(g.over);
        assertEquals("Deal next round", g.nextLabel());
        CrazyEights once = eights(0, "5S", "9S", "8C", "7H");
        play8(once, "9S", null);
        assertEquals(Arrays.asList(1), once.winners);
    }

    @Test
    public void randomCrazyEightsGamesFinish() throws Exception {
        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            int n = 2 + r.nextInt(7), deck = n > 5 ? 104 : 52;
            CrazyEights g = new CrazyEights(ids(n), seed % 3 != 0, seed % 2 * 100, new Random(seed));
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 20000);
                if (step % 29 == 0) g = copy(g);
                int all = g.stock.size() + g.pile.size();
                for (List<Integer> h : g.hands.values()) all += h.size();
                assertTrue(all == deck || all == 52);
                Json.write(g.publicView());
                List<Integer> in = g.seated();
                if (seed % 5 == 0 && r.nextInt(80) == 0) g.leave(in.get(r.nextInt(in.size())), 0);
                else if (!g.nextLabel().isEmpty()) g.proceed(0);
                else if (g.drew < 0 && r.nextInt(5) == 0 && g.stock.size() > 0) g.act(g.turn(), move("move", "draw"), 0);
                else g.autoPlay(0);
            }
            assertEquals(1, g.winners.size());
        }
    }

    // ---- Hearts ----

    /** Hands from player 1, who leads. Mid-hand unless the first trick is being tested. */
    private static Hearts hearts(boolean firstTrick, String... hands) throws Exception {
        Hearts g = new Hearts(ids(hands.length), 100, new Random(1));
        for (int i = 0; i < hands.length; i++) g.hands.set(i, new ArrayList<>(HandRankTest.cards(hands[i])));
        g.phase = "play";
        g.turn = 0;
        java.lang.reflect.Field f = Hearts.class.getDeclaredField("tricksPlayed");
        f.setAccessible(true);
        f.set(g, firstTrick ? 0 : 5);
        return g;
    }

    private static void lay(Hearts g, String card) {
        g.act(g.turn(), move("move", "play", "card", card), 0);
    }

    @Test
    public void heartsLeadingAndFollowing() throws Exception {
        Hearts g = hearts(true, "2C 9H AS", "QS 3H 4D", "KC 5H 5D");
        rejects(() -> lay(g, "AS"));                            // the lowest club starts
        lay(g, "2C");
        rejects(() -> lay(g, "QS"));                            // no points on the first trick
        lay(g, "4D");
        lay(g, "KC");
        g.tick(Long.MAX_VALUE);
        assertEquals(3, g.turn());
        rejects(() -> lay(g, "5H"));                            // hearts not broken
        lay(g, "5D");
        lay(g, "9H");
        lay(g, "QS");
        assertTrue(g.broken);
        g.tick(Long.MAX_VALUE);
        assertEquals(14, g.points[2]);
        lay(g, "5H");
        rejects(() -> lay(g, "9H"));
        lay(g, "AS");
        lay(g, "3H");
        g.tick(Long.MAX_VALUE);
        assertEquals("done", g.phase);
        assertEquals(16, g.scores[2]);
    }

    @Test
    public void shootingTheMoon() throws Exception {
        Hearts g = hearts(false, "AH", "3H", "4H");
        g.broken = true;
        g.points[0] = 23;
        lay(g, "AH");
        lay(g, "3H");
        lay(g, "4H");
        g.tick(Long.MAX_VALUE);
        assertEquals(0, g.scores[0]);
        assertEquals(26, g.scores[1]);
        assertEquals(26, g.scores[2]);
    }

    @Test
    public void passingCards() {
        Hearts g = new Hearts(ids(4), 100, new Random(1));
        assertEquals("pass", g.phase);
        List<String> mine = Cards.codes(g.hands.get(0).subList(0, 3));
        assertEquals(4, g.waitingOn().size());
        g.act(1, move("move", "pass", "cards", String.join(",", mine)), 0);
        rejects(() -> g.act(1, move("move", "pass", "cards", String.join(",", mine)), 0));
        assertEquals(Arrays.asList(2, 3, 4), g.waitingOn());
        for (int i = 2; i <= 4; i++) g.autoPlay(i, 0);
        assertEquals("play", g.phase);
        assertTrue(Cards.codes(g.hands.get(1)).containsAll(mine));
        assertTrue(g.hands.get(g.turn).contains(Cards.parse("2C")));
    }

    @Test
    public void randomHeartsGamesFinish() throws Exception {
        for (int seed = 0; seed < 1500; seed++) {
            Random r = new Random(seed);
            int n = 3 + seed % 3;
            Hearts g = new Hearts(ids(n), 100, new Random(seed));
            long now = 0;
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 20000);
                now += 5000;
                if (step % 41 == 0) g = copy(g);
                Json.write(g.publicView());
                if (g.phase.equals("pass")) g.autoPlay(now);
                else if (g.phase.equals("done")) {
                    int sum = 0;
                    for (int p : g.points) sum += p;
                    assertTrue(sum == 26 || sum == 26 * (n - 1));
                    g.proceed(now);
                } else if (g.turn() != 0) {
                    List<?> can = (List<?>) g.privateView(g.turn()).get("legal");
                    lay(g, "" + can.get(r.nextInt(can.size())));
                } else assertTrue(g.tick(now));
            }
            assertFalse(g.winners.isEmpty());
        }
    }

    // ---- The lobby ----

    @Test
    public void lobbyChoicesAreSharedAndStartEveryGame() {
        Room room = new Room(null);
        List<String> t = new ArrayList<>();
        for (String n : new String[]{"A", "B", "C", "D"}) t.add(room.join(n, 0));
        room.remote(move("type", "choose", "game", "eights"), 0);
        room.act(t.get(1), move("type", "choose", "option", "target", "value", "200"), 0);
        room.remote(move("type", "choose", "option", "target", "value", "123"), 0);        // not on offer
        assertTrue(room.view(null).contains("\"choice\":\"eights\""));
        assertTrue(room.view(null).contains("\"label\":\"Play to\",\"value\":200"));
        for (Catalogue.Entry e : Catalogue.GAMES) {
            room.remote(move("type", "choose", "game", e.key), 0);
            room.remote(move("type", "start"), 0);
            assertTrue(room.view(t.get(0)).contains("\"key\":\"" + e.key + "\""));
            assertFalse(room.view(t.get(0)).contains("\"mine\":null"));
            rejects(() -> room.remote(move("type", "start"), 0));
            room.remote(move("type", "end"), 0);
            room.remote(move("type", "lobby"), 0);
        }
        rejects(() -> room.remote(move("type", "leave"), 0));
        room.act(t.get(3), move("type", "leave"), 0);
        room.remote(move("type", "choose", "game", "wordspies"), 0);
        rejects(() -> room.remote(move("type", "start"), 0));
    }

    @Test
    public void leavingHeartsStopsItWithoutAWinner() {
        Room room = new Room(null);
        List<String> t = new ArrayList<>();
        for (String n : new String[]{"A", "B", "C", "D"}) t.add(room.join(n, 0));
        room.remote(move("type", "choose", "game", "hearts"), 0);
        room.act(t.get(0), move("type", "start"), 0);
        room.act(t.get(3), move("type", "leave"), 0);
        assertTrue(room.view(t.get(0)).contains("\"abandoned\":true"));
        assertFalse(room.view(null).contains("\"wins\":1"));
    }

    // ---- The room ----

    @Test
    public void roomSeatsStartsAndHidesHands() throws Exception {
        java.io.File f = java.io.File.createTempFile("room", ".bin");
        assertTrue(f.delete());
        Room room = new Room(f);
        String a = room.join("  Ann ", 0), b = room.join("Bob", 0);
        rejects(() -> room.join("ann", 0));
        rejects(() -> room.act("nope", move("type", "start"), 0));
        room.act(b, move("type", "choose", "game", "gofish"), 0);
        room.act(a, move("type", "start"), 0);
        rejects(() -> room.act(b, move("type", "start"), 0));
        assertTrue(room.view(a).contains("\"mine\":{\"cards\":["));
        assertTrue(room.view(null).contains("\"mine\":null"));
        assertFalse(room.view(null).contains("\"cards\""));
        assertFalse("tokens never go out", room.view(a).contains(b) || room.view(a).contains(a));

        rejects(() -> room.reclaim(2, 0));                  // still connected
        room.tick(Room.AWAY_AFTER + 1);
        String again = room.reclaim(2, Room.AWAY_AFTER + 1);
        assertFalse(room.ping(b, Room.AWAY_AFTER + 1));     // the old phone has lost its seat
        assertTrue(room.ping(again, Room.AWAY_AFTER + 1));

        room.save();
        Room back = new Room(f);
        assertTrue(back.ping(a, 0));
        String x = room.view(a), y = back.view(a);
        assertEquals(x.substring(x.indexOf("\"game\"")), y.substring(y.indexOf("\"game\"")));
        assertTrue(f.delete());
    }

    @SuppressWarnings("unchecked")
    private static <T> T copy(T game) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ObjectOutputStream o = new ObjectOutputStream(b);
        o.writeObject(game);
        o.flush();
        return (T) new ObjectInputStream(new ByteArrayInputStream(b.toByteArray())).readObject();
    }
}
