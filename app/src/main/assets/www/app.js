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
  function blankSide() { return { t: '', k: [], sc: [] }; }
  function blankLeaf() { return { id: uid(), f: blankSide(), b: blankSide() }; }
  function emptySide(s) { return !s.t.trim() && !s.k.length && !(s.sc && s.sc.length) && !s.d; }
  function emptyLeaf(l) { return emptySide(l.f) && emptySide(l.b); }

  var S = load();
  function load() {
    var d = null;
    try { d = JSON.parse(localStorage.getItem(KEY) || 'null'); } catch (e) { d = null; }
    if (!d || !Array.isArray(d.leaves)) {
      d = { v: 1, title: 'Field Journal', sub: 'of the Winter Walker', owner: 'Boryn Hornraven', cover: '#5a2a1a', hand: 'cedarville', ink: 0, nib: 1, sound: true, at: 0, last: 0, leaves: [blankLeaf(), blankLeaf()] };
    }
    // Older notebooks kept one map (m) and one scan (p) per page: now any
    // number of scraps (sc), each with its own place, size and tilt.
    d.leaves.forEach(function (l) {
      [l.f, l.b].forEach(function (s) {
        if (typeof s.t !== 'string') s.t = '';
        if (!Array.isArray(s.k)) s.k = [];
        if (!Array.isArray(s.sc)) s.sc = [];
        if (s.m) { s.sc.push({ id: s.m, kind: 'map' }); }
        if (s.p) { s.sc.push({ id: s.p, kind: 'scan', text: s.pt || '' }); }
        delete s.m; delete s.p; delete s.pt;
      });
    });
    if (!d.rib || typeof d.rib !== 'object') d.rib = {};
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

  /** Content changed (not just where the book is open): counts for the backup reminder. */
  function edited() { S.edit = Date.now(); }
  function clamp(v, a, b) { return Math.max(a, Math.min(b, v)); }
  function side(i) { var l = S.leaves[i >> 1]; return l ? (i & 1 ? l.b : l.f) : null; }
  function ensureSide(i) { while (S.leaves.length * 2 <= i) S.leaves.push(blankLeaf()); }
  function spreadOf(i) { return (i + 1) >> 1; }
  function leftRef(k) { return k === 0 ? { ep: true } : { i: 2 * k - 1 }; }
  function rightRef(k) { return { i: 2 * k }; }

  /* ---------- view state ---------- */
  var mode = '';          // 'spread' (unfolded) or 'single' (cover screen)
  var open = false;
  var pen = 'write';      // write | ink | stamp | erase | arrange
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

  /* ---------- scraps ---------- */
  /** Where a scrap sits, in page units (x, y: centre; w: width; r: tilt in degrees). */
  function scrapPos(s, j, n) {
    var hu = PH / (PW / 100);
    return {
      x: s.x != null ? s.x : 50,
      y: s.y != null ? s.y : hu * (j + 1) / (n + 1),
      w: s.w || (n > 1 ? 62 : 80),
      r: s.r != null ? s.r : (seeded(s.id)() - 0.5) * 5,
    };
  }
  function placeScrap(sw, p) {
    sw.style.left = 'calc(var(--u) * ' + p.x + ')';
    sw.style.top = 'calc(var(--u) * ' + p.y + ')';
    sw.style.width = 'calc(var(--u) * ' + p.w + ')';
    sw.style.transform = 'translate(-50%, -50%) rotate(' + (+p.r).toFixed(2) + 'deg)';
  }
  function scrapEl(s, j, n) {
    var sw = div('scrapw ' + (s.kind === 'scan' ? 'scan' : 'map')), sc = div('scrap'), img = document.createElement('img');
    sw.dataset.sid = s.id;
    placeScrap(sw, scrapPos(s, j, n));
    img.alt = s.kind === 'scan' ? 'Scanned note' : 'Map'; img.dataset.mid = s.id; img.draggable = false;
    if (mapURL[s.id]) img.src = mapURL[s.id]; else loadMap(s.id);
    var rnd = seeded(s.id); rnd(); // the first number is the default tilt
    sc.style.clipPath = tornEdge(rnd);
    sc.appendChild(img); sw.appendChild(sc);
    var grip = div('grip'); grip.setAttribute('aria-hidden', 'true'); sw.appendChild(grip);
    return sw;
  }
  function scrapOf(i, id) { var sd = side(i); return sd ? sd.sc.filter(function (q) { return q.id === id; })[0] || null : null; }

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
      // the contents, written on a sheet pasted inside the cover
      var toc = contentsHtml('trow');
      if (toc) { var tc = div('toc'); tc.innerHTML = '<h3>Contents</h3>' + toc; el.appendChild(tc); el.classList.add('hastoc'); }
      return el;
    }
    if (!ref.blank) {
      var sd = side(ref.i);
      el.dataset.i = ref.i;
      if (sd.d) { el.classList.add('hassess'); el.appendChild(sessionEl(sd.d)); }
      if (sd.sc.length) {
        // Maps and scanned notes lie in the book as torn scraps.
        el.classList.add('hasmap');
        var box = div('scraps');
        sd.sc.forEach(function (s, j) { box.appendChild(scrapEl(s, j, sd.sc.length)); });
        el.appendChild(box);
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
    penClass();
    if (!open) { renderClosed(); renderTray(); return; }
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
      addMarks(k);
    } else {
      ensureSide(S.at);
      var P = pageEl({ i: S.at }, 's live', true);
      P.style.left = '0px';
      pagesEl.appendChild(P);
      addEars(true, true);
      addMarks(null);
    }
    renderTray();
  }

  function penClass() {
    root.classList.toggle('inking', pen === 'ink' || pen === 'erase' || pen === 'stamp');
    root.classList.toggle('arranging', pen === 'arrange');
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
    var cv = e.target, i = +pg.dataset.i, sd = side(i), r = cv.getBoundingClientRect(), u = r.width / 100;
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
    stroke.ctx.setTransform(dpr * PW / 100, 0, 0, dpr * PW / 100, 0, 0);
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
      S.last = stroke.i; edited();
    }
    stroke = null;
    save();
  }
  pagesEl.addEventListener('pointerup', endStroke);
  pagesEl.addEventListener('pointercancel', endStroke);
  function eraseAt(st, a) {
    var k = st.sd.k, r2 = 2.6 * 2.6, hit = false, groups = {};
    for (var j = k.length - 1; j >= 0; j--) {
      var p = k[j].p;
      for (var q = 0; q < p.length; q += 2) {
        var dx = p[q] - a[0], dy = p[q + 1] - a[1];
        if (dx * dx + dy * dy < r2) { if (k[j].g) groups[k[j].g] = 1; k.splice(j, 1); hit = true; break; }
      }
    }
    // a stamp is erased as a whole
    if (Object.keys(groups).length) { for (var z = k.length - 1; z >= 0; z--) if (groups[k[z].g]) k.splice(z, 1); }
    if (hit) { drawAll(st.cv, k); edited(); }
  }

  /* ---------- typing ---------- */
  pagesEl.addEventListener('input', function (e) {
    var t = e.target;
    if (!t.classList.contains('txt')) return;
    var i = +t.dataset.i, sd = side(i);
    sd.t = t.innerText.replace(/\n$/, '');
    S.last = i; edited();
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
      if (zoom.z !== 1) { resetZoom(); return; }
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
    if (mode === 'single') { open = false; busy = false; render(); backupNudge(); return; }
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
    var finish = function () { if (done) return; done = true; open = false; busy = false; desk.classList.remove('cover-moving'); render(); backupNudge(); };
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
    if (changed) resetZoom();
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
  var PEN_HINTS = { write: 'Write: type on the page.', ink: 'Ink: draw on the page.', stamp: 'Stamp: pick a stamp, then tap the page.', erase: 'Erase: rub out ink.', arrange: 'Arrange: drag maps and notes, pinch or use the knob to turn and size them, tap one to look closer.' };
  function setPen(p) {
    pen = p;
    if (pen !== 'write') blurText();
    penClass(); renderBar(); renderTray();
    hint(PEN_HINTS[p], 2200);
  }
  function renderBar() {
    document.querySelectorAll('.mode').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.mode === pen)); });
    $('.pots').innerHTML = INKS.map(function (k, i) { return '<button class="pot" style="--c:' + k[1] + '" data-ink="' + i + '" aria-label="' + k[0] + ' ink" aria-pressed="' + (S.ink === i) + '"></button>'; }).join('');
    $('.nibs').innerHTML = NIBS.map(function (n, i) { var d = Math.round(4 + n[1] * 6); return '<button class="nib" data-nib="' + i + '" aria-label="' + n[0] + '" aria-pressed="' + (S.nib === i) + '"><i style="width:' + d + 'px;height:' + d + 'px"></i></button>'; }).join('');
  }
  $('#bar').addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b) return;
    if (b.dataset.mode) { setPen(b.dataset.mode); return; }
    if (b.dataset.ink != null) {
      // on the cover screen only the current pot shows: tapping it moves to the next ink
      if (mode === 'single' && +b.dataset.ink === S.ink && (pen === 'ink' || pen === 'stamp')) S.ink = (S.ink + 1) % INKS.length; else S.ink = +b.dataset.ink;
      if (pen !== 'ink' && pen !== 'stamp') setPen('ink'); else renderBar();
      save(); return;
    }
    if (b.dataset.nib != null) { S.nib = +b.dataset.nib; if (pen !== 'ink' && pen !== 'stamp') setPen('ink'); else renderBar(); save(); return; }
    switch (b.dataset.act) {
      case 'close': closeBook(); break;
      case 'undo': doUndo(); break;
      case 'add': toggleAdd(b); break;
      case 'menu': openMenu(); break;
    }
  });
  function doUndo() {
    var u = undo.pop(); if (!u) { hint('Nothing to undo.', 1400); return; }
    var sd = side(u.i); if (!sd) return;
    sd.k = JSON.parse(u.k);
    if (spreadOf(u.i) !== spreadOf(S.at) && mode === 'spread') S.at = u.i;
    edited(); render(); save();
  }
  document.addEventListener('keydown', function (e) {
    if (typing() || !$('#menu').hidden || !$('#mapper').hidden || !$('#viewer').hidden) return;
    if (e.key === 'ArrowRight' || e.key === 'PageDown') turnPage(1);
    else if (e.key === 'ArrowLeft' || e.key === 'PageUp') turnPage(-1);
  });

  /* the + button: things to lay into the book */
  function toggleAdd(btn) {
    var p = $('#addpop');
    if (!p.hidden) { p.hidden = true; return; }
    if (!open) { hint('Open the book first.', 1600); return; }
    blurText();
    var r = btn.getBoundingClientRect();
    p.style.left = Math.max(8, Math.min(window.innerWidth - 240, r.left)) + 'px';
    p.style.top = (r.bottom + 6) + 'px';
    p.hidden = false;
  }
  $('#addpop').addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b) return;
    $('#addpop').hidden = true;
    if (b.dataset.act === 'newmap') openMapper(S.at, null);
    if (b.dataset.act === 'newscan') startScan();
    if (b.dataset.act === 'session') startSession();
  });
  document.addEventListener('pointerdown', function (e) {
    var p = $('#addpop');
    if (!p.hidden && !e.target.closest('#addpop') && !e.target.closest('[data-act="add"]')) p.hidden = true;
  }, true);

  /* ---------- ink stamps ---------- */
  // Little symbols drawn with the quill: they become ordinary ink strokes
  // (in the current ink and nib) sharing a group, so undo and erase treat a
  // stamp as one thing. Coordinates are in a 10 x 10 box.
  function arc(cx, cy, r, a0, a1, n) { var out = []; n = n || 18; for (var i = 0; i <= n; i++) { var a = a0 + (a1 - a0) * i / n; out.push(cx + Math.cos(a) * r, cy + Math.sin(a) * r); } return out; }
  var TAU = Math.PI * 2;
  var STAMPS = {
    x: { l: 'X marks the spot', d: [[2, 2, 8, 8], [8, 2, 2, 8]] },
    tower: { l: 'Tower', d: [[3, 9, 3, 3, 2.5, 3, 2.5, 1.5, 3.5, 1.5, 3.5, 2.3, 4.5, 2.3, 4.5, 1.5, 5.5, 1.5, 5.5, 2.3, 6.5, 2.3, 6.5, 1.5, 7.5, 1.5, 7.5, 3, 7, 3, 7, 9, 3, 9], [4.3, 9, 4.3, 7.2, 5, 6.5, 5.7, 7.2, 5.7, 9], [4.6, 4.2, 4.6, 5.2], [5.4, 4.2, 5.4, 5.2]] },
    house: { l: 'House', d: [[2, 9, 2, 5, 5, 2.2, 8, 5, 8, 9, 2, 9], [4.3, 9, 4.3, 6.6, 5.7, 6.6, 5.7, 9], [6.6, 3.6, 6.6, 2.4, 7.3, 2.4, 7.3, 4.3]] },
    tree: { l: 'Tree', d: [[5, 9.5, 5, 6.6], arc(5, 4.6, 2.7, 0.6, TAU + 0.6, 22)] },
    pine: { l: 'Pine', d: [[5, 1, 2.6, 4.8, 4, 4.8, 2, 8, 8, 8, 6, 4.8, 7.4, 4.8, 5, 1], [5, 8, 5, 9.6]] },
    mountain: { l: 'Mountain', d: [[0.5, 8.6, 3.5, 3, 5, 5.6, 6.6, 2, 9.5, 8.6], [2.6, 4.7, 3.5, 5.3, 4.2, 4.6], [5.7, 3.7, 6.6, 4.4, 7.4, 3.7]] },
    tent: { l: 'Camp', d: [[1, 9, 5, 2, 9, 9, 1, 9], [4, 9, 5, 5.6, 6, 9]] },
    fire: { l: 'Campfire', d: [[5, 2, 3.6, 5, 4.3, 4.6, 4.4, 6.5, 5, 5.3, 5.6, 6.5, 5.7, 4.6, 6.4, 5, 5, 2], [2.5, 8.6, 7.5, 6.8], [2.5, 6.8, 7.5, 8.6]] },
    cave: { l: 'Cave', d: [arc(5, 9, 4, Math.PI, TAU, 20), arc(5, 9, 2, Math.PI, TAU, 12), [0.6, 9, 9.4, 9]] },
    skull: { l: 'Danger', d: [arc(5, 4.6, 3.2, 2.2, TAU + 0.95, 24), arc(3.9, 4.7, 0.7, 0, TAU, 10), arc(6.1, 4.7, 0.7, 0, TAU, 10), [3.7, 7.4, 3.7, 8.9, 6.3, 8.9, 6.3, 7.4], [4.6, 8, 4.6, 8.9], [5.4, 8, 5.4, 8.9]] },
    ship: { l: 'Ship', d: [[1.5, 6.5, 8.5, 6.5, 7.3, 8.5, 2.7, 8.5, 1.5, 6.5], [5, 6.5, 5, 1.5], [5, 2, 8, 5.6, 5, 5.6]] },
    flag: { l: 'Flag', d: [[3, 9.6, 3, 1.5], [3, 1.8, 8, 3, 3, 4.6]] },
    star: { l: 'Compass', d: [[5, 0.8, 5.8, 4.2, 9.2, 5, 5.8, 5.8, 5, 9.2, 4.2, 5.8, 0.8, 5, 4.2, 4.2, 5, 0.8], [5, 4.2, 5, 5.8]] },
    arrow: { l: 'Arrow', d: [[1, 5.4, 4, 4.6, 9, 5], [6.4, 2.6, 9, 5, 6.6, 7.6]] },
    town: { l: 'Town', d: [arc(5, 5, 1.6, 0, TAU, 14), arc(5, 5, 3.3, 0, TAU, 24)] },
  };
  if (!STAMPS[S.stamp]) S.stamp = 'x';
  function stampSvg(k) {
    return '<svg viewBox="0 0 10 10" aria-hidden="true">' + STAMPS[k].d.map(function (pl) {
      var pts = []; for (var i = 0; i < pl.length; i += 2) pts.push(pl[i].toFixed(2) + ',' + pl[i + 1].toFixed(2));
      return '<polyline points="' + pts.join(' ') + '"/>';
    }).join('') + '</svg>';
  }
  function renderTray() {
    var t = $('#tray');
    if (pen !== 'stamp' || !open) { t.hidden = true; return; }
    t.innerHTML = Object.keys(STAMPS).map(function (k) { return '<button class="stamp" data-stamp="' + k + '" aria-label="' + STAMPS[k].l + '" title="' + STAMPS[k].l + '" aria-pressed="' + (S.stamp === k) + '">' + stampSvg(k) + '</button>'; }).join('');
    t.hidden = false;
  }
  $('#tray').addEventListener('click', function (e) {
    var b = e.target.closest('[data-stamp]'); if (!b) return;
    S.stamp = b.dataset.stamp; save(); renderTray();
  });
  /** Strokes for a stamp centred at (cx, cy), in page units, wobbling a little like a hand-drawn mark. */
  function stampStrokes(k, cx, cy) {
    var size = [7, 10, 14][S.nib] || 10, rot = (Math.random() - 0.5) * 0.2, sc = size / 10 * (0.95 + Math.random() * 0.1);
    var g = uid(), c = INKS[S.ink][1], w = NIBS[S.nib][1] * 0.8, cos = Math.cos(rot), sin = Math.sin(rot);
    return STAMPS[k].d.map(function (pl) {
      var pts = [];
      for (var i = 0; i < pl.length - 2; i += 2) {
        var x0 = pl[i], y0 = pl[i + 1], x1 = pl[i + 2], y1 = pl[i + 3], n = Math.max(1, Math.ceil(Math.hypot(x1 - x0, y1 - y0) / 0.45));
        for (var j = 0; j < n; j++) { var t = j / n; pts.push(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t); }
      }
      pts.push(pl[pl.length - 2], pl[pl.length - 1]);
      var p = [];
      for (var q = 0; q < pts.length; q += 2) {
        var x = (pts[q] - 5) * sc + (Math.random() - 0.5) * 0.12, y = (pts[q + 1] - 5) * sc + (Math.random() - 0.5) * 0.12;
        p.push(Math.round((cx + x * cos - y * sin) * 10) / 10, Math.round((cy + x * sin + y * cos) * 10) / 10);
      }
      return { c: c, w: w, p: p, g: g };
    });
  }
  pagesEl.addEventListener('pointerdown', function (e) {
    if (pen !== 'stamp' || busy || !e.target.classList.contains('ink')) return;
    var pg = e.target.closest('.pg.live'); if (!pg) return;
    e.preventDefault(); e.stopImmediatePropagation();
    var cv = e.target, i = +pg.dataset.i, sd = side(i), r = cv.getBoundingClientRect(), u = r.width / 100;
    undo.push({ i: i, k: JSON.stringify(sd.k) });
    Array.prototype.push.apply(sd.k, stampStrokes(S.stamp, (e.clientX - r.left) / u, (e.clientY - r.top) / u));
    drawAll(cv, sd.k);
    S.at = i; S.last = i; edited(); save();
  }, true);

  /* ---------- settings sheet ---------- */
  function ago(t) {
    if (!t) return 'never';
    var d = Math.floor((Date.now() - t) / 86400000);
    return d <= 0 ? 'today' : d === 1 ? 'yesterday' : d + ' days ago';
  }
  function pageLabel(i) { return 'page ' + (i + 1); }
  function openMenu() {
    blurText();
    $('#addpop').hidden = true;
    $('#hands').innerHTML = Object.keys(HANDS).map(function (k) {
      var h = HANDS[k];
      return '<button class="hand" data-hand="' + k + '" aria-pressed="' + (S.hand === k) + '"><b>' + h.l + '</b><span style="font-family:' + h.f + ';font-size:' + Math.round(h.s * 5) + 'px">Phandalin, the north road</span></button>';
    }).join('');
    $('#swatches').innerHTML = COVERS.map(function (c) { return '<button class="swatch" style="--c:' + c + '" data-cover="' + c + '" aria-label="Leather ' + c + '" aria-pressed="' + (S.cover === c) + '"></button>'; }).join('');
    $('#ctitle').value = S.title; $('#csub').value = S.sub;
    $('#settingsrow').innerHTML =
      '<button class="tb wide" data-act="candle">Candlelight: ' + (S.candle ? 'on' : 'off') + '</button>' +
      '<button class="tb wide" data-act="sound">Page sounds: ' + (S.sound ? 'on' : 'off') + '</button>';
    $('#contents').innerHTML = contentsHtml('result') || '<p class="fine" style="margin:0">Nothing here yet. Start a session, tab a page or lay a ribbon in it.</p>';
    renderPageSection();
    renderBackupSection();
    $('#find').value = lastFind; showResults();
    $('#menu').hidden = false;
  }
  function renderPageSection() {
    var el = $('#pagesec');
    if (!open) { el.innerHTML = '<p class="fine" style="margin:0">Open the book to work on a page.</p>'; return; }
    var i = S.at, sd = side(i), h = '<p class="here">On ' + pageLabel(i) + '</p>';
    h += '<div class="chips" role="group" aria-label="Tab">' + TABS.map(function (t) {
      return '<button class="chip" style="--c:' + t[2] + '" data-act="tab" data-tab="' + t[0] + '" aria-pressed="' + (sd.tab === t[0]) + '">' + t[1] + '</button>';
    }).join('') + '</div>';
    h += '<div class="chips" role="group" aria-label="Ribbons">' + RIBBONS.map(function (r) {
      var at = S.rib[r[0]], here = at === i;
      return '<button class="chip rib" style="--c:' + r[2] + '" data-act="rib" data-rib="' + r[0] + '" aria-pressed="' + here + '">' + r[1] + (at != null && !here ? ' <small>(p. ' + (at + 1) + ')</small>' : '') + '</button>';
    }).join('') + '</div>';
    sd.sc.forEach(function (s) {
      var name = s.kind === 'scan' ? 'Scanned note' : 'Map';
      h += '<div class="row"><button class="tb" data-act="view" data-sid="' + s.id + '">' + name + ': look</button>' +
        (s.kind !== 'scan' ? '<button class="tb" data-act="editmap" data-sid="' + s.id + '">Edit</button>' : '') + '</div>';
    });
    h += '<div class="row">' +
      '<button class="tb" data-act="newmap">Draw a map</button><button class="tb" data-act="newscan">Scan a note</button>' +
      '<button class="tb" data-act="share">Share as a picture</button>' +
      (sd.d ? '<button class="tb" data-act="unsession">Remove the session heading</button>' : '') + '</div>';
    el.innerHTML = h;
  }
  function renderBackupSection() {
    $('#backupsec').innerHTML = '<p class="here">Last backup: ' + ago(S.backup) + (S.backup && S.edit > S.backup ? ', with changes since' : '') + '</p>' +
      '<div class="row"><button class="tb primary" data-act="backup">Back up the notebook</button><button class="tb" data-act="restore">Restore from a backup…</button></div>' +
      '<p class="fine" style="margin-top:6px">Saves everything, maps and scans included, as one file. Choose Google Drive to keep it safe off the phone.</p>' +
      (pendingRestore ? '<div class="confirm"><p>Restore the backup from ' + new Date(pendingRestore.at).toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' }) + ' (' + countPages(pendingRestore.state) + ' written pages)? It replaces everything in the notebook now.</p><div class="row"><button class="tb primary" data-act="restoreyes">Replace</button><button class="tb" data-act="restoreno">Cancel</button></div></div>' : '');
  }
  function countPages(st) { var n = 0; (st.leaves || []).forEach(function (l) { [l.f, l.b].forEach(function (s) { if (s && ((s.t || '').trim() || (s.k || []).length || (s.sc || []).length || s.m || s.p)) n++; }); }); return n; }
  function closeMenu() { $('#menu').hidden = true; }
  $('#menu').addEventListener('click', function (e) {
    if (e.target.id === 'menu') { closeMenu(); return; }
    var b = e.target.closest('button'); if (!b) return;
    if (b.dataset.hand) { S.hand = b.dataset.hand; applyHand(); save(); render(); openMenu(); return; }
    if (b.dataset.cover) { S.cover = b.dataset.cover; applyHand(); save(); render(); openMenu(); return; }
    var sd = open ? side(S.at) : null;
    switch (b.dataset.act) {
      case 'menuclose': closeMenu(); break;
      case 'sound': S.sound = !S.sound; save(); openMenu(); break;
      case 'candle': S.candle = !S.candle; applyCandle(); save(); openMenu(); break;
      case 'goto': closeMenu(); goTo(+b.dataset.i); break;
      case 'session': closeMenu(); startSession(); break;
      case 'tab': if (sd) { sd.tab = sd.tab === b.dataset.tab ? null : b.dataset.tab; if (!sd.tab) delete sd.tab; edited(); save(); render(); renderPageSection(); } break;
      case 'rib': if (sd) { var k = b.dataset.rib; S.rib[k] = S.rib[k] === S.at ? null : S.at; if (S.rib[k] == null) delete S.rib[k]; save(); render(); renderPageSection(); } break;
      case 'view': closeMenu(); openViewer(S.at, b.dataset.sid); break;
      case 'editmap': closeMenu(); openMapper(S.at, b.dataset.sid); break;
      case 'newmap': closeMenu(); openMapper(S.at, null); break;
      case 'newscan': closeMenu(); startScan(); break;
      case 'share': closeMenu(); sharePage(S.at); break;
      case 'unsession': if (sd) { delete sd.d; edited(); save(); render(); renderPageSection(); } break;
      case 'backup': exportBackup(); break;
      case 'restore': var inp = $('#importin'); inp.value = ''; inp.click(); break;
      case 'restoreyes': applyRestore(); break;
      case 'restoreno': pendingRestore = null; renderBackupSection(); break;
    }
  });

  /* ---------- find ---------- */
  var lastFind = '';
  function fold(s) { return (s || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, ''); }
  function esc(s) { return String(s).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
  function snippet(text, q) {
    var f = fold(text), at = f.indexOf(q);
    if (at < 0) return null;
    var a = Math.max(0, at - 40), b = Math.min(text.length, at + q.length + 60);
    return (a > 0 ? '…' : '') + esc(text.slice(a, at)) + '<mark>' + esc(text.slice(at, at + q.length)) + '</mark>' + esc(text.slice(at + q.length, b)) + (b < text.length ? '…' : '');
  }
  function scanText(sd) { return sd.sc.map(function (s) { return s.text || ''; }).join('\n'); }
  function showResults() {
    var q = fold(lastFind.trim()), out = [];
    if (q.length >= 2) {
      for (var i = 0; i < S.leaves.length * 2; i++) {
        var sd = side(i); if (!sd) continue;
        var a = snippet(sd.t.replace(/\s+/g, ' '), q), st = scanText(sd), b = st ? snippet(st.replace(/\s+/g, ' '), q) : null;
        if (a) out.push('<button class="result" data-act="goto" data-i="' + i + '" data-q="' + esc(lastFind.trim()) + '"><b>p. ' + (i + 1) + '</b>' + a + '</button>');
        if (b) out.push('<button class="result" data-act="goto" data-i="' + i + '"><b>p. ' + (i + 1) + '</b>' + b + '<small>in a scanned note</small></button>');
        if (out.length > 40) break;
      }
      if (!out.length) out.push('<p class="fine" style="margin:4px 0">Not found in the notebook.</p>');
    }
    $('#results').innerHTML = out.join('');
  }
  $('#find').addEventListener('input', function (e) { lastFind = e.target.value; showResults(); });
  $('#results').addEventListener('click', function (e) { var b = e.target.closest('[data-q]'); if (b) markAfterGo = b.dataset.q; }, true);

  /** Opens the book at page i: a turn if it is next door, a riffle if it is ahead, else straight there. */
  var markAfterGo = null;
  function goTo(i) {
    ensureSide(i);
    var after = function () { if (markAfterGo) { markWord(i, markAfterGo); markAfterGo = null; } };
    if (!open) { S.last = i; openBook(0); setTimeout(after, 2600); return; }
    if (busy) return;
    var here = mode === 'spread' ? spreadOf(S.at) : S.at, there = mode === 'spread' ? spreadOf(i) : i;
    if (here === there) { S.at = i; save(); after(); return; }
    if (Math.abs(there - here) === 1) { turnPage(there > here ? 1 : -1, null, null, function () { S.at = i; save(); after(); }); return; }
    if (mode === 'spread' && there > here) { riffleTo(i); setTimeout(after, 1800); return; }
    S.at = i; render(); save(); after();
  }
  /** Briefly highlights a word on page i (uses the CSS Custom Highlight API where there is one). */
  function markWord(i, word) {
    if (!window.CSS || !CSS.highlights || typeof Highlight === 'undefined') return;
    var t = pagesEl.querySelector('.pg.live[data-i="' + i + '"] .txt'); if (!t || !t.firstChild) return;
    var text = t.textContent, at = fold(text).indexOf(fold(word)); if (at < 0) return;
    var node = t.firstChild, r = document.createRange();
    try { r.setStart(node, at); r.setEnd(node, at + word.length); } catch (e) { return; }
    CSS.highlights.set('found', new Highlight(r));
    setTimeout(function () { CSS.highlights.delete('found'); }, 2600);
  }

  /* ---------- sessions, tabs, ribbons, contents ---------- */
  var TABS = [['people', 'People', '#7a1a1e'], ['places', 'Places', '#22305a'], ['loot', 'Loot', '#8a6a1c'], ['lore', 'Lore', '#2f5a46']];
  var RIBBONS = [['crimson', 'Crimson ribbon', '#8e1b22'], ['gold', 'Gold ribbon', '#b8892c'], ['green', 'Green ribbon', '#2f5a3a']];
  function firstLine(sd) { var l = (sd.t || '').split('\n').filter(function (x) { return x.trim(); })[0] || ''; return l.length > 46 ? l.slice(0, 44) + '…' : l; }
  function sessionEl(d) {
    var e = div('sess');
    var dt = new Date(d.date);
    e.innerHTML = '<span class="sn"></span><span class="sdt"></span><svg viewBox="0 0 120 8" preserveAspectRatio="none" aria-hidden="true"><path d="M2 4 C30 1, 50 7, 60 4 S95 1, 118 4" fill="none" stroke="currentColor" stroke-width="1"/><circle cx="60" cy="4" r="1.6" fill="currentColor"/></svg>';
    e.querySelector('.sn').textContent = 'Session ' + d.n;
    e.querySelector('.sdt').textContent = isNaN(dt) ? '' : dt.toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long' });
    return e;
  }
  /** A new session starts on a fresh right-hand page after the last one written on, headed with its number and the date. */
  function startSession() {
    if (!open) { S.last = S.last || 0; }
    var last = -1, n = 0;
    for (var i = 0; i < S.leaves.length * 2; i++) { var sd = side(i); if (sd && !emptySide(sd)) last = i; if (sd && sd.d) n++; }
    var target = last < 0 ? 0 : (last % 2 === 0 ? last + 2 : last + 1);
    ensureSide(target);
    side(target).d = { n: n + 1, date: new Date().toISOString() };
    S.last = target; edited(); save();
    hint('Session ' + (n + 1) + ' begins on page ' + (target + 1) + '.', 2400);
    goTo(target);
  }
  function contentsItems() {
    var sess = [], tabs = [], ribs = [];
    for (var i = 0; i < S.leaves.length * 2; i++) {
      var sd = side(i); if (!sd) continue;
      if (sd.d) sess.push({ i: i, label: 'Session ' + sd.d.n, sub: new Date(sd.d.date).toLocaleDateString('en-GB', { day: 'numeric', month: 'short' }) });
      if (sd.tab) { var t = TABS.filter(function (x) { return x[0] === sd.tab; })[0]; if (t) tabs.push({ i: i, label: firstLine(sd) || ('Page ' + (i + 1)), sub: t[1], c: t[2] }); }
    }
    RIBBONS.forEach(function (r) { if (S.rib[r[0]] != null) ribs.push({ i: S.rib[r[0]], label: r[1], c: r[2] }); });
    return { sess: sess, tabs: tabs, ribs: ribs };
  }
  function contentsHtml(cls) {
    var c = contentsItems(), h = '';
    function row(x) { return '<button class="' + cls + '" data-act="goto" data-goto="' + x.i + '" data-i="' + x.i + '"' + (x.c ? ' style="--c:' + x.c + '"' : '') + '><span class="tl">' + esc(x.label) + (x.sub ? ' <i>' + esc(x.sub) + '</i>' : '') + '</span><span class="dots"></span><span class="pn">' + (x.i + 1) + '</span></button>'; }
    if (c.sess.length) h += '<h4>Sessions</h4>' + c.sess.map(row).join('');
    TABS.forEach(function (t) { var xs = c.tabs.filter(function (x) { return x.sub === t[1]; }); if (xs.length) h += '<h4 style="--c:' + t[2] + '">' + t[1] + '</h4>' + xs.map(row).join(''); });
    if (c.ribs.length) h += '<h4>Ribbons</h4>' + c.ribs.map(row).join('');
    return h;
  }
  /** Ribbons and edge tabs, drawn around the open book. */
  function addMarks(k) {
    var bw = mode === 'spread' ? PW * 2 : PW;
    // ribbons
    RIBBONS.forEach(function (r, idx) {
      var i = S.rib[r[0]]; if (i == null) return;
      var e = document.createElement('button'); e.style.setProperty('--c', r[2]); e.dataset.goto = i;
      e.setAttribute('aria-label', r[1] + ', page ' + (i + 1));
      var onPage = mode === 'spread' ? spreadOf(i) === k : i === S.at;
      if (onPage) {
        var left = mode === 'spread' ? (i % 2 ? PW - PW * 0.08 - idx * 14 : PW + PW * 0.06 + idx * 14) : PW * 0.06 + idx * 14;
        e.className = 'ribbon lying'; e.style.left = left + 'px';
      } else if (mode === 'spread' || i > S.at) {
        var later = mode === 'spread' ? spreadOf(i) > k : true;
        e.className = 'ribbon tail'; e.style.left = (later ? bw - PW * 0.3 + idx * 16 : PW * 0.3 - idx * 16) + 'px';
      } else return;
      pagesEl.appendChild(e);
    });
    // tabs on the fore-edge
    var stack = {};
    for (var i = 0; i < S.leaves.length * 2; i++) {
      var sd = side(i); if (!sd || !sd.tab) continue;
      var ti = -1; TABS.forEach(function (t, z) { if (t[0] === sd.tab) ti = z; }); if (ti < 0) continue;
      var edge;
      if (mode === 'spread') { var sk = spreadOf(i); edge = sk > k ? 'r' : sk < k ? 'l' : (i % 2 ? 'l' : 'r'); }
      else { if (i < S.at) continue; edge = 'r'; }
      var key = edge + ti; stack[key] = (stack[key] || 0) + 1;
      var e2 = document.createElement('button');
      e2.className = 'etab ' + edge; e2.dataset.goto = i;
      e2.style.setProperty('--c', TABS[ti][2]);
      e2.style.top = (PH * (0.08 + ti * 0.18) + (stack[key] - 1) * 7) + 'px';
      e2.style.height = Math.min(70, PH * 0.12) + 'px';
      e2.textContent = TABS[ti][1];
      e2.setAttribute('aria-label', TABS[ti][1] + ' tab, page ' + (i + 1));
      pagesEl.appendChild(e2);
    }
  }
  pagesEl.addEventListener('click', function (e) {
    var g = e.target.closest('[data-goto]');
    if (!g || busy) return;
    e.preventDefault();
    goTo(+g.dataset.goto);
  });

  /* ---------- scanning handwritten notes ---------- */
  // On the phone, the Android shell opens Google's document scanner (it finds
  // the page edges, crops and straightens), then reads the words with
  // on-device text recognition and hands them to notebookOcr. The words are
  // kept with the scrap, unseen, so Find can search them.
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
        mapURL[id] = URL.createObjectURL(blob);
        sd.sc.push({ id: id, kind: 'scan', text: '' });
        scanId = id; S.last = i; edited();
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
    var s = scrapOf(scanFor, scanId); if (!s) return;
    s.text = (text || '').trim();
    var n = s.text ? s.text.split(/\s+/).length : 0;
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

  /* ---------- the asset store (maps and scans) ---------- */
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

  /* ---------- maps: the DnD-tools map editor in a frame ---------- */
  var mapFor = -1, mapSid = null, mapWait = {};
  function openMapper(i, sid) {
    if (!open) { hint('Open the book first.', 1600); return; }
    blurText();
    mapFor = i; mapSid = sid || null;
    var rm = $('#mapremove');
    rm.hidden = !mapSid; rm.textContent = 'Take it off the page'; rm.dataset.armed = '';
    $('#mapnote').textContent = 'Opening the editor…';
    $('#mapper').hidden = false;
    $('#mapframe').src = 'map-editor.html?embed=1';
  }
  function closeMapper() { $('#mapper').hidden = true; $('#mapframe').src = 'about:blank'; mapFor = -1; mapSid = null; }
  window.addEventListener('message', function (e) {
    var fr = $('#mapframe');
    if (e.source !== fr.contentWindow || !e.data || typeof e.data.type !== 'string') return;
    var d = e.data;
    if (d.type === 'map-editor:ready') {
      var send = function (doc) { fr.contentWindow.postMessage({ type: 'map-editor:load', doc: doc || null }, location.origin); $('#mapnote').textContent = ''; };
      if (mapSid) mapGet(mapSid).then(function (v) { send(v && v.doc); }); else send(null);
    } else if (d.type === 'map-editor:dirty') {
      $('#mapnote').textContent = 'Not on the page yet';
    } else if (d.type === 'map-editor:saved' && mapWait[d.id]) {
      mapWait[d.id](d); delete mapWait[d.id];
    }
  });
  function saveMap() {
    var fr = $('#mapframe'), i = mapFor; if (i < 0) return;
    var id = uid(), sid = mapSid;
    $('#mapnote').textContent = 'Inking it onto the page…';
    mapWait[id] = function (d) {
      var sd = side(i), mid = sid || uid();
      mapPut(mid, { doc: d.doc, blob: d.blob, kind: 'map' }).then(function () {
        if (mapURL[mid]) URL.revokeObjectURL(mapURL[mid]);
        mapURL[mid] = URL.createObjectURL(d.blob);
        if (!sid) sd.sc.push({ id: mid, kind: 'map' });
        S.last = i; S.at = i; edited();
        save(); closeMapper(); render();
        if (!sid) hint('Map laid in. Use Arrange (the hand) to move, turn or size it.', 2800);
      }).catch(function () { $('#mapnote').textContent = 'Could not store the map.'; });
    };
    fr.contentWindow.postMessage({ type: 'map-editor:save', id: id }, location.origin);
  }
  function removeScrap(i, id) {
    var sd = side(i); if (!sd) return;
    sd.sc = sd.sc.filter(function (q) { return q.id !== id; });
    edited(); save(); render();
  }
  $('#mapper').addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b) return;
    if (b.dataset.act === 'mapsave') saveMap();
    if (b.dataset.act === 'mapclose') closeMapper();
    if (b.dataset.act === 'mapremove') {
      // two taps, so a stray touch doesn't throw the map away
      if (!b.dataset.armed) { b.dataset.armed = '1'; b.textContent = 'Tap again to remove it'; return; }
      var i = mapFor, sid = mapSid; closeMapper(); removeScrap(i, sid);
    }
  });

  /* ---------- arranging scraps ---------- */
  // In Arrange mode a scrap can be dragged, turned and sized with two fingers
  // or with the brass knob at its corner; a tap opens it full screen.
  var arr = null;
  pagesEl.addEventListener('pointerdown', function (e) {
    if (pen !== 'arrange' || busy) return;
    var sw = e.target.closest('.pg.live .scrapw'); if (!sw) return;
    e.preventDefault(); e.stopPropagation();
    if (arr && arr.sw === sw) { arr.pts[e.pointerId] = { x: e.clientX, y: e.clientY }; arr.moved = 99; arr.begin(); capture(sw, e); return; }
    var pg = sw.closest('.pg'), i = +pg.dataset.i, sd = side(i), s = scrapOf(i, sw.dataset.sid); if (!s) return;
    var p = scrapPos(s, sd.sc.indexOf(s), sd.sc.length);
    s.x = p.x; s.y = p.y; s.w = p.w; s.r = p.r; // fix the defaults so the scrap doesn't jump
    arr = { sw: sw, pg: pg, s: s, i: i, pts: {}, grip: e.target.classList.contains('grip'), t0: e.timeStamp, moved: 0 };
    arr.pts[e.pointerId] = { x: e.clientX, y: e.clientY };
    arr.begin = function () {
      var r = pg.getBoundingClientRect();
      arr.u = r.width / 100; arr.r0 = r;
      arr.start = { x: s.x, y: s.y, w: s.w, r: s.r };
      arr.p0 = {}; Object.keys(arr.pts).forEach(function (k) { arr.p0[k] = { x: arr.pts[k].x, y: arr.pts[k].y }; });
    };
    arr.begin();
    capture(sw, e);
    sw.parentNode.appendChild(sw); // on top of the others while it moves
    S.at = i;
  }, true);
  function capture(el, e) { try { el.setPointerCapture(e.pointerId); } catch (er) { /* fine */ } }
  pagesEl.addEventListener('pointermove', function (e) {
    if (!arr || !arr.pts[e.pointerId]) return;
    e.stopPropagation();
    arr.pts[e.pointerId] = { x: e.clientX, y: e.clientY };
    var ids = Object.keys(arr.pts), s = arr.s, st = arr.start, u = arr.u;
    if (ids.length >= 2) {
      var a0 = arr.p0[ids[0]], b0 = arr.p0[ids[1]], a = arr.pts[ids[0]], b = arr.pts[ids[1]];
      if (!a0 || !b0) { arr.begin(); return; }
      var d0 = Math.hypot(b0.x - a0.x, b0.y - a0.y) || 1, d1 = Math.hypot(b.x - a.x, b.y - a.y);
      s.w = clamp(st.w * d1 / d0, 15, 100);
      s.r = st.r + (Math.atan2(b.y - a.y, b.x - a.x) - Math.atan2(b0.y - a0.y, b0.x - a0.x)) * 180 / Math.PI;
      s.x = st.x + ((a.x + b.x) - (a0.x + b0.x)) / 2 / u; s.y = st.y + ((a.y + b.y) - (a0.y + b0.y)) / 2 / u;
      arr.moved = 99;
    } else {
      var p0 = arr.p0[ids[0]], p = arr.pts[ids[0]];
      if (arr.grip) {
        var c = { x: arr.r0.left + st.x * u, y: arr.r0.top + st.y * u };
        var v0 = { x: p0.x - c.x, y: p0.y - c.y }, v1 = { x: p.x - c.x, y: p.y - c.y };
        s.w = clamp(st.w * Math.hypot(v1.x, v1.y) / (Math.hypot(v0.x, v0.y) || 1), 15, 100);
        s.r = st.r + (Math.atan2(v1.y, v1.x) - Math.atan2(v0.y, v0.x)) * 180 / Math.PI;
      } else { s.x = st.x + (p.x - p0.x) / u; s.y = st.y + (p.y - p0.y) / u; }
      arr.moved = Math.max(arr.moved, Math.hypot(p.x - p0.x, p.y - p0.y));
    }
    s.x = clamp(s.x, 0, 100); s.y = clamp(s.y, 0, PH / (PW / 100));
    placeScrap(arr.sw, s);
  }, true);
  function endArrange(e) {
    if (!arr || !arr.pts[e.pointerId]) return;
    e.stopPropagation();
    delete arr.pts[e.pointerId];
    if (Object.keys(arr.pts).length) { arr.begin(); return; }
    var a = arr; arr = null;
    ['x', 'y', 'w', 'r'].forEach(function (k) { a.s[k] = Math.round(a.s[k] * 10) / 10; });
    if (e.type === 'pointerup' && a.moved < 6 && !a.grip && e.timeStamp - a.t0 < 450) { openViewer(a.i, a.s.id); return; }
    edited(); save();
  }
  pagesEl.addEventListener('pointerup', endArrange, true);
  pagesEl.addEventListener('pointercancel', endArrange, true);

  /* ---------- looking closely at a scrap ---------- */
  var view = null;
  function openViewer(i, id) {
    var s = scrapOf(i, id); if (!s) return;
    blurText();
    view = { i: i, id: id, z: 1, x: 0, y: 0, pts: {} };
    var img = $('#vimg');
    img.src = mapURL[id] || '';
    if (!mapURL[id]) mapGet(id).then(function (v) { if (v && v.blob) { mapURL[id] = URL.createObjectURL(v.blob); img.src = mapURL[id]; } });
    img.alt = s.kind === 'scan' ? 'Scanned note' : 'Map';
    img.className = s.kind === 'scan' ? 'scan' : '';
    $('#vedit').hidden = s.kind === 'scan';
    var rm = $('#vremove'); rm.textContent = 'Take it off the page'; rm.dataset.armed = '';
    var n = s.text ? s.text.split(/\s+/).length : 0;
    $('#vtext').textContent = s.kind === 'scan' ? (n ? n + ' words read from it' : 'No words read from it') : '';
    viewMove();
    $('#viewer').hidden = false;
  }
  function closeViewer() { $('#viewer').hidden = true; view = null; }
  function viewMove() { if (view) $('#vimg').style.transform = 'translate(' + view.x + 'px,' + view.y + 'px) scale(' + view.z + ')'; }
  $('#viewer').addEventListener('click', function (e) {
    var b = e.target.closest('button'); if (!b || !view) return;
    var v = view;
    if (b.dataset.act === 'vclose') closeViewer();
    if (b.dataset.act === 'vedit') { closeViewer(); openMapper(v.i, v.id); }
    if (b.dataset.act === 'vremove') {
      if (!b.dataset.armed) { b.dataset.armed = '1'; b.textContent = 'Tap again to remove it'; return; }
      closeViewer(); removeScrap(v.i, v.id);
    }
  });
  (function () {
    var st = $('.vstage'), last = 0;
    st.addEventListener('pointerdown', function (e) {
      if (!view) return;
      view.pts[e.pointerId] = { x: e.clientX, y: e.clientY };
      view.g = { z: view.z, x: view.x, y: view.y, p: JSON.parse(JSON.stringify(view.pts)) };
      try { st.setPointerCapture(e.pointerId); } catch (er) { /* fine */ }
      if (Object.keys(view.pts).length === 1 && e.timeStamp - last < 300) { // double tap: in, or back out
        if (view.z > 1.05) { view.z = 1; view.x = view.y = 0; } else { view.z = 2.5; var r = st.getBoundingClientRect(); view.x = (r.left + r.width / 2 - e.clientX) * 1.5; view.y = (r.top + r.height / 2 - e.clientY) * 1.5; }
        viewMove();
      }
      last = e.timeStamp;
    });
    st.addEventListener('pointermove', function (e) {
      if (!view || !view.pts[e.pointerId]) return;
      view.pts[e.pointerId] = { x: e.clientX, y: e.clientY };
      var ids = Object.keys(view.pts), g = view.g;
      if (ids.length >= 2 && g.p[ids[0]] && g.p[ids[1]]) {
        var a0 = g.p[ids[0]], b0 = g.p[ids[1]], a = view.pts[ids[0]], b = view.pts[ids[1]];
        view.z = clamp(g.z * Math.hypot(b.x - a.x, b.y - a.y) / (Math.hypot(b0.x - a0.x, b0.y - a0.y) || 1), 1, 6);
        view.x = g.x + ((a.x + b.x) - (a0.x + b0.x)) / 2; view.y = g.y + ((a.y + b.y) - (a0.y + b0.y)) / 2;
      } else if (ids.length === 1 && g.p[ids[0]] && view.z > 1) {
        view.x = g.x + view.pts[ids[0]].x - g.p[ids[0]].x; view.y = g.y + view.pts[ids[0]].y - g.p[ids[0]].y;
      }
      viewMove();
    });
    function up(e) {
      if (!view) return;
      delete view.pts[e.pointerId];
      view.g = { z: view.z, x: view.x, y: view.y, p: JSON.parse(JSON.stringify(view.pts)) };
      if (view.z <= 1.02) { view.z = 1; view.x = view.y = 0; viewMove(); }
    }
    st.addEventListener('pointerup', up); st.addEventListener('pointercancel', up);
  })();

  /* ---------- backups ---------- */
  // One JSON file: the notebook state plus every map and scan as a data URL.
  // In the phone app the Android shell asks where to save it (Google Drive
  // works); in a browser it downloads.
  function blobToData(b) { return new Promise(function (res) { var r = new FileReader(); r.onload = function () { res(r.result); }; r.onerror = function () { res(null); }; r.readAsDataURL(b); }); }
  function dataToBlob(d) { var m = /^data:([^;]+);base64,(.*)$/.exec(d || ''); if (!m) return null; var bin = atob(m[2]), a = new Uint8Array(bin.length); for (var i = 0; i < bin.length; i++) a[i] = bin.charCodeAt(i); return new Blob([a], { type: m[1] }); }
  function allScrapIds() { var ids = []; S.leaves.forEach(function (l) { [l.f, l.b].forEach(function (s) { s.sc.forEach(function (q) { ids.push(q.id); }); }); }); return ids; }
  function exportBackup() {
    flush();
    hint('Packing the notebook…');
    var assets = {};
    Promise.all(allScrapIds().map(function (id) {
      return mapGet(id).then(function (v) {
        if (!v || !v.blob) return;
        return blobToData(v.blob).then(function (d) { assets[id] = { kind: v.kind || 'map', doc: v.doc || null, data: d }; });
      });
    })).then(function () {
      var json = JSON.stringify({ format: 'fold-notebook-backup', v: 1, at: Date.now(), state: S, assets: assets });
      var name = 'Notebook backup ' + new Date().toISOString().slice(0, 10) + '.json';
      if (window.NotebookBridge && NotebookBridge.saveFile) { NotebookBridge.saveFile(name, json); return; }
      var a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([json], { type: 'application/json' })); a.download = name;
      document.body.appendChild(a); a.click(); a.remove();
      window.notebookSaved(true);
    });
  }
  window.notebookShareFailed = function () { hint('Could not share the page.', 2200); };
  window.notebookSaved = function (ok) {
    if (ok) { S.backup = Date.now(); save(); hint('Backed up.', 2000); } else hint('The backup was not saved.', 2400);
    if (!$('#menu').hidden) renderBackupSection();
  };
  var pendingRestore = null;
  $('#importin').addEventListener('change', function (e) {
    var f = e.target.files && e.target.files[0]; if (!f) return;
    var r = new FileReader();
    r.onload = function () {
      var d = null; try { d = JSON.parse(r.result); } catch (er) { d = null; }
      if (!d || d.format !== 'fold-notebook-backup' || !d.state || !Array.isArray(d.state.leaves)) { hint('That file is not a notebook backup.', 2600); return; }
      pendingRestore = d;
      if ($('#menu').hidden) openMenu(); else renderBackupSection();
      $('#backupsec').scrollIntoView({ block: 'center' });
    };
    r.readAsText(f);
  });
  function applyRestore() {
    var d = pendingRestore; if (!d) return;
    pendingRestore = null;
    hint('Restoring…');
    Promise.all(Object.keys(d.assets || {}).map(function (id) {
      var a = d.assets[id], b = dataToBlob(a.data); if (!b) return null;
      if (mapURL[id]) { URL.revokeObjectURL(mapURL[id]); delete mapURL[id]; }
      return mapPut(id, { blob: b, kind: a.kind, doc: a.doc });
    })).then(function () {
      Object.keys(S).forEach(function (k) { delete S[k]; });
      localStorage.setItem(KEY, JSON.stringify(d.state));
      var fresh = load();
      Object.keys(fresh).forEach(function (k) { S[k] = fresh[k]; });
      S.backup = d.at; flush();
      closeMenu(); undo = [];
      open = false; render();
      if (mode === 'spread') setTimeout(function () { openBook(0); }, 300);
      hint('Notebook restored.', 2400);
    });
  }
  /** On closing the book: a nudge if there are changes that are not backed up and the last backup is old. */
  function backupNudge() {
    if (!S.edit || (S.backup && S.edit <= S.backup)) return;
    if (S.backup && Date.now() - S.backup < 3 * 86400000) return;
    hint(S.backup ? 'Last backup ' + ago(S.backup) + '. ⋯ → Back up the notebook.' : 'Not backed up yet. ⋯ → Back up the notebook.', 5000);
  }

  /* ---------- candlelight ---------- */
  function applyCandle() { desk.classList.toggle('candle', !!S.candle); }

  /* ---------- pinch to zoom ---------- */
  // Two fingers on the book zoom and pan it; pinch back out (or tap Fit) to
  // return. Ink and stamps still land under the finger while zoomed.
  var zoom = { z: 1, x: 0, y: 0 }, pinch = null, touches = {};
  function applyZoom() {
    book.style.transformOrigin = '0 0';
    book.style.transform = zoom.z === 1 ? '' : 'translate(' + zoom.x + 'px,' + zoom.y + 'px) scale(' + zoom.z + ')';
    $('#fit').hidden = zoom.z === 1;
  }
  function resetZoom() { zoom = { z: 1, x: 0, y: 0 }; applyZoom(); }
  pagesEl.addEventListener('pointerdown', function (e) {
    if (e.pointerType !== 'touch' || !open) return;
    touches[e.pointerId] = { x: e.clientX, y: e.clientY };
    var ids = Object.keys(touches);
    if (ids.length === 2 && !busy && !arr) {
      // a second finger: drop any stroke the first one began, and zoom instead
      if (stroke && !stroke.erase) { var k = stroke.sd.k, ix = k.indexOf(stroke.s); if (ix >= 0) k.splice(ix, 1); drawAll(stroke.cv, k); undo.pop(); }
      stroke = null; blurText();
      var a = touches[ids[0]], b = touches[ids[1]], br = book.getBoundingClientRect();
      pinch = { d: Math.hypot(b.x - a.x, b.y - a.y) || 1, m: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }, z: zoom.z, x: zoom.x, y: zoom.y, ox: br.left - zoom.x, oy: br.top - zoom.y };
      e.stopPropagation();
    }
  }, true);
  window.addEventListener('pointermove', function (e) {
    if (!touches[e.pointerId]) return;
    touches[e.pointerId] = { x: e.clientX, y: e.clientY };
    if (!pinch) return;
    var ids = Object.keys(touches); if (ids.length < 2) return;
    var a = touches[ids[0]], b = touches[ids[1]], m = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 };
    var z = clamp(pinch.z * Math.hypot(b.x - a.x, b.y - a.y) / pinch.d, 1, 3.5);
    // keep the point under the fingers where it was
    var px = (pinch.m.x - pinch.ox - pinch.x) / pinch.z, py = (pinch.m.y - pinch.oy - pinch.y) / pinch.z;
    zoom = { z: z, x: m.x - pinch.ox - px * z, y: m.y - pinch.oy - py * z };
    applyZoom();
  }, true);
  function liftTouch(e) {
    if (!touches[e.pointerId]) return;
    delete touches[e.pointerId];
    if (pinch && Object.keys(touches).length < 2) { pinch = null; if (zoom.z < 1.08) resetZoom(); }
  }
  window.addEventListener('pointerup', liftTouch, true);
  window.addEventListener('pointercancel', liftTouch, true);
  $('#fit').addEventListener('click', resetZoom);

  /* ---------- share a page as a picture ---------- */
  function loadImg(src) { return new Promise(function (res) { var im = new Image(); im.onload = function () { res(im); }; im.onerror = function () { res(null); }; im.src = src; }); }
  /** Draws page i onto a canvas: paper, rules, session heading, scraps, writing, ink and folio. */
  function pageCanvas(i) {
    var sd = side(i), K = 2, u = PW / 100;
    var host = div('pg-render'); host.style.cssText = 'position:absolute;left:-99999px;top:0;';
    var el = pageEl({ i: i }, i % 2 ? 'l' : 'r', false); host.appendChild(el); pagesEl.appendChild(host);
    var c = document.createElement('canvas'); c.width = PW * K; c.height = PH * K;
    var g = c.getContext('2d'); g.scale(K, K);
    var jobs = [paperImg ? loadImg(paperImg.url) : Promise.resolve(null)].concat(sd.sc.map(function (s) { return mapURL[s.id] ? loadImg(mapURL[s.id]) : mapGet(s.id).then(function (v) { return v && v.blob ? loadImg(URL.createObjectURL(v.blob)) : null; }); }));
    return Promise.all(jobs).then(function (imgs) {
      var paper = imgs[0], pr = el.getBoundingClientRect();
      if (paper) g.drawImage(paper, -3, -3, PW + 6, PH + 6); else { g.fillStyle = '#ecdcb6'; g.fillRect(0, 0, PW, PH); }
      var t = el.querySelector('.txt'), cs = getComputedStyle(t), L = u * 7.6;
      var top = parseFloat(cs.paddingTop), lft = parseFloat(cs.paddingLeft), rgt = parseFloat(cs.paddingRight), bot = parseFloat(cs.paddingBottom);
      var off = parseFloat(getComputedStyle(pagesEl).getPropertyValue('--rule-off')) || 0;
      if (!sd.sc.length) {
        g.fillStyle = 'rgba(110,70,30,.3)';
        for (var y = top + off + L - 1; y < PH - bot; y += L) if (y > top) g.fillRect(lft, y, PW - lft - rgt, 1);
      }
      sd.sc.forEach(function (s, j) {
        var im = imgs[j + 1]; if (!im) return;
        var p = scrapPos(s, j, sd.sc.length), w = p.w * u, h = w * im.height / im.width + 1.2 * u;
        var rnd = seeded(s.id); rnd();
        var poly = tornEdge(rnd).replace(/^polygon\(|\)$/g, '').split(',').map(function (q) { var v = q.trim().split(/\s+/); return [parseFloat(v[0]) / 100 * w - w / 2, parseFloat(v[1]) / 100 * h - h / 2]; });
        g.save(); g.translate(p.x * u, p.y * u); g.rotate(p.r * Math.PI / 180);
        g.beginPath(); poly.forEach(function (q, z) { if (z) g.lineTo(q[0], q[1]); else g.moveTo(q[0], q[1]); }); g.closePath();
        g.shadowColor = 'rgba(40,20,0,.45)'; g.shadowBlur = u; g.shadowOffsetY = u * 0.5; g.fillStyle = '#e9d6ad'; g.fill(); g.shadowColor = 'transparent';
        g.clip(); g.globalCompositeOperation = 'multiply';
        g.filter = s.kind === 'scan' ? 'grayscale(1) sepia(.55) contrast(1.4) brightness(1.06)' : 'sepia(.3) contrast(1.05)';
        g.drawImage(im, -w / 2 + 0.6 * u, -h / 2 + 0.6 * u, w - 1.2 * u, h - 1.2 * u);
        g.restore();
      });
      // the session heading and the writing, word by word where the page put them
      g.fillStyle = '#2a1c13'; g.textBaseline = 'alphabetic';
      el.querySelectorAll('.sess .sn, .sess .sdt, .txt').forEach(function (node) {
        var st = getComputedStyle(node);
        g.font = st.fontStyle + ' ' + st.fontWeight + ' ' + st.fontSize + ' ' + st.fontFamily;
        g.fillStyle = st.color;
        var walker = document.createTreeWalker(node, NodeFilter.SHOW_TEXT), tn;
        while ((tn = walker.nextNode())) {
          var re = /\S+/g, m;
          while ((m = re.exec(tn.data))) {
            var rg = document.createRange(); rg.setStart(tn, m.index); rg.setEnd(tn, m.index + m[0].length);
            var rects = rg.getClientRects(); if (!rects.length) continue;
            var asc = g.measureText(m[0]).fontBoundingBoxAscent || parseFloat(st.fontSize) * 0.8;
            g.fillText(m[0], rects[0].left - pr.left, rects[0].top - pr.top + asc);
          }
        }
      });
      var ink = document.createElement('canvas'); ink.width = PW * K; ink.height = PH * K;
      var ig = ink.getContext('2d'); ig.setTransform(K * u, 0, 0, K * u, 0, 0);
      sd.k.forEach(function (s2) { drawStroke(ig, s2, 0); delete s2._w; });
      g.drawImage(ink, 0, 0, PW, PH);
      g.font = 'italic ' + (u * 3.4) + 'px "IM Fell English", serif'; g.fillStyle = 'rgba(80,45,15,.75)';
      g.textAlign = i % 2 ? 'left' : 'right'; g.fillText(String(i + 1), i % 2 ? u * 7 : PW - u * 7, PH - u * 4.5);
      host.remove();
      return c;
    });
  }
  function sharePage(i) {
    if (!open) return;
    hint('Copying the page…');
    pageCanvas(i).then(function (c) {
      var data = c.toDataURL('image/png'), name = (S.title || 'Notebook') + ' p' + (i + 1);
      if (window.NotebookBridge && NotebookBridge.sharePng) { NotebookBridge.sharePng(data.split(',')[1], name); hint(''); return; }
      var a = document.createElement('a'); a.href = data; a.download = name + '.png'; document.body.appendChild(a); a.click(); a.remove();
      hint('Saved the page as a picture.', 2000);
    });
  }

  /* ---------- tap a name: where else does it appear? ---------- */
  // Long-press a word while writing (Android selects it): if it appears on
  // other pages, a little slip offers the first mention and the ones around.
  var nameTimer = 0;
  document.addEventListener('selectionchange', function () {
    clearTimeout(nameTimer);
    nameTimer = setTimeout(namePop, 350);
  });
  function namePop() {
    var pop = $('#namepop'), sel = window.getSelection();
    var word = sel && sel.rangeCount ? sel.toString().trim() : '';
    var t = sel && sel.anchorNode ? (sel.anchorNode.nodeType === 1 ? sel.anchorNode : sel.anchorNode.parentNode).closest('.pg.live .txt') : null;
    if (!t || !/^[\p{L}][\p{L}'’\-]{1,30}$/u.test(word)) { pop.hidden = true; return; }
    var here = +t.dataset.i, re = new RegExp('(^|[^\\p{L}])' + word.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '(?=$|[^\\p{L}])', 'iu'), hits = [];
    for (var i = 0; i < S.leaves.length * 2; i++) { var sd = side(i); if (sd && (re.test(sd.t) || re.test(scanText(sd)))) hits.push(i); }
    var others = hits.filter(function (i) { return i !== here; });
    if (!others.length) { pop.hidden = true; return; }
    var prev = others.filter(function (i) { return i < here; }).pop(), next = others.filter(function (i) { return i > here; })[0];
    pop.innerHTML = '<b></b><span>on ' + others.length + ' other page' + (others.length > 1 ? 's' : '') + '</span>' +
      (hits[0] !== here ? '<button class="tb" data-ngo="' + hits[0] + '">First: p. ' + (hits[0] + 1) + '</button>' : '') +
      (prev != null && prev !== hits[0] ? '<button class="tb" data-ngo="' + prev + '">‹ p. ' + (prev + 1) + '</button>' : '') +
      (next != null ? '<button class="tb" data-ngo="' + next + '">p. ' + (next + 1) + ' ›</button>' : '');
    pop.querySelector('b').textContent = word;
    pop.dataset.word = word;
    var r = sel.getRangeAt(0).getBoundingClientRect();
    pop.hidden = false;
    var pw = pop.offsetWidth;
    pop.style.left = clamp(r.left + r.width / 2 - pw / 2, 8, window.innerWidth - pw - 8) + 'px';
    pop.style.top = Math.max(8, r.top - pop.offsetHeight - 10) + 'px';
  }
  $('#namepop').addEventListener('pointerdown', function (e) { e.preventDefault(); }); // keep the selection while tapping
  $('#namepop').addEventListener('click', function (e) {
    var b = e.target.closest('[data-ngo]'); if (!b) return;
    var pop = $('#namepop'); pop.hidden = true;
    markAfterGo = pop.dataset.word;
    blurText(); window.getSelection().removeAllRanges();
    goTo(+b.dataset.ngo);
  });

  /* ---------- Android back button ---------- */
  window.notebookBack = function () {
    if (!$('#viewer').hidden) { closeViewer(); return true; }
    if (!$('#addpop').hidden) { $('#addpop').hidden = true; return true; }
    if (zoom.z !== 1) { resetZoom(); return true; }
    if (!$('#mapper').hidden) { closeMapper(); return true; }
    if (!$('#menu').hidden) { $('#menu').hidden = true; return true; }
    if (open) { closeBook(); return true; }
    return false;
  };
  document.addEventListener('visibilitychange', function () { if (document.hidden) flush(); });

  /* ---------- start ---------- */
  renderBar();
  applyCandle();
  (document.fonts && document.fonts.ready ? document.fonts.ready : Promise.resolve()).then(function () { relayout(true); });
  window.__nb = { S: S, turnPage: turnPage, openBook: openBook, closeBook: closeBook, riffleTo: riffleTo, state: function () { return { mode: mode, open: open, busy: busy, at: S.at, PW: PW, PH: PH }; } };
})();
