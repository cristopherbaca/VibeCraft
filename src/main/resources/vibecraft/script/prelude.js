// Runs before every script and makes the global "vibe". host(kind, json) is the only way out, and it only carries text.
(function (host) {
  'use strict';
  var parse = JSON.parse, stringify = JSON.stringify, handlers = {}, next = 1;

  function ask(kind, payload) {
    var answer = parse(host(kind, stringify(payload)));
    if (answer.error) {
      var e = new Error(answer.error.message);
      e.name = 'ActionError';
      e.code = answer.error.code;
      throw e;
    }
    return answer.value;
  }

  function keep(fn) {
    if (typeof fn !== 'function') throw new TypeError('A function is needed here');
    handlers[next] = fn;
    return next++;
  }

  // These could take all memory of the game with one short call.
  ['repeat', 'padStart', 'padEnd'].forEach(function (name) {
    var original = String.prototype[name];
    Object.defineProperty(String.prototype, name, { value: function (n, fill) {
      if (Number(n) * Math.max(1, name === 'repeat' ? String(this).length : 1) > 1000000) throw new RangeError('This text would be too long');
      return original.call(this, n, fill);
    } });
  });

  var vibe = {
    call: function (action, args) { return ask('call', { action: String(action), args: args || {} }); },
    on: function (event, filter, fn) {
      if (typeof filter === 'function') { fn = filter; filter = {}; }
      var id = keep(fn);
      ask('on', { id: id, event: String(event), filter: filter });
      return id;
    },
    every: function (ticks, fn) { var id = keep(fn); ask('timer', { id: id, ticks: ticks, repeat: true }); return id; },
    after: function (ticks, fn) { var id = keep(fn); ask('timer', { id: id, ticks: ticks, repeat: false }); return id; },
    off: function (id) { delete handlers[id]; ask('off', { id: id }); },
    action: function (name, description, inputs, fn) { var id = keep(fn); ask('action', { id: id, name: String(name), description: String(description), inputs: inputs || {} }); },
    log: function () { ask('log', Array.prototype.map.call(arguments, function (x) { return typeof x === 'string' ? x : stringify(x); }).join(' ')); },
    say: function (text) { ask('say', String(text)); },
    store: Object.freeze({
      get: function (key, fallback) { var v = ask('get', String(key)); return v === null ? fallback : v; },
      set: function (key, value) { ask('set', { key: String(key), value: value === undefined ? null : value }); }
    })
  };
  Object.defineProperty(globalThis, 'vibe', { value: Object.freeze(vibe) });

  return function (id, json) { if (handlers[id]) return handlers[id](parse(json)); };
})
