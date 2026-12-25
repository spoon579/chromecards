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

    // ---- 500 ----

    private static FiveHundred contract(int players, String bid) {
        FiveHundred g = new FiveHundred(ids(players), new Random(1));
        int first = g.turn();
        g.act(first, move("move", "bid", "bid", bid.equals("MI") ? "7S" : bid), 0);
        while (g.phase.equals("bid")) {
            if (bid.equals("MI") && g.contract.equals("7S")) g.act(g.turn(), move("move", "bid", "bid", "MI"), 0);
            else g.act(g.turn(), move("move", "bid", "bid", "Pass"), 0);
        }
        return g;
    }

    /** Gives the players these hands, starting from the contractor, and goes straight to play. */
    private static void rig(FiveHundred g, String... hands) {
        for (int i = 0; i < hands.length; i++) {
            g.hands.set((g.contractor + i) % g.ids.size(), new ArrayList<>(HandRankTest.cards(hands[i])));
        }
        g.turn = g.contractor;
        g.phase = "play";
    }

    private static void playCard(FiveHundred g, String card) {
        g.act(g.turn(), move("move", "play", "card", card), 0);
    }

    @Test
    public void bidValuesAndOrder() {
        assertEquals(40, FiveHundred.value("6S"));
        assertEquals(120, FiveHundred.value("6N"));
        assertEquals(200, FiveHundred.value("7H"));
        assertEquals(260, FiveHundred.value("8C"));
        assertEquals(520, FiveHundred.value("10N"));
        FiveHundred g = new FiveHundred(ids(4), new Random(1));
        rejects(() -> g.act(g.turn(), move("move", "bid", "bid", "MI"), 0));
        g.act(g.turn(), move("move", "bid", "bid", "6H"), 0);
        rejects(() -> g.act(g.turn(), move("move", "bid", "bid", "6D"), 0));
        rejects(() -> g.act(g.turn(), move("move", "bid", "bid", "MI"), 0));
        g.act(g.turn(), move("move", "bid", "bid", "7S"), 0);
        g.act(g.turn(), move("move", "bid", "bid", "MI"), 0);
        rejects(() -> g.act(g.turn(), move("move", "bid", "bid", "7N"), 0));
        g.act(g.turn(), move("move", "bid", "bid", "8S"), 0);
        rejects(() -> g.act(g.turn(), move("move", "bid", "bid", "MI"), 0));
    }

    @Test
    public void everyonePassingDealsAgain() {
        FiveHundred g = new FiveHundred(ids(4), new Random(1));
        int d = g.dealer;
        for (int i = 0; i < 4; i++) g.act(g.turn(), move("move", "bid", "bid", "Pass"), 0);
        assertEquals("bid", g.phase);
        assertEquals((d + 1) % 4, g.dealer);
        assertEquals(2, g.hand);
    }

    @Test
    public void bowersRankAboveTheAce() {
        FiveHundred g = contract(4, "7H");
        String[] order = {"XX", "JH", "JD", "AH", "KH", "QH", "TH", "4H"};
        for (int i = 1; i < order.length; i++) {
            assertTrue(order[i], g.power(Cards.parse(order[i - 1]), 2) > g.power(Cards.parse(order[i]), 2));
        }
        assertTrue(g.power(Cards.parse("4H"), 3) > g.power(Cards.parse("AS"), 3));
        // The left bower is a heart now, so it needn't follow diamonds and must follow hearts.
        rig(g, "AD 5H", "JD 6D", "KD 6H", "QD 7H");
        playCard(g, "AD");
        assertEquals("[6D]", Cards.codes(g.legal(g.turn)).toString());
        rejects(() -> playCard(g, "JD"));
        playCard(g, "6D");
        playCard(g, "KD");
        playCard(g, "QD");
        g.tick(Long.MAX_VALUE);
        assertEquals(1, g.tricks[g.contractor]);
        playCard(g, "5H");
        assertEquals("[JD]", Cards.codes(g.legal(g.turn)).toString());
    }

    @Test
    public void jokerWithoutTrumps() {
        FiveHundred g = contract(4, "7N");
        rig(g, "AD 5H", "XX 6D", "XX 6H", "QD 7H");
        playCard(g, "AD");
        rejects(() -> playCard(g, "XX"));                       // still has a diamond
        playCard(g, "6D");
        assertEquals("may be kept back", 2, g.legal(g.turn).size());
        playCard(g, "XX");
        playCard(g, "QD");
        assertEquals("joker wins", 1, g.tricks[(g.contractor + 2) % 4]);

        FiveHundred l = contract(4, "7N");
        rig(l, "XX 5H", "AS 6D", "KS 6H", "QD 7H");
        rejects(() -> playCard(l, "XX"));                       // must name a suit
        l.act(l.turn(), move("move", "play", "card", "XX", "suit", "S"), 0);
        assertEquals("[AS]", Cards.codes(l.legal(l.turn)).toString());
    }

    @Test
    public void misereSitsPartnerOutAndStopsAtTheFirstTrickWon() {
        FiveHundred g = contract(4, "MI");
        rig(g, "4D 5H", "6D KH", "7D 7H", "8D XX");
        int c = g.contractor;
        playCard(g, "4D");
        playCard(g, "6D");
        assertEquals("partner is skipped", g.ids.get((c + 3) % 4).intValue(), g.turn());
        playCard(g, "8D");
        g.tick(Long.MAX_VALUE);
        assertEquals("play", g.phase);
        g.act(g.turn(), move("move", "play", "card", "XX", "suit", "H"), 0);
        playCard(g, "5H");
        playCard(g, "KH");
        g.tick(Long.MAX_VALUE);
        assertEquals("nothing left to lose", 0, g.tricks[c]);

        FiveHundred lost = contract(4, "MI");
        rig(lost, "AD 5H", "6D KH", "7D 7H", "8D TH");
        playCard(lost, "AD");
        playCard(lost, "6D");
        playCard(lost, "8D");
        lost.tick(Long.MAX_VALUE);
        assertEquals("done", lost.phase);
        assertEquals(-250, lost.scores[lost.team(lost.contractor)]);
        assertEquals("nothing for the others", 0, lost.scores[1 - lost.team(lost.contractor)]);
    }

    @Test
    public void scoringContracts() {
        FiveHundred g = contract(3, "7H");
        for (int i = 0; i < 400 && !g.phase.equals("done"); i++) {
            if (g.turn() != 0) g.autoPlay(0);
            else g.tick(Long.MAX_VALUE);
        }
        int took = g.tricks[g.contractor];
        for (int i = 0; i < 3; i++) {
            int want = i == g.contractor ? (took == 10 ? 250 : took >= 7 ? 200 : -200) : 10 * g.tricks[i];
            assertEquals(want, g.scores[i]);
        }
    }

    @Test
    public void random500GamesFinish() throws Exception {
        int misere = 0, open = 0, won = 0;
        for (int seed = 0; seed < 3000; seed++) {
            Random r = new Random(seed);
            int n = 3 + seed % 2;
            FiveHundred g = new FiveHundred(ids(n), new Random(seed));
            long now = 0;
            for (int step = 0; !g.over; step++) {
                assertTrue("game " + seed + " never ends", step < 60000);
                now += 5000;
                if (step % 53 == 0) g = copy(g);
                int all = g.kitty.size() + g.trickCards.size();
                for (List<Integer> h : g.hands) all += h.size();
                if (g.phase.equals("bid") || g.phase.equals("kitty")) assertEquals(n == 4 ? 43 : 33, all);
                Json.write(g.publicView());
                if (g.phase.equals("done")) {
                    int t = 0;
                    for (int x : g.tricks) t += x;
                    if (!g.contract.endsWith("M") && !g.contract.equals("MI")) assertEquals(10, t);
                    if (g.contract.equals("MI")) misere++;
                    if (g.contract.equals("OM")) open++;
                    g.act(1, move("move", "deal"), now);
                } else if (g.turn() == 0) {
                    assertTrue(g.tick(now));
                } else if (g.phase.equals("bid") && r.nextInt(3) == 0) {
                    List<?> can = (List<?>) g.privateView(g.turn()).get("bids");
                    if (can.isEmpty()) g.autoPlay(now);
                    else g.act(g.turn(), move("move", "bid", "bid", "" + can.get(Math.min(can.size() - 1, r.nextInt(8)))), now);
                } else if (g.phase.equals("play") && r.nextBoolean()) {
                    Map<String, Object> v = g.privateView(g.turn());
                    List<?> can = (List<?>) v.get("legal"), names = (List<?>) v.get("nameSuit");
                    assertFalse(can.isEmpty());
                    g.act(g.turn(), move("move", "play", "card", "" + can.get(r.nextInt(can.size())),
                            "suit", names.isEmpty() ? "" : "" + names.get(r.nextInt(names.size()))), now);
                } else {
                    g.autoPlay(now);
                }
            }
            if (!g.winners.isEmpty()) won++;
        }
        assertEquals(3000, won);
        assertTrue(misere > 20 && open > 5);
    }

    @Test
    public void leaving500StopsItWithoutAWinner() {
        Room room = new Room(null);
        List<String> t = new ArrayList<>();
        for (String n : new String[]{"A", "B", "C", "D"}) t.add(room.join(n, 0));
        room.act(t.get(0), move("type", "start", "game", "fivehundred", "partner", "2"), 0);
        assertTrue(room.view(null).contains("\"seats\":[{\"id\":1,\"team\":0"));
        assertTrue(room.view(null).contains("{\"id\":2,\"team\":0"));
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
        rejects(() -> room.act("nope", move("type", "start", "game", "holdem"), 0));
        room.act(a, move("type", "start", "game", "gofish"), 0);
        rejects(() -> room.act(b, move("type", "start", "game", "snap"), 0));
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
