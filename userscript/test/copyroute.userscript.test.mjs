import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const scriptPath = path.resolve(import.meta.dirname, '..', 'CopyRoute.user.js');
const scriptSrc = fs.readFileSync(scriptPath, 'utf8');
const cr = require(scriptPath);

test('Userscript metadata and hygiene checks', () => {
  assert.ok(scriptSrc.includes('// ==UserScript=='));
  assert.ok(scriptSrc.includes('// @name         CopyRoute'));
  assert.ok(scriptSrc.includes('// @version      1.2.9'));
  assert.ok(scriptSrc.includes('// @run-at       document-start'));
  assert.ok(scriptSrc.includes('// @inject-into  page'));
  assert.ok(scriptSrc.includes('// @grant        GM_getValue'));
  assert.ok(scriptSrc.includes('// @grant        GM_setValue'));
  assert.ok(scriptSrc.includes('// @grant        GM.getValue'));
  assert.ok(scriptSrc.includes('// @grant        GM.setValue'));
  assert.ok(scriptSrc.includes('// @grant        unsafeWindow'));
  assert.ok(!scriptSrc.includes('@noframes'), 'Should not set @noframes so iframes receive geo/filter hooks');
  assert.ok(!scriptSrc.includes('！'), 'No fullwidth exclamation marks in UI strings');
  // Closed overlay layers and open-sheet hidden pill checks
  assert.match(scriptSrc, /\.backdrop\{[^}]*pointer-events:none;visibility:hidden/);
  assert.match(scriptSrc, /\.backdrop\.open\{[^}]*pointer-events:auto;visibility:visible/);
  assert.match(scriptSrc, /\.sheet\{[^}]*pointer-events:none;visibility:hidden/);
  assert.match(scriptSrc, /\.hud-wrap\.hidden\{[^}]*pointer-events:none;visibility:hidden/);
  // Performance & iOS Safari polish checks
  assert.ok(!/\.backdrop\.open\{[^}]*backdrop-filter:blur/.test(scriptSrc));
  assert.ok(scriptSrc.includes('max-height:82dvh'));
  assert.ok(scriptSrc.includes('@media(pointer:coarse){.inp,textarea.inp{font-size:16px}}'));
  assert.ok(scriptSrc.includes('translate3d('));
  // Crisp inline SVG icons instead of broken Unicode/text glyphs
  assert.ok(scriptSrc.includes('<svg viewBox="0 0 24 24"'));
  assert.ok(!scriptSrc.includes("? '归' : '真'"));
  assert.ok(!scriptSrc.includes('>⌃<'));
  // Check no emoji ranges in script
  assert.equal(/[\u{1F300}-\u{1FAFF}]/u.test(scriptSrc), false);
});

test('CoordTransform WGS84 <-> GCJ02 <-> BD09 round trips', () => {
  const lat = 41.7652;
  const lon = 123.4143;

  const gcj = cr.CoordTransform.wgs84ToGcj02(lat, lon);
  assert.ok(Math.abs(gcj.lat - lat) > 0.0005);
  assert.ok(Math.abs(gcj.lon - lon) > 0.0005);
  const wgsFromGcj = cr.CoordTransform.gcj02ToWgs84(gcj.lat, gcj.lon);
  assert.ok(Math.abs(wgsFromGcj.lat - lat) < 1e-6);
  assert.ok(Math.abs(wgsFromGcj.lon - lon) < 1e-6);

  const bd = cr.CoordTransform.wgs84ToBd09(lat, lon);
  const wgsFromBd = cr.CoordTransform.bd09ToWgs84(bd.lat, bd.lon);
  assert.ok(Math.abs(wgsFromBd.lat - lat) < 1e-5);
  assert.ok(Math.abs(wgsFromBd.lon - lon) < 1e-5);

  const outside = cr.CoordTransform.convert(37.7749, -122.4194, 'WGS84', 'GCJ02');
  assert.equal(outside.lat, 37.7749);
  assert.equal(outside.lon, -122.4194);
});

test('GeoMath distance, bearing, interpolation, and offset', () => {
  const d = cr.GeoMath.haversineMeters(41.765, 123.414, 41.766, 123.414);
  assert.ok(d > 105 && d < 116, `expected ~111m, got ${d}`);

  const brgNorth = cr.GeoMath.bearingDegrees(41.765, 123.414, 41.766, 123.414);
  assert.ok(brgNorth < 1 || brgNorth > 359);

  const mid = cr.GeoMath.interpolatePoint(
    { lat: 41.0, lon: 123.0, altitude: 10, speedMps: 2, timestampOffsetMs: 0 },
    { lat: 42.0, lon: 124.0, altitude: 20, speedMps: 4, timestampOffsetMs: 1000 },
    0.5
  );
  assert.equal(mid.lat, 41.5);
  assert.equal(mid.lon, 123.5);
  assert.equal(mid.altitude, 15);
  assert.equal(mid.timestampOffsetMs, 500);

  const shifted = cr.GeoMath.offsetMeters(41.765, 123.414, 100, 0);
  const measured = cr.GeoMath.haversineMeters(41.765, 123.414, shifted.lat, shifted.lon);
  assert.ok(Math.abs(measured - 100) < 0.5);
});

test('RouteSerializer parses & exports CopyRoute JSON, GPX, GeoJSON, and plain text', () => {
  const rawTxt = '41.7650, 123.4140\n41.7655, 123.4140\n41.7655, 123.4148';
  const parsedTxt = cr.RouteSerializer.parseRouteText(rawTxt, '测试操场');
  assert.equal(parsedTxt.format, 'COORD_LIST');
  assert.equal(parsedTxt.detail.points.length, 3);
  assert.equal(parsedTxt.detail.summary.name, '测试操场');

  // Auto-swap lon,lat inside China bounds
  const lonLatParsed = cr.RouteSerializer.parseRouteText('123.4140, 41.7650\n123.4145, 41.7655');
  assert.ok(Math.abs(lonLatParsed.detail.points[0].lat - 41.765) < 1e-6);
  assert.ok(Math.abs(lonLatParsed.detail.points[0].lon - 123.414) < 1e-6);

  // Round-trip CopyRoute JSON
  const jsonText = cr.RouteSerializer.exportToJson(parsedTxt.detail);
  const reparsedJson = cr.RouteSerializer.parseRouteText(jsonText);
  assert.equal(reparsedJson.format, 'JSON');
  assert.equal(reparsedJson.detail.points.length, 3);

  // Round-trip GPX
  const gpxText = cr.RouteSerializer.exportToGpx(parsedTxt.detail);
  const reparsedGpx = cr.RouteSerializer.parseRouteText(gpxText);
  assert.equal(reparsedGpx.format, 'GPX');
  assert.equal(reparsedGpx.detail.points.length, 3);
  assert.equal(reparsedGpx.detail.summary.name, '测试操场');

  // GeoJSON FeatureCollection
  const geoJson = JSON.stringify({
    type: 'FeatureCollection',
    features: [{
      type: 'Feature',
      properties: { name: 'GeoJSON 路线' },
      geometry: { type: 'LineString', coordinates: [[123.414, 41.765], [123.415, 41.766]] }
    }]
  });
  const parsedGj = cr.RouteSerializer.parseRouteText(geoJson);
  assert.equal(parsedGj.format, 'GEOJSON');
  assert.equal(parsedGj.detail.summary.name, 'GeoJSON 路线');
  assert.equal(parsedGj.detail.points[0].lat, 41.765);
});

test('PlaybackEngine supports all 5 loop modes, speed fluctuation-free seek, and static pin', () => {
  const sampleRoute = cr.RouteSerializer.parseRouteText('41.7650,123.4140\n41.7660,123.4140', 'LoopTest').detail;
  const eng = cr.PlaybackEngine.create({ fixedSpeedMps: 50.0, speedFluctuation: 0, jitterMeters: 0, loopMode: 'ONCE' });

  eng.loadRoute(sampleRoute, false);
  assert.equal(eng.getSnapshot().status, 'PAUSED');
  eng.play();
  const baseMs = Date.now();
  eng.step(baseMs + 50);
  eng.step(baseMs + 1000);
  eng.step(baseMs + 2500);
  eng.step(baseMs + 4000);
  assert.equal(eng.getSnapshot().status, 'COMPLETED');

  // INFINITE keeps playing past 1 lap
  eng.updateConfig({ loopMode: 'INFINITE' });
  eng.loadRoute(sampleRoute, true);
  const t0 = Date.now();
  eng.step(t0 + 100);
  eng.step(t0 + 1500);
  eng.step(t0 + 3000);
  assert.equal(eng.getSnapshot().status, 'PLAYING');
  assert.ok(eng.getSnapshot().lap >= 2);

  // PING_PONG_INFINITE reverses direction
  eng.updateConfig({ loopMode: 'PING_PONG_INFINITE' });
  eng.loadRoute(sampleRoute, true);
  const t1 = Date.now();
  eng.step(t1 + 100);
  eng.step(t1 + 1500);
  eng.step(t1 + 2900);
  assert.equal(eng.getSnapshot().direction, -1);

  // Seek and Static Pin
  eng.seekProgress(0.5);
  assert.ok(Math.abs(eng.getSnapshot().progress - 0.5) < 0.01);
  eng.setStaticPin(41.7652, 123.4143, 'WGS84');
  const pinLoc = eng.getVirtualLocationState();
  assert.equal(pinLoc.source, 'STATIC_PIN');
  assert.equal(pinLoc.wgsLat, 41.7652);
});

test('RealLocationPassthrough bidirectional equal-speed pursuit and auto-resume', () => {
  const sampleRoute = cr.RouteSerializer.parseRouteText('41.7650,123.4140\n41.7660,123.4140', 'Pursuit').detail;
  const eng = cr.PlaybackEngine.create({ fixedSpeedMps: 10.0, speedFluctuation: 0, jitterMeters: 0 });
  eng.loadRoute(sampleRoute, true);

  const pt = cr.RealLocationPassthrough.create(eng);
  pt.updateRealFix(41.76527, 123.4140, 6, 40, 1.5, 0); // ~30m north
  pt.enableRealLocation();
  assert.equal(eng.getSnapshot().status, 'PAUSED');
  assert.equal(pt.getState().phase, 'TRANSITING_TO_REAL');
  assert.equal(pt.getState().willResumeOnArrival, true);

  let now = Date.now();
  for (let i = 0; i < 6; i++) {
    now += 1000;
    pt.tick(now);
  }
  assert.equal(pt.getState().phase, 'REAL_LIVE');

  // Move real fix and switch back with autoPlayOnArrival=true
  pt.updateRealFix(41.76545, 123.4140, 6, 40, 1.5, 0); // ~50m away
  pt.returnToSimulated(true);
  assert.equal(pt.getState().phase, 'RETURNING_TO_SIM');
  assert.equal(pt.getState().willResumeOnArrival, true);
  for (let i = 0; i < 8; i++) {
    now += 1000;
    pt.tick(now);
  }
  assert.equal(pt.getState().phase, 'INACTIVE');
  assert.equal(eng.getSnapshot().status, 'PLAYING');

  // Even if paused before entering real location, returnToSimulated(true) auto-resumes on arrival
  eng.pause();
  pt.updateRealFix(41.76527, 123.4140, 6, 40, 1.5, 0);
  pt.enableRealLocation();
  for (let i = 0; i < 6; i++) {
    now += 1000;
    pt.tick(now);
  }
  assert.equal(pt.getState().phase, 'REAL_LIVE');
  pt.returnToSimulated(false);
  assert.equal(pt.getState().willResumeOnArrival, false);
  pt.setResumeOnArrival(true);
  assert.equal(pt.getState().willResumeOnArrival, true);
  for (let i = 0; i < 6; i++) {
    now += 1000;
    pt.tick(now);
  }
  assert.equal(pt.getState().phase, 'INACTIVE');
  assert.equal(eng.getSnapshot().status, 'PLAYING');

  // disable() immediately exits real-location mode and clears stale realTargetWgs
  pt.enableRealLocation();
  assert.equal(pt.getState().isUsingRealLocation, true);
  assert.equal(pt.getState().hasRealFix, false);
  pt.disable();
  assert.equal(pt.getState().phase, 'INACTIVE');
  assert.equal(pt.getState().hasRealFix, false);

  // Coarse accuracy (>200m) is rejected when no prior fix exists and sets realFixError
  pt.enableRealLocation();
  pt.updateRealFix(41.7690, 123.4200, 350, 40, 0, 0);
  assert.equal(pt.getState().hasRealFix, false);
  assert.ok(pt.getState().realFixError.includes('350m'));

  // Sudden GPS jump (>15m) during REAL_LIVE steps smoothly instead of teleporting in 1 tick
  pt.disable();
  eng.stop();
  const ptNoSim = cr.RealLocationPassthrough.create(cr.PlaybackEngine.create({ fixedSpeedMps: 5.0, speedFluctuation: 0, jitterMeters: 0 }));
  ptNoSim.enableRealLocation();
  ptNoSim.updateRealFix(41.7650, 123.4140, 8, 40, 0, 0);
  assert.equal(ptNoSim.getState().phase, 'REAL_LIVE');
  assert.equal(ptNoSim.getState().hasRealFix, true);
  ptNoSim.updateRealFix(41.7662, 123.4140, 8, 40, 0, 0); // ~133m jump
  now += 1000;
  const stepped = ptNoSim.tick(now);
  assert.ok(stepped.currentWgs.lat < 41.7652, 'REAL_LIVE sudden GPS jump must step smoothly');
});

test('NeuRunFilterEngine URL gate, JSON.parse hook, minKeepPerZone=2 guard, and Vuex hooks', () => {
  let storeCommittedPayload = null;
  const fakeStore = {
    commit(type, payload) { storeCommittedPayload = payload; },
    dispatch(type, payload) { return payload; },
    state: {}
  };
  const fakeRoot = {
    location: { href: 'https://webvpn.neu.edu.cn/https/77726476/bdlp_h5_fitness_test/index.html' },
    JSON: { parse: JSON.parse },
    setInterval: () => 0,
    clearInterval: () => {},
    getApp: () => ({ $vm: { $store: fakeStore, $children: [] } })
  };

  const rf = cr.createRunFilterEngine(fakeRoot, { enabled: true, excludedIds: [9, 10], minKeepPerZone: 2 }, (fn) => fn);
  const raw = JSON.stringify({
    run_zone_name: '南湖校区五五体育场',
    point_list: [
      { vena_point_id: 9, address: '五五北' },
      { vena_point_id: 10, address: '五五东北' },
      { vena_point_id: 11, address: '五五东南' },
      { vena_point_id: 12, address: '五五南' },
      { vena_point_id: 99, address: '五五临时加测点' }
    ]
  });
  const parsed = fakeRoot.JSON.parse(raw);
  assert.deepEqual(parsed.point_list.map((p) => p.vena_point_id), [11, 12, 99]);

  // Now protect minKeepPerZone=2: list has 3 items, excluding 2 would drop to 1 (< 2)
  const rawProtected = JSON.stringify({
    point_list: [
      { vena_point_id: 9, address: '五五北' },
      { vena_point_id: 10, address: '五五东北' },
      { vena_point_id: 11, address: '五五东南' }
    ]
  });
  const blockedParsed = fakeRoot.JSON.parse(rawProtected);
  assert.equal(blockedParsed.point_list.length, 3);

  const tel = rf.getTelemetry();
  assert.equal(tel.activeOnPage, true);
  assert.equal(tel.cutCount, 2);
  assert.equal(tel.blockedCount, 2);
  assert.ok(tel.seenPoints.some((p) => p.id === 99));

  // Vuex commit hook
  assert.equal(rf.hookStore(), true);
  fakeStore.commit('SET_POINTS', { point_list: [{ vena_point_id: 9 }, { vena_point_id: 11 }, { vena_point_id: 12 }, { vena_point_id: 88 }] });
  assert.deepEqual(storeCommittedPayload.point_list.map((p) => p.vena_point_id), [11, 12, 88]);

  // Non-NEU URL should NOT mutate JSON.parse
  fakeRoot.location.href = 'https://example.com/other';
  const untouched = fakeRoot.JSON.parse(raw);
  assert.equal(untouched.point_list.length, 5);

  // Circular references, DOM-like nodeType nodes, and _/$ private keys must not throw
  fakeRoot.location.href = 'https://webvpn.neu.edu.cn/bdlp_h5_fitness_test/run';
  const circular = { _private: { vena_point_id: 9 }, $el: { nodeType: 1, vena_point_id: 9 }, point_list: [{ vena_point_id: 9 }, { vena_point_id: 11 }, { vena_point_id: 12 }] };
  circular.self = circular;
  fakeStore.commit('CIRCULAR', circular);
  assert.deepEqual(circular.point_list.map((p) => p.vena_point_id), [11, 12]);
  assert.equal(circular._private.vena_point_id, 9);
  assert.equal(circular.$el.vena_point_id, 9);
});

test('GeoShim hooks geolocation, masks native toString, and enforces jump bridge', () => {
  const timers = [];
  const fakeGeo = {
    getCurrentPosition: function getCurrentPosition() {},
    watchPosition: function watchPosition() { return 777; },
    clearWatch: function clearWatch() {}
  };
  const fakeRoot = {
    navigator: { geolocation: fakeGeo, permissions: { query: async () => ({ state: 'prompt' }) } },
    setTimeout: (fn, ms) => { const id = timers.length + 1; timers.push({ fn, ms }); return id; },
    clearTimeout: () => {},
    setInterval: () => 1,
    clearInterval: () => {}
  };

  const shim = cr.createGeoShim(fakeRoot);
  assert.ok(fakeRoot.navigator.geolocation.getCurrentPosition.toString().includes('[native code]'));

  const deliveries = [];
  shim.pushLocationState({ active: true, spoofEnabled: true, useRealLocation: false, latitude: 41.765, longitude: 123.414, speed: 3.0 });
  const wid = fakeRoot.navigator.geolocation.watchPosition((pos) => deliveries.push(pos.coords));
  // Flush queued initial timer
  timers.forEach((t) => t.fn());
  assert.equal(deliveries.length, 1);
  assert.equal(deliveries[0].latitude, 41.765);

  fakeRoot.navigator.geolocation.clearWatch(wid);
  assert.equal(shim.getWatcherCount(), 0);
});

test('installMainWorldCore breaks out across Isolated World and patches prototype without window.Geolocation (WebKit Safari)', () => {
  const listeners = new Map();
  const acks = [];
  const doc = {
    hidden: false,
    addEventListener: (type, fn) => {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    dispatchEvent: (ev) => {
      const list = listeners.get(ev.type) || [];
      list.forEach((fn) => fn(ev));
    }
  };
  const timers = [];
  const proto = {
    get floorLevel() { throw new TypeError('Illegal invocation'); },
    getCurrentPosition(ok) { ok({ coords: { latitude: 41.7623, longitude: 123.4126, accuracy: 10 }, timestamp: 1 }); },
    watchPosition() { return 99; },
    clearWatch() {}
  };
  const geoInstance = Object.create(proto);
  const origOpen = function open() {};
  function nativeFetch(url) { return Promise.resolve({ ok: true, url }); }
  const fakeWin = {
    document: doc,
    location: { href: 'https://webvpn.neu.edu.cn/bdlp_h5_fitness_test/run' },
    navigator: { geolocation: geoInstance, permissions: { query: async () => ({ state: 'prompt' }) } },
    GeolocationCoordinates: { prototype: proto },
    XMLHttpRequest: { prototype: { open: origOpen } },
    JSON: { parse: JSON.parse },
    fetch: nativeFetch,
    setTimeout: (fn) => { timers.push(fn); return timers.length; },
    clearTimeout: () => {},
    setInterval: () => 1,
    clearInterval: () => {},
    CustomEvent: class { constructor(t, init) { this.type = t; this.detail = init?.detail; } }
  };

  doc.addEventListener('test_ch:ack', (ev) => acks.push(JSON.parse(ev.detail)));

  // Deserialize with Function constructor just like inline <script> injection to guarantee ZERO outer closure leaks!
  const origFnProtoToStr = Function.prototype.toString;
  const serialized = new Function('return (' + cr.installMainWorldCore.toString() + ')')();
  serialized(fakeWin, 'test_ch', { spoofEnabled: true }, { enabled: true, excludedIds: [9], minKeepPerZone: 2 });

  // Global Function.prototype.toString must NOT be overwritten (preserves Safari JSC / AMap WebWorkers)
  assert.equal(Function.prototype.toString, origFnProtoToStr);
  assert.ok(acks.length >= 1 && acks[0].ok === true);
  assert.ok(geoInstance.watchPosition.toString().includes('[native code]'));
  assert.ok(proto.watchPosition.toString().includes('[native code]'));

  // XHR.open and window.fetch must remain completely untouched for AMap & WebVPN compatibility
  assert.equal(fakeWin.XMLHttpRequest.prototype.open, origOpen);
  assert.equal(fakeWin.fetch, nativeFetch);

  // When no active route is pushed yet, getCurrentPosition passes through to native GPS
  let passiveFix = null;
  geoInstance.getCurrentPosition((p) => { passiveFix = p; });
  assert.equal(passiveFix.coords.latitude, 41.7623);

  const fixes = [];
  geoInstance.watchPosition((pos) => fixes.push(pos));
  doc.dispatchEvent(new fakeWin.CustomEvent('test_ch:push_loc', {
    detail: JSON.stringify({ active: true, spoofEnabled: true, useRealLocation: false, latitude: 41.7632, longitude: 123.4083, speed: 2.8 })
  }));
  assert.equal(fixes.length, 1);
  // Plain object copy must never trigger WebKit prototype getter Illegal invocation
  const cloned = Object.assign({}, fixes[0].coords);
  assert.equal(cloned.latitude, 41.7632);
  assert.ok(acks[acks.length - 1].deliverCount >= 0);
  doc.dispatchEvent(new fakeWin.CustomEvent('test_ch:ping'));
  assert.equal(acks[acks.length - 1].deliverCount, 1);

  // Verify NEU RunFilter JSON.parse inside isolated serialized core & circular safety on vm.$data
  const parsed = fakeWin.JSON.parse(JSON.stringify({ point_list: [{ vena_point_id: 9 }, { vena_point_id: 10 }, { vena_point_id: 11 }] }));
  assert.deepEqual(parsed.point_list.map((p) => p.vena_point_id), [10, 11]);

  const vmData = {
    $el: { nodeType: 1 },
    _internal: { list: [{ vena_point_id: 9 }] },
    point_list: [{ vena_point_id: 9 }, { vena_point_id: 10 }, { vena_point_id: 11 }]
  };
  vmData.self = vmData;
  fakeWin.getApp = () => ({ $vm: { $data: vmData, $children: [] } });
  fakeWin.document.dispatchEvent(new fakeWin.CustomEvent('test_ch:push_rf', {
    detail: JSON.stringify({ enabled: true, excludedIds: [9], minKeepPerZone: 2 })
  }));
  assert.deepEqual(vmData.point_list.map((p) => p.vena_point_id), [10, 11]);
});

test('installMainWorldCore clamps pause dtSec jump guard, guards getCurrentPosition, and retries native GPS watch', () => {
  const listeners = new Map();
  const realFixes = [];
  const realErrors = [];
  const doc = {
    hidden: false,
    addEventListener: (type, fn) => {
      if (!listeners.has(type)) listeners.set(type, []);
      listeners.get(type).push(fn);
    },
    dispatchEvent: (ev) => {
      const list = listeners.get(ev.type) || [];
      list.forEach((fn) => fn(ev));
    }
  };
  let nextIv = 1;
  const intervals = new Map();
  const timeouts = [];
  const watchOpts = [];
  const watchErrCbs = [];
  let kickCount = 0;

  const origRealNow = Date.now;
  let fakeNow = 1700000000000;
  Date.now = () => fakeNow;
  try {
    const proto = {
      getCurrentPosition(ok, err, opts) {
        if (opts && opts.maximumAge === 0) {
          kickCount++;
          ok({ coords: { latitude: 41.7623, longitude: 123.4126, accuracy: 8 }, timestamp: fakeNow });
        } else if (ok) {
          ok({ coords: { latitude: 41.7623, longitude: 123.4126, accuracy: 10 }, timestamp: fakeNow });
        }
      },
      watchPosition(ok, err, opts) {
        watchOpts.push(opts);
        watchErrCbs.push(err);
        return watchOpts.length;
      },
      clearWatch() {}
    };
    const geoInstance = Object.create(proto);
    const fakeWin = {
      document: doc,
      location: { href: 'https://webvpn.neu.edu.cn/bdlp_h5_fitness_test/run' },
      navigator: { geolocation: geoInstance },
      setTimeout: (fn) => { timeouts.push(fn); return timeouts.length; },
      clearTimeout: () => {},
      setInterval: (fn) => { const id = nextIv++; intervals.set(id, fn); return id; },
      clearInterval: (id) => { intervals.delete(id); },
      CustomEvent: class { constructor(t, init) { this.type = t; this.detail = init?.detail; } }
    };

    doc.addEventListener('jg_ch:real_fix', (ev) => realFixes.push(JSON.parse(ev.detail)));
    doc.addEventListener('jg_ch:real_fix_err', (ev) => realErrors.push(JSON.parse(ev.detail)));

    const serialized = new Function('return (' + cr.installMainWorldCore.toString() + ')')();
    serialized(fakeWin, 'jg_ch', { spoofEnabled: true }, { enabled: false });

    const delivered = [];
    geoInstance.watchPosition((p) => delivered.push(p));
    doc.dispatchEvent(new fakeWin.CustomEvent('jg_ch:push_loc', {
      detail: JSON.stringify({ active: true, spoofEnabled: true, useRealLocation: false, latitude: 41.7630, longitude: 123.4100, speed: 2.8 })
    }));
    assert.equal(delivered.length, 1);

    // Simulate 30s background pause then sudden 120m jump -> must NOT teleport in 1 callback
    fakeNow += 30000;
    doc.dispatchEvent(new fakeWin.CustomEvent('jg_ch:push_loc', {
      detail: JSON.stringify({ active: true, spoofEnabled: true, useRealLocation: false, latitude: 41.7641, longitude: 123.4100, speed: 2.8 })
    }));
    assert.equal(delivered.length, 1, '120m jump after 30s pause must enter bridge instead of teleporting');

    // getCurrentPosition must also not teleport ahead to 41.7641 while lastDelivered is at 41.7630
    let gcPos = null;
    geoInstance.getCurrentPosition((p) => { gcPos = p; });
    timeouts.slice(-1).forEach((fn) => fn());
    assert.ok(gcPos && gcPos.coords.latitude < 41.7632);

    // Step bridge interval (last registered interval after NEU rfIv) to verify smooth progression
    const bridgeFns = Array.from(intervals.values());
    assert.ok(bridgeFns.length >= 1);
    bridgeFns[bridgeFns.length - 1]();
    assert.equal(delivered.length, 2);
    assert.ok(delivered[1].coords.latitude > 41.7630 && delivered[1].coords.latitude < 41.7632);

    // startWatch kick-starts immediate fix + retries with standard accuracy on timeout (code 3)
    const baseWatchCount = watchOpts.length;
    doc.dispatchEvent(new fakeWin.CustomEvent('jg_ch:native_ctrl', { detail: JSON.stringify({ cmd: 'startWatch' }) }));
    assert.equal(kickCount, 1);
    assert.equal(realFixes.length, 1);
    assert.equal(watchOpts.length, baseWatchCount + 1);
    assert.equal(watchOpts[baseWatchCount].enableHighAccuracy, true);
    watchErrCbs[baseWatchCount]({ code: 3 });
    assert.equal(realErrors.length, 1);
    assert.equal(watchOpts.length, baseWatchCount + 2);
    assert.equal(watchOpts[baseWatchCount + 1].enableHighAccuracy, false);
  } finally {
    Date.now = origRealNow;
  }
});
