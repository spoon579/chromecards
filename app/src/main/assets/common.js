'use strict';
var SHAPES = {
  H: 'M12 21.5C5 15.3 2 11.7 2 7.9 2 4.7 4.3 3 6.8 3 9 3 11 4.2 12 6.5 13 4.2 15 3 17.2 3 19.7 3 22 4.7 22 7.9 22 11.7 19 15.3 12 21.5z',
  D: 'M12 1.5 20 12 12 22.5 4 12z',
  S: 'M12 1.8C17 7.3 22 10.4 22 14.6c0 2.8-2.1 4.5-4.5 4.5-1.8 0-3.4-.8-4.4-2.3.2 2.3 1 3.9 2.6 5.2H8.3c1.6-1.3 2.4-2.9 2.6-5.2-1 1.5-2.6 2.3-4.4 2.3C4.1 19.1 2 17.4 2 14.6 2 10.4 7 7.3 12 1.8z',
  C: 'M12 1.8a5 5 0 1 1 0 10 5 5 0 1 1 0-10zM6.7 9.2a5 5 0 1 1 0 10 5 5 0 1 1 0-10zM17.3 9.2a5 5 0 1 1 0 10 5 5 0 1 1 0-10zM9.5 9h5v7h-1.7c.1 2.6 1 4.3 2.9 6H8.3c1.9-1.7 2.8-3.4 2.9-6H9.5z'
};
var RANK_NAMES = ['two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'jack', 'queen', 'king', 'ace'];
var GAMES = { holdem: "Texas Hold'em", gofish: 'Go Fish', snap: 'Snap', blackjack: 'Blackjack', fivehundred: '500' };

function esc(s) {
  return String(s).replace(/[&<>"']/g, function (c) { return '&#' + c.charCodeAt(0) + ';'; });
}
function suit(s, cls) { return '<svg class="' + cls + '" viewBox="0 0 24 24"><path d="' + SHAPES[s] + '"/></svg>'; }
/** One card: "TH" is the ten of hearts; nothing means face down. */
function card(code, extra) {
  if (!code) return '<div class="card back ' + (extra || '') + '"></div>';
  if (code === 'XX') {
    return '<div class="card joker ' + (extra || '') + '"><b>Joker</b><svg class="big" viewBox="0 0 24 24"><path d="' +
      'M12 1.5l2.9 6.6 7.1.7-5.4 4.8 1.6 7.1L12 17l-6.2 3.7 1.6-7.1L2 8.8l7.1-.7z' + '"/></svg></div>';
  }
  var s = code[1];
  return '<div class="card ' + (s === 'H' || s === 'D' ? 'red ' : '') + (extra || '') + '"><b>' +
    (code[0] === 'T' ? '10' : code[0]) + '</b>' + suit(s, 'small') + suit(s, 'big') + '</div>';
}
function rankOf(code) { return '23456789TJQKA'.indexOf(code[0]) + 2; }
function shortRank(r) { return r <= 10 ? String(r) : 'JQKA'[r - 11]; }
function plural(r) { return r === 6 ? 'sixes' : RANK_NAMES[r - 2] + 's'; }
function one(r) { return (r === 14 || r === 8 ? 'an ' : 'a ') + RANK_NAMES[r - 2]; }
/** A bid in 500, such as "7H", as an icon or in words. */
var SUIT_NAMES = { S: 'spades', C: 'clubs', D: 'diamonds', H: 'hearts', N: 'no trumps' };
function bidText(b) {
  if (b === 'MI') return 'misère';
  if (b === 'OM') return 'open misère';
  return b.slice(0, -1) + ' ' + SUIT_NAMES[b.slice(-1)];
}
function bidIcon(b) {
  if (b === 'MI') return 'Misère';
  if (b === 'OM') return 'Open misère';
  var s = b.slice(-1);
  return b.slice(0, -1) + (s === 'N' ? ' NT' : suit(s, 'pip'));
}
function cardName(c) { return c === 'XX' ? 'the joker' : 'the ' + RANK_NAMES[rankOf(c) - 2] + ' of ' + SUIT_NAMES[c[1]]; }
/** The sides in 500: one name each, or two partners. */
function sides(state) {
  return state.game.scores.map(function (score, t) {
    var who = state.game.seats.filter(function (x) { return x.team === t; });
    return { score: score, ids: who.map(function (x) { return x.id; }), name: list(who.map(function (x) { return nameOf(state, x.id); })) };
  });
}
function signed(n) { return (n > 0 ? '+' : n < 0 ? '−' : '') + num(Math.abs(n)); }
function num(n) { return Number(n).toLocaleString('en-AU'); }
function list(names) {
  return names.length < 2 ? names.join('') : names.slice(0, -1).join(', ') + ' and ' + names[names.length - 1];
}
function byId(items, id) { return items.filter(function (x) { return x.id === id; })[0]; }
function nameOf(state, id) { var p = byId(state.players, id); return p ? p.name : 'Someone'; }
function winnersText(state) {
  if (state.game.abandoned) return 'Game stopped';
  var w = state.game.winners.map(function (id) { return nameOf(state, id); });
  return w.length > 1 ? list(w) + (state.game.key === 'fivehundred' ? ' win' : ' tie') : w.length ? w[0] + ' wins' : 'Game over';
}

/** Keeps the page up to date, reconnecting whenever the connection drops. */
function connect(getToken, onState) {
  var source = null, latest = 0, pages = null;
  function open() {
    if (source) source.close();
    source = new EventSource('/events?token=' + encodeURIComponent(getToken() || ''));
    source.onmessage = function (e) {
      var state = JSON.parse(e.data);
      // The app on the TV has been updated since this page was opened.
      if (pages !== null && pages !== state.pages) { location.reload(); return; }
      pages = state.pages;
      latest = state.rev;
      onState(state);
    };
    source.onerror = function () {
      if (source.readyState === 2) setTimeout(open, 1500);
    };
  }
  open();
  return { reopen: open, latest: function () { return latest; } };
}
