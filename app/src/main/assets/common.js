'use strict';
var SHAPES = {
  H: 'M12 21.5C5 15.3 2 11.7 2 7.9 2 4.7 4.3 3 6.8 3 9 3 11 4.2 12 6.5 13 4.2 15 3 17.2 3 19.7 3 22 4.7 22 7.9 22 11.7 19 15.3 12 21.5z',
  D: 'M12 1.5 20 12 12 22.5 4 12z',
  S: 'M12 1.8C17 7.3 22 10.4 22 14.6c0 2.8-2.1 4.5-4.5 4.5-1.8 0-3.4-.8-4.4-2.3.2 2.3 1 3.9 2.6 5.2H8.3c1.6-1.3 2.4-2.9 2.6-5.2-1 1.5-2.6 2.3-4.4 2.3C4.1 19.1 2 17.4 2 14.6 2 10.4 7 7.3 12 1.8z',
  C: 'M12 1.8a5 5 0 1 1 0 10 5 5 0 1 1 0-10zM6.7 9.2a5 5 0 1 1 0 10 5 5 0 1 1 0-10zM17.3 9.2a5 5 0 1 1 0 10 5 5 0 1 1 0-10zM9.5 9h5v7h-1.7c.1 2.6 1 4.3 2.9 6H8.3c1.9-1.7 2.8-3.4 2.9-6H9.5z'
};
var RANK_NAMES = ['two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'jack', 'queen', 'king', 'ace'];
var GAMES = { holdem: "Texas Hold'em", gofish: 'Go Fish', snap: 'Snap' };

function esc(s) {
  return String(s).replace(/[&<>"']/g, function (c) { return '&#' + c.charCodeAt(0) + ';'; });
}
function suit(s, cls) { return '<svg class="' + cls + '" viewBox="0 0 24 24"><path d="' + SHAPES[s] + '"/></svg>'; }
/** One card: "TH" is the ten of hearts; nothing means face down. */
function card(code, extra) {
  if (!code) return '<div class="card back ' + (extra || '') + '"></div>';
  var s = code[1];
  return '<div class="card ' + (s === 'H' || s === 'D' ? 'red ' : '') + (extra || '') + '"><b>' +
    (code[0] === 'T' ? '10' : code[0]) + '</b>' + suit(s, 'small') + suit(s, 'big') + '</div>';
}
function rankOf(code) { return '23456789TJQKA'.indexOf(code[0]) + 2; }
function shortRank(r) { return r <= 10 ? String(r) : 'JQKA'[r - 11]; }
function plural(r) { return r === 6 ? 'sixes' : RANK_NAMES[r - 2] + 's'; }
function one(r) { return (r === 14 || r === 8 ? 'an ' : 'a ') + RANK_NAMES[r - 2]; }
function num(n) { return Number(n).toLocaleString('en-AU'); }
function list(names) {
  return names.length < 2 ? names.join('') : names.slice(0, -1).join(', ') + ' and ' + names[names.length - 1];
}
function byId(items, id) { return items.filter(function (x) { return x.id === id; })[0]; }
function nameOf(state, id) { var p = byId(state.players, id); return p ? p.name : 'Someone'; }
function winnersText(state) {
  var w = state.game.winners.map(function (id) { return nameOf(state, id); });
  return w.length > 1 ? list(w) + ' tie' : w.length ? w[0] + ' wins' : 'Game over';
}

/** Keeps the page up to date, reconnecting whenever the connection drops. */
function connect(getToken, onState) {
  var source = null, latest = 0;
  function open() {
    if (source) source.close();
    source = new EventSource('/events?token=' + encodeURIComponent(getToken() || ''));
    source.onmessage = function (e) {
      var state = JSON.parse(e.data);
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
