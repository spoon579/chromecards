# ChromeCards

Card games for the lounge room. The table is on the TV, and everyone holds
their own cards on their phone. A personal Android TV app for Chromecast with
Google TV that runs entirely on the home Wi-Fi.

## Playing

1. Open ChromeCards on the Chromecast.
2. Scan the QR code with each phone and type a name. Nothing to install.
3. When everyone is in, pick a game with the TV remote or on any phone.

During a game, OK on the remote carries on between hands or opens a menu, and Back
closes it. In the lobby, Back closes the app.

| Game | Players | Notes |
| --- | --- | --- |
| Texas Hold'em | 2 to 10 | No limit, play chips, side pots. Choose starting chips and how fast the blinds go up. Anyone out of chips can buy back in. |
| Blackjack | 1 to 7 | Against an automatic dealer who stands on 17. Double, split, 3 to 2 for a blackjack. Furthest ahead after the last round wins. |
| Liar's Dice | 2 to 8 | Five dice each, ones wild unless you turn that off. Whoever is wrong loses a die. |
| Word Spies | 4 to 10 | Two teams, 25 words. The clue-givers' phones show which words are whose. |
| Crazy Eights | 2 to 8 | Optional action cards: twos, queens and aces. One round, or to 100 or 200 points. |
| Hearts | 3 to 5 | Passing, no points on the first trick, shooting the moon. To 50 or 100 points. |
| Go Fish | 2 to 8 | Getting the card you asked for earns another go. Run out and you pick up five more. |
| Snap | 2 to 10 | One pile in the middle. A wrong snap costs a card. |

If a phone locks or drops off the Wi-Fi, its seat and cards are kept. Come back
to the page, or scan the code again and tap your name. While someone is away,
the others can play their turn for them. Closing the app on the Chromecast
doesn't lose the game either.

## Getting the APK

Every push to `main` is tested and built by GitHub Actions. The newest build is
always `chromecards.apk` on the **Latest build** release.

## Installing on the Chromecast

With Wireless debugging already on (Settings > System > Developer options):

```
adb pair <chromecast-ip>:<pairing port>     (first time only)
adb connect <chromecast-ip>:<port>
adb install -r chromecards.apk
```

## How it works

- `game/` is plain Java with no Android in it: the rules, the lobby (`Room`) and
  a small web server (`Server`). `MainActivity` starts it and shows `/tv`.
- Each phone keeps `/events` open and is sent only its own cards. The public
  view that goes to the TV and everyone else never includes hidden cards.
- `assets/tv.html` draws the table and `assets/phone.html` the phone.

To add a game: extend `Game`, add it to `Catalogue`, then draw it in `DRAW` (tv.html)
and `SCREEN` (phone.html). Its options appear in the lobby by themselves.

## Trying it on a computer

Needs a JDK (17 or later). From the repo folder:

```
mkdir -p out
javac -d out app/src/main/java/com/spoon579/chromecards/game/*.java \
  app/src/test/java/com/spoon579/chromecards/game/DevServer.java
java -cp out com.spoon579.chromecards.game.DevServer
```

Open `http://localhost:8080/tv` for the table (the arrow keys, Enter and Escape stand in
for the remote), and `http://localhost:8080` in
separate private windows for the players. To use real phones, pass the port and
the computer's address: `DevServer 8080 192.168.1.20`.
