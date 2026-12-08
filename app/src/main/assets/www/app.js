/* Notebook for the Galaxy Z Fold 7.
 *
 * The book is a list of leaves. Each leaf has two sides, a front (recto) and a
 * back (verso), and each side holds typed text, ink strokes and optionally a
 * map. Sides are numbered 0, 1, 2, ...: side 2n is the front of leaf n and
 * side 2n+1 its back.
 *
 * Unfolded, the screen shows a spread with the spine on the crease: spread k
 * has the back of leaf k-1 on the left (or the inside of the cover when k = 0)
 * and the front of leaf k on the right. Turning the right page lifts leaf k
 * over the spine, so its back lands on the left. Folded, the cover screen
 * shows the closed book, or one side at a time once it is opened.
 *
 * The page curl is the one from the DnD-tools codex book reader (itself from
 * the Sinterklaas book), extended to a two-page spread: the turning page is
 * clipped along the fold line and the part past it is reflected across that
 * line, showing the other side of the same leaf.
 */
(function () {
  'use strict';

  var KEY = 'fold-notebook-v1';
  var HANDS = {
    cedarville: { f: "'Cedarville Cursive'", s: 4.5, l: 'Neat cursive' },
    aurore: { f: "'La Belle Aurore'", s: 4.7, l: 'Old-fashioned' },
    kalam: { f: "'Kalam'", s: 4.2, l: 'Field notes' },
    caveat: { f: "'Caveat'", s: 5.6, l: 'Quick notes' },
    dawning: { f: "'Dawning of a New Day'", s: 5.9, l: 'Hurried' },
    fell: { f: "'IM Fell English'", s: 4.6, l: 'Old print' },
  };
  var INKS = [['Iron gall', '#2a1c13'], ['Sepia', '#6b3d14'], ['Oxblood', '#7a1a1e'], ['Indigo', '#22305a'], ['Frost', '#2f6c8c'], ['Verdigris', '#2f5a46']];
  var NIBS = [['Fine nib', 0.55], ['Medium nib', 0.95], ['Broad nib', 1.6]];
  var COVERS = ['#5a2a1a', '#7a1a1e', '#2b3a2a', '#1f2a3a', '#2a211c', '#5d6670'];
  var SNOW = '<svg viewBox="0 0 100 100" aria-hidden="true"><path d="M50 8v84M14 29l72 42M14 71l72-42M50 8l-7 9m7-9l7 9M50 92l-7-9m7 9l7-9M14 29l11-1m-11 1l4 10M86 71l-11 1m11-1l-4-10M14 71l4-10m-4 10l11 1M86 29l-4 10m4-10l-11-1" fill="none" stroke="currentColor" stroke-width="5" stroke-linecap="round"/></svg>';
  var NIB_ANGLE = -0.7; // radians: a quill held at about 40 degrees
  var BAR = 50;

  /* ---------- state ---------- */
  function uid() { return Date.now().toString(36) + Math.random().toString(36).slice(2, 7); }
  function blankSide() { return { t: '', k: [], m: null }; }
  function blankLeaf() { return { id: uid(), f: blankSide(), b: blankSide() }; }
  function emptySide(s) { return !s.t.trim() && !s.k.length && !s.m && !s.p; }
  function emptyLeaf(l) { return emptySide(l.f) && emptySide(l.b); }

  var S = load();
  function load() {
    var d = null;
    try { d = JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (e) { d = null; }
    if (!d || !Array.isArray(d.leaves)) {
      d = { v: 1, title: 'Field Journal', sub: 'of the Winter Walker', owner: 'Boryn Hornraven', cover: '#5a2a1a', hand: 'cedarville', ink: 0, nib: 1, sound: true, at: 0, last: 0, leaves: [blankLeaf(), blankLeaf()] };
    }
    // Keep one blank leaf at the back, no more.
    while (d.leaves.length > 2 && emptyLeaf(d.leaves[d.leaves.length - 1]) && emptyLeaf(d.leaves[d.leaves.length - 2])) d.leaves.pop();
    var max = d.leaves.length * 2 - 1;
    d.at = Math.min(Math.max(0, d.at | 0), max);
    d.last = Math.min(Math.max(0, d.last | 0), max);
    if (!HANDS[d.hand]) d.hand = 'cedarville';
    return d;
  }
  var saveTimer = 0;
  function save() { clearTimeout(saveTimer); saveTimer = setTimeout(flush, 250); }
  function flush() {
    clearTimeout(saveTimer);
    try { localStorage.setItem(KEY, JSON.stringify(S)); } catch (e) { hint('Could not save: the notebook is full.'); }
  }
  window.notebookFlush = flush;

  function side(i) { var l = S.leaves[i >> 1]; return l ? (i & 1 ? l.b : l.f) : null; }
  function ensureSide(i) { while (S.leaves.length * 2 <= i) S.leaves.push(blankLeaf()); }
  function spreadOf(i) { return (i + 1) >> 1; }
  function leftRef(k) { return k === 0 ? { ep: true } : { i: 2 * k - 1 }; }
  function rightRef(k) { return { i: 2 * k }; }

  /* ---------- view state ---------- */
  var mode = '';          // 'spread' (unfolded) or 'single' (cover screen)
  var open = false;
  var pen = 'write';      // write | ink | erase
  var busy = false;       // a page or the cover is moving
  var PW = 0, PH = 0;     // one page, in CSS pixels
  var fullH = 0, lastW = 0;
  var dpr = Math.min(3, window.devicePixelRatio || 1);
  var undo = [];

  var $ = function (s, r) { return (r || document).querySelector(s); };
  var root = document.documentElement;
  var desk = $('#desk'), stage = $('#stage'), book = $('#book'), pagesEl = $('#pages');
  function div(c) { var d = document.createElement('div'); d.className = c; return d; }

  /* ---------- sound (from the Sinterklaas book, via DnD-tools) ---------- */
  function play(name, vol) {
    if (!S.sound) return;
    try {
      var a = new Audio('sounds/' + name + '.mp3');
      a.volume = vol == null ? 0.55 : vol;
      a.playbackRate = 0.92 + Math.random() * 0.16;
      a.play().catch(function () {});
    } catch (e) { /* no sound is fine */ }
  }
  function pageSound(vol) { play('page' + (1 + Math.floor(Math.random() * 4)), vol); }

  var hintTimer = 0;
  function hint(t, ms) {
    var h = $('#hint'); h.textContent = t || ''; h.style.opacity = t ? 1 : 0;
    clearTimeout(hintTimer); if (t && ms) hintTimer = setTimeout(function () { h.style.opacity = 0; }, ms);
  }

  /* ---------- layout ---------- */
  function measure() {
    var w = window.innerWidth, h = window.innerHeight;
    if (w !== lastW) { lastW = w; fullH = h; } else if (!typing()) fullH = h;
    var m = w >= 560 ? 'spread' : 'single';
    var avail = fullH - BAR - cutTop();
    if (m === 'spread') {
      PW = Math.floor(w / 2) - 12;
      PH = avail - 22;
      book.style.left = (w / 2 - PW) + 'px';
    } else {
      PW = w - 26;
      PH = avail - 20;
      book.style.left = '16px';
    }
    book.style.top = '10px';
    book.style.width = (m === 'spread' ? PW * 2 : PW) + 'px';
    book.style.height = PH + 'px';
    return m;
  }
  function cutTop() { return parseFloat(getComputedStyle(document.getElementById('bar')).paddingTop) - 6 || 0; }
  /** Called by the Android shell with the camera cutout's safe insets, in CSS pixels. */
  var lastCut = -1;
  window.notebookInsets = function (top) {
    top = Math.max(0, Math.round(top || 0));
    // The inner screen's camera hole sits at the same height as the cover
    // screen's, but Android does not always report it. Remember the height the
    // cover screen reports and use it on both; before that, a typical height.
    if (top > 0 && top !== S.cut) { S.cut = top; save(); }
    if (window.NotebookAndroid) top = Math.max(top, S.cut || 26);
    if (top === lastCut) return;
    lastCut = top;
    root.style.setProperty('--cut-top', top + 'px');
    (function apply() {
      // the toolbar moves at once; the pages re-fit when nothing is moving
      if (!mode) return;
      if (busy || typing()) { setTimeout(apply, 400); return; }
      relayout(false);
    })();
  };
  function typing() { var a = document.activeElement; return !!(a && a.classList && a.classList.contains('txt')); }

  function applyHand() {
    var h = HANDS[S.hand];
    pagesEl.style.setProperty('--hand', h.f);
    pagesEl.style.setProperty('--fs', h.s);
    root.style.setProperty('--cover', S.cover);
    measureRule();
  }
  /**
   * Where the ruled line goes: just under the baseline of the chosen hand.
   * Fonts sit differently in their line, so measure rather than guess.
   */
  function measureRule() {
    if (!PW) return;
    var u = PW / 100, probe = div('pg');
    probe.style.cssText = 'position:absolute;left:-9999px;top:0;visibility:hidden;height:' + Math.round(u * 20) + 'px;width:' + PW + 'px';
    probe.style.setProperty('--u', u + 'px');
    var t = div('txt');
    t.style.padding = '0'; t.style.backgroundImage = 'none';
    t.innerHTML = 'Hg<span style="display:inline-block;width:1px;height:0;vertical-align:baseline"></span>';
    probe.appendChild(t); pagesEl.appendChild(probe);
    var base = t.querySelector('span').offsetTop, fs = parseFloat(getComputedStyle(t).fontSize) || u * 4.5;
    probe.remove();
    // the line is drawn at the bottom of each line-height tile
    var off = base + fs * 0.04 - u * 7.6 + 1;
    pagesEl.style.setProperty('--rule-off', off.toFixed(1) + 'px');
  }

  /* ---------- a torn scrap for maps ---------- */
  function seeded(str) {
    var h = 2166136261;
    for (var i = 0; i < str.length; i++) { h ^= str.charCodeAt(i); h = Math.imul(h, 16777619); }
    return function () { h ^= h << 13; h ^= h >>> 17; h ^= h << 5; return ((h >>> 0) % 10000) / 10000; };
  }
  /** A ragged outline: small bites all round, and one deeper tear somewhere along an edge. */
  function tornEdge(rnd) {
    var pts = [], steps = 26, deep = Math.floor(rnd() * 4), at = 0.2 + rnd() * 0.6;
    function jag(e, t) { var d = 0.4 + rnd() * 2.6; if (e === deep && Math.abs(t - at) < 0.08) d += 4 + rnd() * 4; return d; }
    for (var e = 0; e < 4; e++) {
      for (var i = 0; i < steps; i++) {
        var t = i / steps, d = jag(e, t), q = 100 * t;
        if (e === 0) pts.push([q, d]);
        else if (e === 1) pts.push([100 - d, q]);
        else if (e === 2) pts.push([100 - q, 100 - d]);
        else pts.push([d, 100 - q]);
      }
    }
    return 'polygon(' + pts.map(function (p) { return p[0].toFixed(1) + '% ' + p[1].toFixed(1) + '%'; }).join(',') + ')';
  }

  /* ---------- the paper, drawn once ---------- */
  // Every page shares one paper image the size of a page: texture, tint and
  // vignette flattened together, so the phone paints a picture instead of
  // blending layers on every frame of a turn.
  var paperImg = null, paperTex = null, baking = 0;
  function bakePaper() {
    var w = PW, h = PH, job = ++baking;
    if (!w || (paperImg && paperImg.w === w && paperImg.h === h)) return;
    var go = function () {
      if (job !== baking) return;
      var k = Math.min(dpr, 2), cw = Math.round((w + 6) * k), ch = Math.round((h + 6) * k);
      var c = document.createElement('canvas'); c.width = cw; c.height = ch;
      var g = c.getContext('2d'), u = w / 100;
      var rg = g.createRadialGradient(cw / 2, ch * 0.42, 0, cw / 2, ch * 0.42, Math.hypot(cw, ch) / 2);
      rg.addColorStop(0, '#f4e6c6'); rg.addColorStop(0.6, '#e6d3a6'); rg.addColorStop(1, '#cfb483');
      g.fillStyle = rg; g.fillRect(0, 0, cw, ch);
      g.globalCompositeOperation = 'hard-light';
      var pat = g.createPattern(paperTex, 'repeat'), sc = 320 * k / paperTex.width;
      if (pat.setTransform) pat.setTransform(new DOMMatrix([sc, 0, 0, sc, 0, 0]));
      g.fillStyle = pat; g.fillRect(0, 0, cw, ch);
      g.globalCompositeOperation = 'source-over';
      // inset vignette: a ring outside the page casting its shadow inward
      var blur = 7 * u * k;
      g.save(); g.beginPath(); g.rect(-cw, -ch, cw * 3, ch * 3); g.rect(0, 0, cw, ch);
      g.shadowColor = 'rgba(110,65,15,.38)'; g.shadowBlur = blur; g.fillStyle = '#000';
      g.translate(0, 0); g.fill('evenodd'); g.restore();
      c.toBlob(function (b) {
        if (!b || job !== baking) return;
        if (paperImg) URL.revokeObjectURL(paperImg.url);
        paperImg = { w: w, h: h, url: URL.createObjectURL(b) };
        root.style.setProperty('--paper-img', 'url(' + paperImg.url + ')');
        document.querySelectorAll('.pg .paper').forEach(function (p) { if (!p.parentNode.classList.contains('endpaper')) p.classList.add('baked'); });
      }, 'image/jpeg', 0.9);
    };
    if (paperTex && paperTex.complete) go();
    else { paperTex = new Image(); paperTex.onload = go; paperTex.src = 'textures/paper.jpg'; }
  }

  /* ---------- pages ---------- */
  var mapURL = {};
  function pageEl(ref, cls, live) {
    var el = div('pg ' + cls);
    el.style.width = PW + 'px';
    el.style.height = PH + 'px';
    el.style.setProperty('--u', (PW / 100) + 'px');
    el.appendChild(div(paperImg && paperImg.w === PW && paperImg.h === PH ? 'paper baked' : 'paper'));
    if (ref.ep) {
      el.classList.add('endpaper');
      el.appendChild(div('ep'));
      var ex = div('ex'); ex.innerHTML = 'Ex libris<b></b>'; ex.querySelector('b').textContent = S.owner || '';
      el.appendChild(ex);
      return el;
    }
    if (!ref.blank) {
      var sd = side(ref.i);
      el.dataset.i = ref.i;
      var ids = [sd.m, sd.p].filter(Boolean);
      if (ids.length) {
        // Maps and scanned notes lie in the book as torn scraps.
        el.classList.add('hasmap');
        var mp = div('map' + (ids.length > 1 ? ' two' : ''));
        ids.forEach(function (id) {
          var sw = div('scrapw'), sc = div('scrap'), img = document.createElement('img');
          img.alt = id === sd.m ? 'Map' : 'Scanned note'; img.dataset.mid = id;
          if (mapURL[id]) img.src = mapURL[id]; else loadMap(id);
          var rnd = seeded(id);
          sw.style.setProperty('--rot', ((rnd() - 0.5) * 5).toFixed(2) + 'deg');
          sc.style.clipPath = tornEdge(rnd);
          sc.appendChild(img); sw.appendChild(sc); mp.appendChild(sw);
        });
        el.appendChild(mp);
      }
      var t = div('txt');
      t.textContent = sd.t;
      if (ref.i === 0 && emptySide(sd)) t.dataset.ph = 'Write here, or switch to Ink and draw.';
      if (live) {
        t.contentEditable = 'plaintext-only';
        if (t.contentEditable !== 'plaintext-only') t.contentEditable = 'true';
        t.spellcheck = false;
        t.setAttribute('aria-label', 'Page ' + (ref.i + 1));
        t.dataset.i = ref.i;
      }
      el.appendChild(t);
      if (live || sd.k.length) {
        var cv = document.createElement('canvas');
        cv.className = 'ink';
        cv.width = Math.round(PW * dpr); cv.height = Math.round(PH * dpr);
        el.appendChild(cv);
        drawAll(cv, sd.k);
      }
      var fo = div('folio'); fo.textContent = String(ref.i + 1); el.appendChild(fo);
    }
    return el;
  }

  function render() {
    pagesEl.innerHTML = '';
    pagesEl.classList.remove('turning');
    pagesEl.style.perspective = '';
    desk.classList.toggle('closed', !open);
    root.classList.toggle('inking', pen !== 'write');
    if (!open) { renderClosed(); return; }
    if (mode === 'spread') {
      var k = spreadOf(S.at);
      ensureSide(2 * k);
      var L = pageEl(leftRef(k), 'l live', true), R = pageEl(rightRef(k), 'r live', true);
      L.style.left = '0px'; R.style.left = PW + 'px';
      pagesEl.append(L, R);
      // the block of pages under each side thickens as the book is read
      var frac = k / Math.max(1, S.leaves.length);
      pagesEl.style.setProperty('--le', k === 0 ? '0px' : Math.round(2 + frac * 7) + 'px');
      pagesEl.style.setProperty('--re', Math.round(2 + (1 - frac) * 7) + 'px');
      addEars(true, true);
    } else {
      ensureSide(S.at);
      var P = pageEl({ i: S.at }, 's live', true);
      P.style.left = '0px';
      pagesEl.appendChild(P);
      addEars(true, true);
    }
  }

  function addEars() {
    [['prev', 'b'], ['prev', 't'], ['next', 'b'], ['next', 't']].forEach(function (e) {
      var b = document.createElement('button');
      b.className = 'ear ' + e[0] + ' ' + e[1];
      b.setAttribute('aria-label', e[0] === 'next' ? 'Turn the page' : 'Turn back');
      b.dataset.dir = e[0] === 'next' ? 1 : -1;
      b.dataset.cy = e[1] === 't' ? 0 : 1;
      wireTurn(b);
      pagesEl.appendChild(b);
    });
    ['prev', 'next'].forEach(function (d) {
      var b = document.createElement('button');
      b.className = 'edge ' + d; b.tabIndex = -1; b.setAttribute('aria-hidden', 'true');
      b.dataset.dir = d === 'next' ? 1 : -1; b.dataset.cy = 'finger';
      wireTurn(b);
      pagesEl.appendChild(b);
    });
  }

  /* ---------- ink ---------- */
  function drawAll(cv, strokes) {
    var ctx = cv.getContext('2d'), u = PW / 100;
    ctx.setTransform(1, 0, 0, 1, 0, 0);
    ctx.clearRect(0, 0, cv.width, cv.height);
    ctx.setTransform(dpr * u, 0, 0, dpr * u, 0, 0);
    for (var i = 0; i < strokes.length; i++) drawStroke(ctx, strokes[i], 0);
  }
  /** A quill: the line is broad across the nib's angle and thin along it. */
  function nibWidth(s, dx, dy) {
    if (!dx && !dy) return s.w * 0.7;
    return s.w * (0.32 + 0.68 * Math.abs(Math.sin(Math.atan2(dy, dx) - NIB_ANGLE)));
  }
  function drawStroke(ctx, s, from) {
    var p = s.p, n = p.length / 2;
    ctx.strokeStyle = s.c; ctx.fillStyle = s.c; ctx.lineCap = 'round'; ctx.lineJoin = 'round'; ctx.globalAlpha = 0.9;
    if (n === 1) { ctx.beginPath(); ctx.arc(p[0], p[1], s.w * 0.45, 0, 7); ctx.fill(); return; }
    var w = s._w || nibWidth(s, p[2] - p[0], p[3] - p[1]);
    for (var j = Math.max(1, from); j < n; j++) {
      var x0 = p[2 * j - 2], y0 = p[2 * j - 1], x1 = p[2 * j], y1 = p[2 * j + 1];
      var target = nibWidth(s, x1 - x0, y1 - y0);
      w += (target - w) * 0.45;
      ctx.lineWidth = w;
      ctx.beginPath();
      if (j >= 2) {
        var xm = (x0 + p[2 * j - 4]) / 2, ym = (y0 + p[2 * j - 3]) / 2;
        ctx.moveTo(xm, ym); ctx.quadraticCurveTo(x0, y0, (x0 + x1) / 2, (y0 + y1) / 2);
      } else { ctx.moveTo(x0, y0); ctx.lineTo((x0 + x1) / 2, (y0 + y1) / 2); }
      ctx.stroke();
    }
    s._w = w;
  }

  var stroke = null;
  pagesEl.addEventListener('pointerdown', function (e) {
    var pg = e.target.closest('.pg.live');
    if (!pg || busy) return;
    if (pg.dataset.i != null) { S.at = +pg.dataset.i; }
    if (pen === 'write' || !e.target.classList.contains('ink')) return;
    e.preventDefault();
    var cv = e.target, i = +pg.dataset.i, sd = side(i), r = cv.getBoundingClientRect(), u = PW / 100;
    try { cv.setPointerCapture(e.pointerId); } catch (err) { /* fine */ }
    undo.push({ i: i, k: JSON.stringify(sd.k) });
    if (undo.length > 60) undo.shift();
    var pt = function (ev) { return [Math.round((ev.clientX - r.left) / u * 10) / 10, Math.round((ev.clientY - r.top) / u * 10) / 10]; };
    if (pen === 'erase') {
      stroke = { erase: true, cv: cv, sd: sd, pt: pt, id: e.pointerId };
      eraseAt(stroke, pt(e));
      return;
    }
    var a = pt(e);
    var s = { c: INKS[S.ink][1], w: NIBS[S.nib][1], p: [a[0], a[1]] };
    sd.k.push(s);
    stroke = { s: s, cv: cv, ctx: cv.getContext('2d'), pt: pt, id: e.pointerId, sd: sd, i: i };
    stroke.ctx.setTransform(dpr * u, 0, 0, dpr * u, 0, 0);
  });
  pagesEl.addEventListener('pointermove', function (e) {
    if (!stroke || e.pointerId !== stroke.id) return;
    var evs = e.getCoalescedEvents ? e.getCoalescedEvents() : [e];
    if (!evs.length) evs = [e];
    if (stroke.erase) { evs.forEach(function (ev) { eraseAt(stroke, stroke.pt(ev)); }); return; }
    var s = stroke.s, before = s.p.length / 2;
    evs.forEach(function (ev) {
      var a = stroke.pt(ev), n = s.p.length;
      if (Math.abs(a[0] - s.p[n - 2]) + Math.abs(a[1] - s.p[n - 1]) < 0.25) return;
      s.p.push(a[0], a[1]);
    });
    drawStroke(stroke.ctx, s, before);
  });
  function endStroke(e) {
    if (!stroke || e.pointerId !== stroke.id) return;
    if (!stroke.erase) {
      var s = stroke.s; delete s._w;
      if (s.p.length === 2) drawAll(stroke.cv, stroke.sd.k);
      S.last = stroke.i;
    }
    stroke = null;
    save();
  }
  pagesEl.addEventListener('pointerup', endStroke);
  pagesEl.addEventListener('pointercancel', endStroke);
  function eraseAt(st, a) {
    var k = st.sd.k, r2 = 2.6 * 2.6, hit = false;
    for (var j = k.length - 1; j >= 0; j--) {
      var p = k[j].p;
      for (var q = 0; q < p.length; q += 2) {
        var dx = p[q] - a[0], dy = p[q + 1] - a[1];
        if (dx * dx + dy * dy < r2) { k.splice(j, 1); hit = true; break; }
      }
    }
    if (hit) drawAll(st.cv, k);
  }

  /* ---------- typing ---------- */
  pagesEl.addEventListener('input', function (e) {
    var t = e.target;
    if (!t.classList.contains('txt')) return;
    var i = +t.dataset.i, sd = side(i);
    sd.t = t.innerText.replace(/\n$/, '');
    S.last = i;
    save();
    keepCaretVisible();
  });
  document.addEventListener('selectionchange', function () { if (typing()) keepCaretVisible(); });
  /** The keyboard covers the bottom of the screen: slide the book up so the line being written stays in view. */
  function keepCaretVisible() {
    var vh = window.visualViewport ? window.visualViewport.height : window.innerHeight;
    if (!typing() || vh > fullH - 80) { stage.style.transform = ''; return; }
    var sel = window.getSelection();
    if (!sel.rangeCount) return;
    var r = sel.getRangeAt(0).getBoundingClientRect();
    if (!r || (!r.bottom && !r.top)) { var a = document.activeElement.getBoundingClientRect(); r = { bottom: a.top + 120 }; }
    var cur = parseFloat((stage.style.transform.match(/-?[\d.]+/) || [0])[0]) || 0;
    var bottom = r.bottom - cur;
    var shift = Math.max(0, bottom - (vh - 24));
    stage.style.transform = shift ? 'translateY(' + (-shift) + 'px)' : '';
  }

  /* ---------- the page curl ---------- */
  function polyCss(pts) { return pts.length < 3 ? 'polygon(0 0,0 0,0 0)' : 'polygon(' + pts.map(function (p) { return p.x.toFixed(1) + 'px ' + p.y.toFixed(1) + 'px'; }).join(',') + ')'; }
  function clipPoly(pts, f) {
    var out = [];
    for (var i = 0; i < pts.length; i++) {
      var a = pts[i], b = pts[(i + 1) % pts.length], fa = f(a), fb = f(b);
      if (fa <= 0) out.push(a);
      if ((fa < 0 && fb > 0) || (fa > 0 && fb < 0)) { var t = fa / (fa - fb); out.push({ x: a.x + (b.x - a.x) * t, y: a.y + (b.y - a.y) * t }); }
    }
    return out;
  }

  /**
   * One leaf turning over the spine, in the leaf's own frame: the spine is
   * x = 0, the page spans 0..W, and the grabbed point C on the outer edge is
   * pulled to P. The fold is the perpendicular bisector of C and P. On the
   * near side of the fold the page stays (cur); past it the page is folded
   * over (flap: the other side of the leaf, reflected across the fold), and
   * the page underneath shows where the leaf has lifted away.
   */
  function buildCurl(wrap, W, H, cy, cur, under, flapPage) {
    var D = Math.hypot(W, H);
    var underShadeBox = div('clip'), underShade = div('shade onunder'); underShadeBox.appendChild(underShade);
    var curBox = div('clip'); curBox.appendChild(cur);
    var curShadeBox = div('clip'), curShade = div('shade oncur'); curShadeBox.appendChild(curShade);
    var flapWrap = div('flapwrap'), flap = div('flap'), flapShade = div('shade onflap');
    flap.appendChild(flapPage); flap.appendChild(flapShade); flapWrap.appendChild(flap);
    var underBox = div('clip'); underBox.appendChild(under);
    wrap.append(underBox, underShadeBox, curBox, curShadeBox, flapWrap);
    // Shadow bands: long enough for the fold, no taller than their gradient.
    [underShade, curShade, flapShade].forEach(function (sh) { sh.style.width = 3 * D + 'px'; sh.style.height = '220px'; });
    var rect = [{ x: 0, y: 0 }, { x: W, y: 0 }, { x: W, y: H }, { x: 0, y: H }];
    var C = { x: W, y: cy }, E = { x: -W, y: cy };
    // Paper does not stretch: P stays as close to each spine corner as C was.
    var anchors = [[{ x: 0, y: 0 }, Math.hypot(W, cy)], [{ x: 0, y: H }, Math.hypot(W, H - cy)]];
    function place(el, M, ang) { el.style.transform = 'translate(' + M.x + 'px,' + M.y + 'px) rotate(' + ang + 'rad) translate(' + (-1.5 * D) + 'px,0)'; }
    var cs = { W: W, H: H, C: C, E: E, P: C, raf: 0, top: cy < H / 2 };
    cs.constrain = function (P) {
      P = { x: Math.max(-W, Math.min(W, P.x)), y: Math.max(-H * 0.15, Math.min(H * 1.15, P.y)) };
      anchors.forEach(function (a) {
        var dx = P.x - a[0].x, dy = P.y - a[0].y, d = Math.hypot(dx, dy), R = a[1];
        if (d > R) P = { x: a[0].x + dx * R / d, y: a[0].y + dy * R / d };
      });
      return P;
    };
    cs.setP = function (P) {
      cs.P = P;
      var v = { x: C.x - P.x, y: C.y - P.y }, len = Math.hypot(v.x, v.y);
      var none = 'polygon(0 0,0 0,0 0)';
      if (len < 0.5) { flap.style.clipPath = underShadeBox.style.clipPath = curShadeBox.style.clipPath = underBox.style.clipPath = none; curBox.style.clipPath = ''; return; }
      var M = { x: (C.x + P.x) / 2, y: (C.y + P.y) / 2 };
      var sideOf = function (p) { return (p.x - M.x) * v.x + (p.y - M.y) * v.y; };
      var keep = polyCss(clipPoly(rect, sideOf)), lifted = polyCss(clipPoly(rect, function (p) { return -sideOf(p); }));
      curBox.style.clipPath = curShadeBox.style.clipPath = keep;
      underBox.style.clipPath = underShadeBox.style.clipPath = lifted;
      flap.style.clipPath = lifted;
      var dx = -v.y / len, dy = v.x / len, a = dx * dx - dy * dy, b = 2 * dx * dy, d = dy * dy - dx * dx;
      flap.style.transform = 'matrix(' + a + ',' + b + ',' + b + ',' + d + ',' + (M.x - (a * M.x + b * M.y)) + ',' + (M.y - (b * M.x + d * M.y)) + ')';
      var ang = Math.atan2(dy, dx), toward = -Math.sin(ang) * v.x + Math.cos(ang) * v.y > 0;
      place(flapShade, M, toward ? ang : ang + Math.PI);
      place(underShade, M, toward ? ang : ang + Math.PI);
      place(curShade, M, toward ? ang + Math.PI : ang);
      // Shadows are strongest mid-turn and fade to nothing as the leaf lies flat.
      var tt = Math.min(1, Math.abs(P.x - C.x) / (2 * W)), o = Math.min(1, Math.sin(Math.PI * tt) * 1.6);
      underShade.style.opacity = curShade.style.opacity = flapShade.style.opacity = o.toFixed(3);
    };
    cs.setP(C);
    return cs;
  }
  function afterPaint(fn) { requestAnimationFrame(function () { requestAnimationFrame(fn); }); }
  function animateCurl(cs, from, to, dur, done) {
    cancelAnimationFrame(cs.raf);
    var t0 = performance.now(), lift = (Math.abs(to.x - from.x) / (2 * cs.W)) * cs.H * 0.2;
    function frame(now) {
      if (cs.dead) return;
      var t = Math.min(1, (now - t0) / dur), e = t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2, arc = Math.sin(Math.PI * e) * lift;
      cs.setP({ x: from.x + (to.x - from.x) * e, y: from.y + (to.y - from.y) * e + (cs.top ? arc : -arc) });
      if (t < 1) cs.raf = requestAnimationFrame(frame); else done();
    }
    cs.raf = requestAnimationFrame(frame);
  }

  /**
   * Sets up a turn from the current position to side `to` (dir +1 forward,
   * -1 back), grabbed at height cy on the outer edge. Returns the curl and
   * where it starts and ends.
   */
  function startTurn(dir, to, cy) {
    var W = PW, H = PH, layer = div('flip'), wrap = div('wrap');
    wrap.style.width = W + 'px'; wrap.style.height = H + 'px';
    var cur, under, flapPage, from = 'C';
    if (mode === 'spread') {
      var k = spreadOf(S.at), k2 = spreadOf(to);
      ensureSide(2 * k2);
      wrap.style.left = PW + 'px';
      if (dir > 0) {
        var stL = pageEl(leftRef(k), 'l', false); stL.style.left = '0px'; layer.appendChild(stL);
        cur = pageEl(rightRef(k), 'r', false);
        under = pageEl(rightRef(k2), 'r', false);
        flapPage = pageEl(leftRef(k2), 'l mir', false);
      } else {
        // Mirror the whole turn about the spine; pages inside are mirrored back.
        var stR = pageEl(rightRef(k), 'r', false); stR.style.left = PW + 'px'; layer.appendChild(stR);
        wrap.style.transform = 'scaleX(-1)'; wrap.style.transformOrigin = '0 50%';
        cur = pageEl(leftRef(k), 'l mir', false);
        under = pageEl(leftRef(k2), 'l mir', false);
        flapPage = pageEl(rightRef(k2), 'r', false);
      }
    } else {
      ensureSide(to);
      wrap.style.left = '0px';
      var back = pageEl({ blank: true }, 's mir', false);
      if (dir > 0) { cur = pageEl({ i: S.at }, 's', false); under = pageEl({ i: to }, 's', false); flapPage = back; }
      else { cur = pageEl({ i: to }, 's', false); under = pageEl({ i: S.at }, 's', false); flapPage = back; from = 'E'; }
    }
    [cur, under, flapPage].forEach(function (p) { p.style.left = '0px'; });
    layer.appendChild(wrap);
    pagesEl.appendChild(layer);
    // The real pages stay underneath: if the phone is late painting part of
    // the turn, the same paper shows through instead of the cover behind it.
    pagesEl.classList.add('turning');
    var cs = buildCurl(wrap, W, H, cy, cur, under, flapPage);
    var turn = { cs: cs, layer: layer, to: to, dir: dir, single: mode === 'single' };
    turn.start = from === 'C' ? cs.C : cs.E;
    turn.end = from === 'C' ? cs.E : cs.C;
    cs.setP(turn.start);
    return turn;
  }
  function finishTurn(turn) {
    turn.cs.dead = true; cancelAnimationFrame(turn.cs.raf);
    S.at = turn.to;
    // Lay the new pages down under the finished turn and lift the turn off
    // only once they have painted, so nothing blinks in between.
    var layer = turn.layer;
    render();
    pagesEl.appendChild(layer);
    requestAnimationFrame(function () { requestAnimationFrame(function () { layer.remove(); }); });
    save();
  }
  function cancelTurn(turn) {
    turn.cs.dead = true; cancelAnimationFrame(turn.cs.raf);
    turn.layer.remove();
    pagesEl.classList.remove('turning');
    pagesEl.querySelectorAll('.live').forEach(function (p) { p.style.visibility = ''; });
  }
  function targetFor(dir) {
    if (mode === 'spread') {
      var k = spreadOf(S.at);
      if (dir > 0) return 2 * (k + 1);
      return k - 1 <= 0 ? 0 : 2 * (k - 1) - 1;
    }
    return S.at + dir;
  }
  function atFront() { return mode === 'spread' ? spreadOf(S.at) === 0 : S.at === 0; }

  /** A whole turn, animated: a tap on a corner, or the arrow keys. */
  function turnPage(dir, cy, dur, after) {
    if (busy || !open) return;
    blurText();
    if (dir < 0 && atFront()) { closeBook(); return; }
    busy = true;
    var turn = startTurn(dir, targetFor(dir), cy == null ? PH : cy);
    pageSound();
    // Let the pages under the turn paint before anything moves over them.
    afterPaint(function () { animateCurl(turn.cs, turn.start, turn.end, dur || 760, function () { finishTurn(turn); busy = false; if (after) after(); }); });
  }

  /** Corners and edges: drag to turn by hand, or tap. */
  function wireTurn(btn) {
    var st = null;
    btn.addEventListener('pointerdown', function (e) {
      if (busy || !open) return;
      e.preventDefault(); e.stopPropagation();
      st = { x: e.clientX, y: e.clientY, id: e.pointerId, turn: null, lastX: e.clientX, lastT: e.timeStamp, vx: 0 };
      try { btn.setPointerCapture(e.pointerId); } catch (err) { /* fine */ }
    });
    btn.addEventListener('pointermove', function (e) {
      if (!st || e.pointerId !== st.id) return;
      var dir = +btn.dataset.dir, r = pagesEl.getBoundingClientRect();
      if (!st.turn) {
        if (Math.hypot(e.clientX - st.x, e.clientY - st.y) < 8) return;
        if (dir < 0 && atFront()) return; // closing the cover is a tap
        blurText();
        var cy = btn.dataset.cy === 'finger' ? Math.max(0, Math.min(PH, st.y - r.top)) : (+btn.dataset.cy ? PH : 0);
        busy = true;
        st.turn = startTurn(dir, targetFor(dir), cy);
      }
      var cs = st.turn.cs, y = e.clientY - r.top, x;
      if (mode === 'spread') { var spine = r.left + PW; x = dir > 0 ? e.clientX - spine : spine - e.clientX; }
      else x = dir > 0 ? e.clientX - r.left : 2 * (e.clientX - r.left) - PW;
      cs.setP(cs.constrain({ x: x, y: y }));
      st.vx = (e.clientX - st.lastX) / Math.max(1, e.timeStamp - st.lastT); st.lastX = e.clientX; st.lastT = e.timeStamp;
    });
    function up(e) {
      if (!st || e.pointerId !== st.id) return;
      var s = st; st = null;
      var dir = +btn.dataset.dir;
      if (!s.turn) {
        if (e.type === 'pointercancel') return;
        turnPage(dir, btn.dataset.cy === 'finger' ? null : (+btn.dataset.cy ? PH : 0));
        return;
      }
      var turn = s.turn, cs = turn.cs;
      var progress = Math.abs(cs.P.x - turn.start.x) / (2 * PW);
      var moving = e.timeStamp - s.lastT < 90;
      var flick = moving && progress > 0.06 && (turn.single && dir < 0 ? s.vx > 0.4 : (dir > 0 ? s.vx < -0.4 : s.vx > 0.4));
      if (e.type !== 'pointercancel' && (progress > 0.3 || flick)) {
        pageSound();
        animateCurl(cs, cs.P, turn.end, 420, function () { finishTurn(turn); busy = false; });
      } else {
        animateCurl(cs, cs.P, turn.start, 260, function () { cancelTurn(turn); busy = false; });
      }
    }
    btn.addEventListener('pointerup', up);
    btn.addEventListener('pointercancel', up);
  }
  function blurText() { if (typing()) document.activeElement.blur(); stage.style.transform = ''; }

  /* ---------- the cover ---------- */
  function coverEl() {
    var c = div('cover');
    c.style.width = PW + 'px'; c.style.height = PH + 'px';
    c.style.left = (mode === 'spread' ? PW : 0) + 'px';
    var f = div('face front');
    f.innerHTML = '<div class="bk-mat"></div><div class="bk-spine"></div><div class="bk-tool"></div>' +
      '<div class="bk-title"><div class="t bk-gilt"></div>' + SNOW + '<div class="s bk-gilt"></div></div>' +
      '<div class="bk-corner tr"></div><div class="bk-corner br"></div><div class="bk-strap"><i></i></div><div class="bk-light"></div>';
    f.querySelector('.t').textContent = S.title;
    f.querySelector('.s').textContent = S.sub;
    var ins = div('face inside');
    ins.appendChild(pageEl({ ep: true }, 'l', false));
    c.append(f, ins);
    c.setAttribute('role', 'button');
    c.setAttribute('aria-label', 'Open ' + S.title);
    c.tabIndex = 0;
    return c;
  }
  function renderClosed() {
    pagesEl.style.perspective = (PW * 5) + 'px';
    var edges = div('bk-edges');
    var c = coverEl();
    var sh = div('cover-shadow');
    sh.style.left = c.style.left; sh.style.width = PW + 'px'; sh.style.height = PH + 'px'; sh.style.top = '0';
    edges.style.left = (parseFloat(c.style.left) + PW - 1) + 'px'; edges.style.position = 'absolute'; edges.style.top = (PH * 0.012) + 'px'; edges.style.bottom = (PH * 0.012) + 'px'; edges.style.right = 'auto';
    pagesEl.append(sh, edges, c);
    wireCover(c);
    if (mode === 'single') hint('Tap the cover to open, or unfold the phone.', 0);
  }
  function wireCover(c) {
    var st = null;
    c.addEventListener('pointerdown', function (e) {
      if (busy) return;
      e.preventDefault();
      st = { x: e.clientX, id: e.pointerId, moved: false, a: 0 };
      try { c.setPointerCapture(e.pointerId); } catch (err) { /* fine */ }
    });
    c.addEventListener('pointermove', function (e) {
      if (!st || e.pointerId !== st.id) return;
      var dx = st.x - e.clientX;
      if (!st.moved && Math.abs(dx) < 8) return;
      st.moved = true;
      st.a = -Math.max(0, Math.min(178, dx / PW * 180));
      c.style.transition = 'none';
      c.style.transform = 'rotateY(' + st.a + 'deg)';
    });
    function up(e) {
      if (!st || e.pointerId !== st.id) return;
      var s = st; st = null;
      if (!s.moved || s.a < -55) openBook(s.a);
      else { c.style.transition = 'transform .3s ease'; c.style.transform = 'rotateY(0deg)'; }
    }
    c.addEventListener('pointerup', up);
    c.addEventListener('pointercancel', up);
    c.addEventListener('keydown', function (e) { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); openBook(0); } });
  }

  /**
   * Opens the cover. Unfolded, the book then riffles through to the latest
   * page written on, the way a thumb runs through the pages.
   */
  function openBook(fromAngle) {
    if (busy) return;
    busy = true;
    hint('');
    var target = S.last;
    open = true;
    if (mode === 'spread') S.at = 0; else S.at = target;
    render();
    pagesEl.style.perspective = (PW * 5) + 'px';
    var left = pagesEl.querySelector('.pg.l');
    if (left) left.style.visibility = 'hidden';
    desk.classList.add('cover-moving');
    var c = coverEl();
    c.style.transform = 'rotateY(' + (fromAngle || 0) + 'deg)';
    pagesEl.appendChild(c);
    void c.offsetWidth;
    var dur = Math.round(700 * (1 - Math.abs(fromAngle || 0) / 180)) + 150;
    c.style.transition = 'transform ' + dur + 'ms cubic-bezier(.35,.1,.3,1)';
    c.style.transform = 'rotateY(-180deg)';
    if (mode === 'single') c.style.opacity = '1';
    var done = false;
    var finish = function () {
      if (done) return; done = true;
      c.remove();
      if (left) left.style.visibility = '';
      desk.classList.remove('cover-moving');
      busy = false;
      if (mode === 'spread' && spreadOf(target) > 0) riffleTo(target);
    };
    c.addEventListener('transitionend', finish);
    setTimeout(finish, dur + 120);
  }

  function closeBook() {
    if (busy || !open) return;
    blurText();
    busy = true;
    flush();
    if (mode === 'single') { open = false; busy = false; render(); return; }
    pagesEl.style.perspective = (PW * 5) + 'px';
    var c = coverEl();
    c.style.transform = 'rotateY(-180deg)';
    pagesEl.appendChild(c);
    var left = pagesEl.querySelector('.pg.l'); if (left) left.style.visibility = 'hidden';
    desk.classList.add('cover-moving');
    void c.offsetWidth;
    c.style.transition = 'transform 700ms cubic-bezier(.35,.1,.3,1)';
    c.style.transform = 'rotateY(0deg)';
    var done = false;
    var finish = function () { if (done) return; done = true; open = false; busy = false; desk.classList.remove('cover-moving'); render(); };
    c.addEventListener('transitionend', finish);
    setTimeout(finish, 820);
  }

  /** Quick turns through a few spreads on the way to `target`. */
  function riffleTo(target) {
    var k0 = spreadOf(S.at), k1 = spreadOf(target);
    if (k1 <= k0) return;
    var n = k1 - k0, steps = Math.min(n, 7), stops = [];
    for (var s = 1; s <= steps; s++) stops.push(k0 + Math.round(n * s / steps));
    var dur = Math.max(170, 340 - steps * 22);
    busy = true;
    (function next(idx) {
      if (idx >= stops.length) { S.at = target; busy = false; render(); save(); return; }
      var to = idx === stops.length - 1 ? target : 2 * stops[idx];
      var turn = startTurn(1, to, PH * (0.82 + Math.random() * 0.18));
      pageSound(0.25);
      afterPaint(function () { animateCurl(turn.cs, turn.start, turn.end, dur, function () { finishTurn(turn); next(idx + 1); }); });
    })(0);
  }

  /* ---------- fold and unfold ---------- */
  function relayout(first) {
    var m = measure();
    var changed = m !== mode;
    var prev = mode;
    mode = m;
    root.className = root.className.replace(/\b(spread|single)\b/g, '').trim() + ' ' + m;
    desk.classList.toggle('spread', m === 'spread'); desk.classList.toggle('single', m === 'single');
    applyHand();
    bakePaper();
    if (!changed && !first) { if (!busy) render(); return; }
    busy = false;
    if (m === 'single') {
      // Folded shut: the cover screen shows the closed book.
      if (prev === 'spread' || first) { open = false; }
      render();
    } else {
      // Unfolded: open to the latest page, riffling there.
      var wasOpen = open && prev === 'single';
      render();
      if (!wasOpen) { open = false; render(); setTimeout(function () { if (!open && mode === 'spread') openBook(0); }, first ? 450 : 250); }
    }
  }
  var rt = 0;
  window.addEventListener('resize', function () {
    if (window.innerWidth === lastW && typing()) { keepCaretVisible(); return; }
    clearTimeout(rt); rt = setTimeout(function () { relayout(false); }, 60);
  });
  if (window.visualViewport) window.visualViewport.addEventListener('resize', function () { if (typing()) keepCaretVisible(); else stage.style.transform = ''; });

  /* ---------- toolbar ---------- */
  function renderBar() {
    document.querySelectorAll('.mode').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.mode === pen)); });
    $('.pots').innerHTML = INKS.map(function (k, i) { return '<button class="pot" style="--c:' + k[1] + '" data-ink="' + i + '" aria-label="' + k[0] + ' ink" aria-pressed="' + (S.ink === i) + '"></button>'; }).join('');
    $('.nibs').innerHTML = NIBS.map(function (n, i) { var d = Math.round(4 + n[1] * 6); return '<button class="nib" data-nib="' + i + '" aria-label="' + n[0] + '" aria-pressed="' + (S.nib === i) + '"><i style="width:' + d + 'px;height:' + d + 'px"></i></button>'; }).join('');
  }
  $('#bar').addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b) return;
    if (b.dataset.mode) { pen = b.dataset.mode; if (pen !== 'write') blurText(); root.classList.toggle('inking', pen !== 'write'); renderBar(); return; }
    if (b.dataset.ink != null) {
      // on the cover screen only the current pot shows: tapping it moves to the next ink
      if (mode === 'single' && +b.dataset.ink === S.ink && pen === 'ink') S.ink = (S.ink + 1) % INKS.length; else S.ink = +b.dataset.ink; if (pen === 'write' || pen === 'erase') pen = 'ink'; root.classList.add('inking'); blurText(); renderBar(); save(); return; }
    if (b.dataset.nib != null) { S.nib = +b.dataset.nib; if (pen !== 'ink') pen = 'ink'; root.classList.add('inking'); blurText(); renderBar(); save(); return; }
    switch (b.dataset.act) {
      case 'close': closeBook(); break;
      case 'undo': doUndo(); break;
      case 'map': if (open) { blurText(); openMapper(mapPage()); } break;
      case 'scan': startScan(); break;
      case 'menu': openMenu(); break;
    }
  });
  function doUndo() {
    var u = undo.pop(); if (!u) { hint('Nothing to undo.', 1400); return; }
    var sd = side(u.i); if (!sd) return;
    sd.k = JSON.parse(u.k);
    if (spreadOf(u.i) !== spreadOf(S.at) && mode === 'spread') S.at = u.i;
    render(); save();
  }
  document.addEventListener('keydown', function (e) {
    if (typing() || $('#menu').hidden === false || $('#mapper').hidden === false) return;
    if (e.key === 'ArrowRight' || e.key === 'PageDown') turnPage(1);
    else if (e.key === 'ArrowLeft' || e.key === 'PageUp') turnPage(-1);
  });

  /* ---------- settings ---------- */
  function openMenu() {
    blurText();
    var m = $('#menu');
    $('#hands').innerHTML = Object.keys(HANDS).map(function (k) {
      var h = HANDS[k];
      return '<button class="hand" data-hand="' + k + '" aria-pressed="' + (S.hand === k) + '"><b>' + h.l + '</b><span style="font-family:' + h.f + ';font-size:' + Math.round(h.s * 5) + 'px">Phandalin, the north road</span></button>';
    }).join('');
    $('#swatches').innerHTML = COVERS.map(function (c) { return '<button class="swatch" style="--c:' + c + '" data-cover="' + c + '" aria-label="Leather ' + c + '" aria-pressed="' + (S.cover === c) + '"></button>'; }).join('');
    $('#ctitle').value = S.title; $('#csub').value = S.sub;
    $('#soundbtn').textContent = S.sound ? 'Page sounds: on' : 'Page sounds: off';
    var sd = open ? side(S.at) : null;
    $('#maprow').innerHTML = !open ? '<p class="fine" style="margin:0">Open the book to put a map on a page.</p>' :
      '<button class="tb wide" data-act="map">' + (sd && sd.m ? 'Edit the map on page ' : 'Draw a map on page ') + (S.at + 1) + '</button>' +
      (sd && sd.m ? '<button class="tb wide" data-act="unmap">Take the map off page ' + (S.at + 1) + '</button>' : '') +
      '<button class="tb wide" data-act="scan">Scan a note onto page ' + (S.at + 1) + '</button>' +
      (sd && sd.p ? '<button class="tb wide" data-act="unscan">Take the scan off page ' + (S.at + 1) + '</button>' : '');
    $('#find').value = lastFind; showResults();
    m.hidden = false;
  }
  $('#menu').addEventListener('click', function (e) {
    if (e.target.id === 'menu') { $('#menu').hidden = true; return; }
    var b = e.target.closest('button'); if (!b) return;
    if (b.dataset.hand) { S.hand = b.dataset.hand; applyHand(); save(); render(); openMenu(); return; }
    if (b.dataset.cover) { S.cover = b.dataset.cover; applyHand(); save(); render(); openMenu(); return; }
    switch (b.dataset.act) {
      case 'menuclose': $('#menu').hidden = true; break;
      case 'sound': S.sound = !S.sound; save(); openMenu(); break;
      case 'map': $('#menu').hidden = true; openMapper(S.at); break;
      case 'unmap': var sd = side(S.at); if (sd) { sd.m = null; save(); render(); } $('#menu').hidden = true; break;
      case 'scan': $('#menu').hidden = true; startScan(); break;
      case 'unscan': var sp = side(S.at); if (sp) { sp.p = null; sp.pt = ''; save(); render(); } $('#menu').hidden = true; break;
      case 'goto': $('#menu').hidden = true; goTo(+b.dataset.i); break;
    }
  });

  /* ---------- find ---------- */
  var lastFind = '';
  function fold(s) { return (s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, ''); }
  function esc(s) { return String(s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function snippet(text, q) {
    var f = fold(text), at = f.indexOf(q);
    if (at < 0) return null;
    var a = Math.max(0, at - 40), b = Math.min(text.length, at + q.length + 60);
    return (a > 0 ? '…' : '') + esc(text.slice(a, at)) + '<mark>' + esc(text.slice(at, at + q.length)) + '</mark>' + esc(text.slice(at + q.length, b)) + (b < text.length ? '…' : '');
  }
  function showResults() {
    var q = fold(lastFind.trim()), out = [];
    if (q.length >= 2) {
      for (var i = 0; i < S.leaves.length * 2; i++) {
        var sd = side(i); if (!sd) continue;
        var a = snippet(sd.t.replace(/\s+/g, ' '), q), b = sd.pt ? snippet(sd.pt.replace(/\s+/g, ' '), q) : null;
        if (a) out.push('<button class="result" data-act="goto" data-i="' + i + '"><b>p. ' + (i + 1) + '</b>' + a + '</button>');
        if (b) out.push('<button class="result" data-act="goto" data-i="' + i + '"><b>p. ' + (i + 1) + '</b>' + b + '<small>in the scanned note</small></button>');
        if (out.length > 40) break;
      }
      if (!out.length) out.push('<p class="fine" style="margin:4px 0">Not found in the notebook.</p>');
    }
    $('#results').innerHTML = out.join('');
  }
  $('#find').addEventListener('input', function (e) { lastFind = e.target.value; showResults(); });
  /** Opens the book at page i, turning there if it is close by. */
  function goTo(i) {
    ensureSide(i);
    if (!open) { S.last = i; openBook(0); return; }
    var near = mode === 'spread' ? Math.abs(spreadOf(i) - spreadOf(S.at)) === 1 : Math.abs(i - S.at) === 1;
    if (near) { turnPage(i > S.at ? 1 : -1, null, null); setTimeout(function () { S.at = i; save(); }, 900); return; }
    S.at = i; render(); save();
  }

  /* ---------- scanning handwritten notes ---------- */
  // The photo goes on the page as a scrap. On the phone, the Android shell also
  // reads the words with on-device text recognition (ML Kit) and hands them to
  // notebookOcr; they are kept with the page, unseen, so Find can search them.
  var scanFor = -1, scanId = null, ocrEarly = null;
  function startScan() {
    if (!open) { hint('Open the book first.', 1600); return; }
    blurText();
    scanFor = S.at; scanId = null; ocrEarly = null;
    var inp = $('#scanin'); inp.value = ''; inp.click();
  }
  $('#scanin').addEventListener('change', function (e) {
    var f = e.target.files && e.target.files[0];
    if (!f || scanFor < 0) return;
    var i = scanFor;
    hint('Laying the note into the book…');
    shrink(f, 1800).then(function (blob) {
      var sd = side(i), id = uid();
      return mapPut(id, { blob: blob, kind: 'scan' }).then(function () {
        if (sd.p && mapURL[sd.p]) { URL.revokeObjectURL(mapURL[sd.p]); }
        mapURL[id] = URL.createObjectURL(blob);
        sd.p = id; sd.pt = ''; scanId = id; S.last = i;
        if (ocrEarly != null) applyOcr(ocrEarly);
        save(); render();
        if (!window.NotebookAndroid && ocrEarly == null) hint('Note added. (Reading the words only works in the phone app.)', 2600);
      });
    }).catch(function () { hint('Could not read that picture.', 2000); });
  });
  window.notebookOcr = function (text) {
    if (scanFor < 0) return;
    if (!scanId) { ocrEarly = text || ''; return; }
    applyOcr(text || '');
    save();
  };
  function applyOcr(text) {
    var sd = side(scanFor); if (!sd || sd.p !== scanId) return;
    sd.pt = (text || '').trim();
    var n = sd.pt ? sd.pt.split(/\s+/).length : 0;
    hint(n ? 'Note added. ' + n + ' words read; Find can search them.' : 'Note added. No words could be read from it.', 2600);
  }
  /** Downscale a photo so the notebook stays small. */
  function shrink(file, max) {
    return new Promise(function (res, rej) {
      var img = new Image(), url = URL.createObjectURL(file);
      img.onload = function () {
        var k = Math.min(1, max / Math.max(img.width, img.height)), c = document.createElement('canvas');
        c.width = Math.round(img.width * k); c.height = Math.round(img.height * k);
        c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
        URL.revokeObjectURL(url);
        c.toBlob(function (b) { b ? res(b) : rej(new Error('encode')); }, 'image/jpeg', 0.85);
      };
      img.onerror = function () { URL.revokeObjectURL(url); rej(new Error('decode')); };
      img.src = url;
    });
  }
  $('#ctitle').addEventListener('input', function (e) { S.title = e.target.value; save(); if (!open) render(); });
  $('#csub').addEventListener('input', function (e) { S.sub = e.target.value; save(); if (!open) render(); });

  /* ---------- maps: the DnD-tools map editor in a frame ---------- */
  var dbp = null;
  function idb() {
    if (!dbp) dbp = new Promise(function (res, rej) {
      var r = indexedDB.open('notebook', 1);
      r.onupgradeneeded = function () { r.result.createObjectStore('maps'); };
      r.onsuccess = function () { res(r.result); };
      r.onerror = function () { rej(r.error); };
    });
    return dbp;
  }
  function mapGet(id) { return idb().then(function (db) { return new Promise(function (res) { var q = db.transaction('maps').objectStore('maps').get(id); q.onsuccess = function () { res(q.result || null); }; q.onerror = function () { res(null); }; }); }); }
  function mapPut(id, v) { return idb().then(function (db) { return new Promise(function (res, rej) { var tx = db.transaction('maps', 'readwrite'); tx.objectStore('maps').put(v, id); tx.oncomplete = res; tx.onerror = function () { rej(tx.error); }; }); }); }
  var loading = {};
  function loadMap(id) {
    if (loading[id]) return; loading[id] = true;
    mapGet(id).then(function (v) {
      loading[id] = false;
      if (!v || !v.blob) return;
      mapURL[id] = URL.createObjectURL(v.blob);
      document.querySelectorAll('img[data-mid="' + id + '"]').forEach(function (im) { im.src = mapURL[id]; });
    });
  }
  var mapFor = -1, mapWait = {};
  /** The page the Map button works on: a page on the open spread that already has a map, else the page last touched. */
  function mapPage() {
    if (mode !== 'spread') return S.at;
    var k = spreadOf(S.at), cands = [2 * k - 1, 2 * k].filter(function (i) { return i >= 0 && side(i) && side(i).m; });
    if (cands.indexOf(S.at) >= 0 || !cands.length) return S.at;
    return cands[0];
  }
  function openMapper(i) {
    mapFor = i;
    var sd = side(i), rm = $('#mapremove');
    rm.hidden = !(sd && sd.m); rm.textContent = 'Take it off the page'; rm.dataset.armed = '';
    $('#mapnote').textContent = 'Opening the editor…';
    $('#mapper').hidden = false;
    $('#mapframe').src = 'map-editor.html?embed=1';
  }
  function closeMapper() { $('#mapper').hidden = true; $('#mapframe').src = 'about:blank'; mapFor = -1; }
  window.addEventListener('message', function (e) {
    var fr = $('#mapframe');
    if (e.source !== fr.contentWindow || !e.data || typeof e.data.type !== 'string') return;
    var d = e.data;
    if (d.type === 'map-editor:ready') {
      var sd = side(mapFor);
      var send = function (doc) { fr.contentWindow.postMessage({ type: 'map-editor:load', doc: doc || null }, location.origin); $('#mapnote').textContent = ''; };
      if (sd && sd.m) mapGet(sd.m).then(function (v) { send(v && v.doc); }); else send(null);
    } else if (d.type === 'map-editor:dirty') {
      $('#mapnote').textContent = 'Not on the page yet';
    } else if (d.type === 'map-editor:saved' && mapWait[d.id]) {
      mapWait[d.id](d); delete mapWait[d.id];
    }
  });
  function saveMap() {
    var fr = $('#mapframe'), i = mapFor; if (i < 0) return;
    var id = uid();
    $('#mapnote').textContent = 'Inking it onto the page…';
    mapWait[id] = function (d) {
      var sd = side(i), mid = (sd.m || uid());
      mapPut(mid, { doc: d.doc, blob: d.blob }).then(function () {
        if (mapURL[mid]) URL.revokeObjectURL(mapURL[mid]);
        mapURL[mid] = URL.createObjectURL(d.blob);
        sd.m = mid; S.last = i; S.at = i;
        save(); closeMapper(); render();
      }).catch(function () { $('#mapnote').textContent = 'Could not store the map.'; });
    };
    fr.contentWindow.postMessage({ type: 'map-editor:save', id: id }, location.origin);
  }
  $('#mapper').addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b) return;
    if (b.dataset.act === 'mapsave') saveMap();
    if (b.dataset.act === 'mapclose') closeMapper();
    if (b.dataset.act === 'mapremove') {
      // two taps, so a stray touch doesn't throw the map away
      if (!b.dataset.armed) { b.dataset.armed = '1'; b.textContent = 'Tap again to remove it'; return; }
      var sd = side(mapFor);
      if (sd) { sd.m = null; save(); }
      closeMapper(); render();
    }
  });

  /* ---------- Android back button ---------- */
  window.notebookBack = function () {
    if (!$('#mapper').hidden) { closeMapper(); return true; }
    if (!$('#menu').hidden) { $('#menu').hidden = true; return true; }
    if (open) { closeBook(); return true; }
    return false;
  };
  document.addEventListener('visibilitychange', function () { if (document.hidden) flush(); });

  /* ---------- start ---------- */
  renderBar();
  (document.fonts && document.fonts.ready ? document.fonts.ready : Promise.resolve()).then(function () { relayout(true); });
  window.__nb = { S: S, turnPage: turnPage, openBook: openBook, closeBook: closeBook, riffleTo: riffleTo, state: function () { return { mode: mode, open: open, busy: busy, at: S.at, PW: PW, PH: PH }; } };
})();
