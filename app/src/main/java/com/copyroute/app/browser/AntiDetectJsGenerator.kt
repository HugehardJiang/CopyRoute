package com.copyroute.app.browser

import com.copyroute.app.geo.CoordTransform
import com.copyroute.app.model.AntiDetectProfile
import com.copyroute.app.model.CoordinateSystem
import com.copyroute.app.model.NeuRunFilterCatalog
import com.copyroute.app.model.RunFilterConfig
import com.copyroute.app.model.SensorFrame
import com.copyroute.app.model.VirtualLocationState
import com.copyroute.app.model.VirtualSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.PI

/**
 * Browser-level anti-detection toggles that complement [AntiDetectProfile].
 */
data class BrowserAntiDetectOptions(
    val spoofEnabled: Boolean = true,
    val useRealLocation: Boolean = false,
    val targetCoordSystem: CoordinateSystem = CoordinateSystem.WGS84,
    val injectSensorMock: Boolean = true,
    val blockWebRtcLocalIp: Boolean = true,
    val stripWebViewUa: Boolean = true,
    val desktopMode: Boolean = false,
    val customUserAgent: String = "",
    val runFilter: RunFilterConfig = RunFilterConfig()
)

@Serializable
internal data class JsRunFilterPayload(
    val enabled: Boolean = true,
    val excludedIds: List<Int> = emptyList(),
    val minKeepPerZone: Int = 0
)

@Serializable
internal data class JsSensorPayload(
    val accelX: Double = 0.0,
    val accelY: Double = 0.0,
    val accelZ: Double = 9.81,
    val accelNoGravX: Double = 0.0,
    val accelNoGravY: Double = 0.0,
    val accelNoGravZ: Double = 0.0,
    val gyroX: Double = 0.0,
    val gyroY: Double = 0.0,
    val gyroZ: Double = 0.0,
    val rotAlphaDeg: Double = 0.0,
    val rotBetaDeg: Double = 0.0,
    val rotGammaDeg: Double = 0.0,
    val alpha: Double = 0.0,
    val beta: Double = 22.0,
    val gamma: Double = 0.0,
    val magX: Double = 0.0,
    val magY: Double = 25.0,
    val magZ: Double = -40.0,
    val timestamp: Long = 0L
)

@Serializable
internal data class JsVirtualPayload(
    val active: Boolean = false,
    val spoofEnabled: Boolean = true,
    val useRealLocation: Boolean = false,
    val coordSystem: String = CoordinateSystem.WGS84.name,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitude: Double? = null,
    val accuracy: Double = 8.0,
    val altitudeAccuracy: Double? = null,
    val heading: Double? = null,
    val speed: Double = 0.0,
    val bearing: Double = 0.0,
    val timestamp: Long = 0L,
    val isMoving: Boolean = false,
    val sensorEnabled: Boolean = true,
    val blockWebRtcLocalIp: Boolean = true,
    val desktopMode: Boolean = false,
    val sensor: JsSensorPayload = JsSensorPayload(),
    val runFilter: JsRunFilterPayload = JsRunFilterPayload()
)

/**
 * Generates a self-contained, idempotent document-start JavaScript shim and live update
 * snippets for spoofing Web Geolocation, Permissions, DeviceMotion/Orientation, Generic
 * Sensor APIs, WebRTC local-IP candidates, and same-origin iframes.
 */
object AntiDetectJsGenerator {

    const val RUN_FILTER_DUMP_JS =
        "(function(){try{return typeof window.__copyRouteRunFilterDump==='function'?JSON.stringify(window.__copyRouteRunFilterDump()):'';}catch(e){return '';}})()"

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * Resolves the output coordinates for [targetSystem] from canonical WGS-84 coordinates.
     */
    fun resolveCoordinates(
        location: VirtualLocationState,
        targetSystem: CoordinateSystem
    ): Pair<Double, Double> {
        if (location.wgs84Lat == 0.0 && location.wgs84Lon == 0.0) {
            val existing = location.latLonFor(targetSystem)
            if (existing.first != 0.0 || existing.second != 0.0) {
                return existing
            }
        }
        return CoordTransform.convert(
            lat = location.wgs84Lat,
            lon = location.wgs84Lon,
            from = CoordinateSystem.WGS84,
            to = targetSystem
        )
    }

    /**
     * Builds the full idempotent document-start injection script.
     */
    fun buildInjectionScript(
        initialLocation: VirtualLocationState?,
        profile: AntiDetectProfile,
        options: BrowserAntiDetectOptions = BrowserAntiDetectOptions()
    ): String {
        val payloadJson = encodePayloadJson(initialLocation, profile, options)
        return buildShimTemplate(payloadJson)
    }

    /**
     * Builds a lightweight live-update JS call pushed on every playback tick.
     */
    fun buildUpdateCall(
        location: VirtualLocationState?,
        profile: AntiDetectProfile,
        options: BrowserAntiDetectOptions = BrowserAntiDetectOptions()
    ): String {
        val payloadJson = encodePayloadJson(location, profile, options)
        return "if (typeof window.__copyRoutePush === 'function') { window.__copyRoutePush($payloadJson); }"
    }

    /**
     * Builds a lightweight live-update JS call to push NEU RunFilter configuration changes.
     */
    fun buildRunFilterUpdateCall(config: RunFilterConfig): String {
        val payload = JsRunFilterPayload(
            enabled = config.enabled,
            excludedIds = NeuRunFilterCatalog.sanitizeIds(config.excludedIds),
            minKeepPerZone = config.minKeepPerZone.coerceIn(0, 2)
        )
        val payloadJson = escapeForInlineScript(json.encodeToString(payload))
        return "if (typeof window.__copyRoutePushRunFilter === 'function') { window.__copyRoutePushRunFilter($payloadJson); }"
    }

    internal fun buildPayload(
        location: VirtualLocationState?,
        profile: AntiDetectProfile,
        options: BrowserAntiDetectOptions = BrowserAntiDetectOptions()
    ): JsVirtualPayload {
        val sensorEnabled = options.injectSensorMock && profile.sensorSimulationEnabled
        val rfPayload = JsRunFilterPayload(
            enabled = options.runFilter.enabled,
            excludedIds = NeuRunFilterCatalog.sanitizeIds(options.runFilter.excludedIds),
            minKeepPerZone = options.runFilter.minKeepPerZone.coerceIn(0, 2)
        )
        if (location == null || !location.active || !options.spoofEnabled) {
            return JsVirtualPayload(
                active = false,
                spoofEnabled = options.spoofEnabled,
                useRealLocation = options.useRealLocation,
                coordSystem = options.targetCoordSystem.name,
                timestamp = System.currentTimeMillis(),
                sensorEnabled = sensorEnabled,
                blockWebRtcLocalIp = options.blockWebRtcLocalIp,
                desktopMode = options.desktopMode,
                sensor = buildSensorPayload(SensorFrame(), 0f),
                runFilter = rfPayload
            )
        }

        val (lat, lon) = resolveCoordinates(location, options.targetCoordSystem)
        val normBearing = normalizeBearing(location.bearingDeg)
        val speed = location.speedMps.toDouble().coerceAtLeast(0.0)
        val isMoving = location.source == VirtualSource.PLAYBACK && speed > 0.05
        val accuracy = location.accuracy.toDouble().coerceIn(1.0, 200.0)
        val timestamp = if (location.source == VirtualSource.PLAYBACK && location.timestampMs > 0L) {
            location.timestampMs
        } else {
            System.currentTimeMillis()
        }

        return JsVirtualPayload(
            active = true,
            spoofEnabled = options.spoofEnabled,
            useRealLocation = options.useRealLocation,
            coordSystem = options.targetCoordSystem.name,
            latitude = lat,
            longitude = lon,
            altitude = location.altitude,
            accuracy = accuracy,
            altitudeAccuracy = (accuracy * 0.65).coerceIn(1.0, 40.0),
            heading = if (speed > 0.01) normBearing else null,
            speed = speed,
            bearing = normBearing,
            timestamp = timestamp,
            isMoving = isMoving,
            sensorEnabled = sensorEnabled,
            blockWebRtcLocalIp = options.blockWebRtcLocalIp,
            desktopMode = options.desktopMode,
            sensor = buildSensorPayload(location.sensorFrame, normBearing.toFloat(), timestamp),
            runFilter = rfPayload
        )
    }

    internal fun encodePayloadJson(
        location: VirtualLocationState?,
        profile: AntiDetectProfile,
        options: BrowserAntiDetectOptions = BrowserAntiDetectOptions()
    ): String {
        val raw = json.encodeToString(buildPayload(location, profile, options))
        return escapeForInlineScript(raw)
    }

    private fun buildSensorPayload(
        frame: SensorFrame,
        bearingDeg: Float,
        fallbackTimestamp: Long = System.currentTimeMillis()
    ): JsSensorPayload {
        val radToDeg = 180.0 / PI
        val ax = frame.accelX.toDouble()
        val ay = frame.accelY.toDouble()
        val az = frame.accelZ.toDouble()
        val gx = frame.gyroX.toDouble()
        val gy = frame.gyroY.toDouble()
        val gz = frame.gyroZ.toDouble()

        val alpha = (360.0 - normalizeBearing(bearingDeg)) % 360.0
        val beta = (22.0 + (ay * 1.4)).coerceIn(-89.0, 89.0)
        val gamma = (ax * 1.4).coerceIn(-89.0, 89.0)
        val ts = if (frame.timestampMs > 0L) frame.timestampMs else fallbackTimestamp

        return JsSensorPayload(
            accelX = ax,
            accelY = ay,
            accelZ = az,
            accelNoGravX = ax,
            accelNoGravY = ay,
            accelNoGravZ = az - 9.81,
            gyroX = gx,
            gyroY = gy,
            gyroZ = gz,
            rotAlphaDeg = gz * radToDeg,
            rotBetaDeg = gx * radToDeg,
            rotGammaDeg = gy * radToDeg,
            alpha = alpha,
            beta = beta,
            gamma = gamma,
            magX = frame.magX.toDouble(),
            magY = frame.magY.toDouble(),
            magZ = frame.magZ.toDouble(),
            timestamp = ts
        )
    }

    private fun normalizeBearing(bearingDeg: Float): Double {
        if (bearingDeg.isNaN() || bearingDeg.isInfinite()) return 0.0
        val mod = bearingDeg.toDouble() % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    private fun escapeForInlineScript(jsonText: String): String {
        return jsonText
            .replace("</", "<\\/")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")
    }

    private fun buildShimTemplate(initialPayloadJson: String): String {
        return """
(function installCopyRouteShim(root, initialPayload) {
  'use strict';
  var GUARD = '__copyRouteInstalled';
  if (root[GUARD]) {
    if (typeof root.__copyRoutePush === 'function') {
      root.__copyRoutePush(initialPayload);
    }
    return;
  }

  try {
    Object.defineProperty(root, GUARD, {
      value: true,
      configurable: false,
      enumerable: false,
      writable: false
    });
  } catch (e) {
    root[GUARD] = true;
  }

  var state = typeof initialPayload === 'string' ? JSON.parse(initialPayload) : initialPayload;
  var nativeMap = typeof WeakMap === 'function' ? new WeakMap() : null;
  var NATIVE_STALL_TIMEOUT_MS = 5000;
  var MAX_HANDOFF_BRIDGE_SPEED_MPS = 8.0;
  var BRIDGE_TICK_MS = 500;

  function haversineMetersJs(lat1, lon1, lat2, lon2) {
    var R = 6371000;
    var toRad = Math.PI / 180;
    var dLat = (lat2 - lat1) * toRad;
    var dLon = (lon2 - lon1) * toRad;
    var a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
      Math.cos(lat1 * toRad) * Math.cos(lat2 * toRad) *
      Math.sin(dLon / 2) * Math.sin(dLon / 2);
    var c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
    return R * c;
  }

  function maskNative(fn, name) {
    if (typeof fn !== 'function') return fn;
    if (nativeMap) {
      nativeMap.set(fn, 'function ' + (name || fn.name || '') + '() { [native code] }');
    }
    return fn;
  }

  var origFnToString = Function.prototype.toString;
  if (!origFnToString.__copyRouteMasked) {
    var maskedToString = function toString() {
      if (nativeMap && nativeMap.has(this)) {
        return nativeMap.get(this);
      }
      return origFnToString.call(this);
    };
    maskedToString.__copyRouteMasked = true;
    if (nativeMap) {
      nativeMap.set(maskedToString, 'function toString() { [native code] }');
    }
    try {
      Object.defineProperty(Function.prototype, 'toString', {
        value: maskedToString,
        writable: true,
        configurable: true
      });
    } catch (e) {}
  }

  // Headless NEU RunFilter engine (strictly gated to NEU run pages, zero DOM nodes)
  var RF_MAX_DEPTH = 9;
  var RF_BUDGET = 4000;
  var rfLastUrl = '';
  var origJsonParse = root.JSON && typeof root.JSON.parse === 'function' ? root.JSON.parse : null;

  function isNeuRunPage() {
    try {
      var href = String((root.location && root.location.href) || '').toLowerCase();
      return href.indexOf('bdlp_h5_fitness_test') >= 0 || href.indexOf('tybzhtypt') >= 0;
    } catch (e) {
      return false;
    }
  }

  function normalizeRunFilterConfig(raw) {
    var cfg = raw && typeof raw === 'object' ? raw : {};
    var seenIds = Object.create(null);
    var excluded = [];
    if (Array.isArray(cfg.excludedIds)) {
      for (var i = 0; i < cfg.excludedIds.length; i++) {
        var n = parseInt(cfg.excludedIds[i], 10);
        if (!isNaN(n) && n > 0 && !seenIds[n]) {
          seenIds[n] = true;
          excluded.push(n);
        }
      }
    }
    var minKeep = parseInt(cfg.minKeepPerZone, 10);
    if (isNaN(minKeep) || minKeep < 0) minKeep = 0;
    if (minKeep > 2) minKeep = 2;
    return {
      enabled: cfg.enabled !== false,
      excludedIds: excluded,
      minKeepPerZone: minKeep
    };
  }

  function rfConfigsEqual(a, b) {
    var na = normalizeRunFilterConfig(a);
    var nb = normalizeRunFilterConfig(b);
    if (na.enabled !== nb.enabled || na.minKeepPerZone !== nb.minKeepPerZone) return false;
    if (na.excludedIds.length !== nb.excludedIds.length) return false;
    for (var i = 0; i < na.excludedIds.length; i++) {
      if (na.excludedIds[i] !== nb.excludedIds[i]) return false;
    }
    return true;
  }

  var rfConfig = normalizeRunFilterConfig(state && state.runFilter);
  var rfState = {
    zoneName: '',
    cutCount: 0,
    blockedCount: 0,
    lastCutAt: '',
    lastSrc: '',
    lastLivePointCount: null,
    removedMap: Object.create(null),
    removedIds: [],
    seenMap: Object.create(null),
    budget: 0
  };

  function rfResetCounters() {
    rfState.cutCount = 0;
    rfState.blockedCount = 0;
    rfState.lastCutAt = '';
    rfState.lastSrc = '';
    rfState.removedMap = Object.create(null);
    rfState.removedIds = [];
  }

  function rfCanFilter() {
    return isNeuRunPage() && rfConfig.enabled && rfConfig.excludedIds.length > 0;
  }

  function rfIsExcluded(item) {
    if (!item || typeof item !== 'object') return false;
    var v = item.vena_point_id;
    if (v === undefined || v === null || v === '') return false;
    var n = parseInt(v, 10);
    if (isNaN(n) || n <= 0) return false;
    return rfConfig.excludedIds.indexOf(n) >= 0;
  }

  function rfRecordSeen(obj) {
    if (!obj || typeof obj !== 'object') return;
    var rawId = obj.vena_point_id;
    if (rawId === undefined || rawId === null || rawId === '') return;
    var idNum = parseInt(rawId, 10);
    if (isNaN(idNum) || idNum <= 0) return;
    var key = String(idNum);
    var prev = rfState.seenMap[key];
    var addr = String(obj.address || obj.name || obj.point_name || (prev && prev.address) || '');
    var jw = String(obj.jingwei || (prev && prev.jingwei) || '');
    if (!prev || (!prev.address && addr) || (!prev.jingwei && jw)) {
      rfState.seenMap[key] = { id: idNum, address: addr, jingwei: jw };
    }
  }

  function rfDeep(o, d, allowMutate) {
    if (!o || typeof o !== 'object' || d > RF_MAX_DEPTH) return o;
    if (rfState.budget++ > RF_BUDGET) return o;

    if (Array.isArray(o)) {
      var hit = 0;
      for (var j = 0; j < o.length; j++) {
        var it = o[j];
        if (it && typeof it === 'object' && it.vena_point_id != null) {
          rfRecordSeen(it);
        }
        if (allowMutate && rfIsExcluded(it)) {
          hit++;
        }
      }
      if (allowMutate && hit > 0 && rfConfig.minKeepPerZone > 0 && (o.length - hit) < rfConfig.minKeepPerZone) {
        rfState.blockedCount += hit;
        for (var b = 0; b < o.length; b++) {
          rfDeep(o[b], d + 1, allowMutate);
        }
        return o;
      }
      if (allowMutate && hit > 0) {
        for (var i = o.length - 1; i >= 0; i--) {
          var item = o[i];
          if (rfIsExcluded(item)) {
            var exId = parseInt(item.vena_point_id, 10);
            if (!isNaN(exId) && !rfState.removedMap[exId]) {
              rfState.removedMap[exId] = true;
              rfState.removedIds.push(exId);
            }
            o.splice(i, 1);
            rfState.cutCount++;
            rfState.lastCutAt = new Date().toTimeString().slice(0, 8);
            continue;
          }
          rfDeep(item, d + 1, allowMutate);
        }
      } else {
        for (var k = 0; k < o.length; k++) {
          rfDeep(o[k], d + 1, allowMutate);
        }
      }
      return o;
    }

    rfRecordSeen(o);
    if (!rfState.zoneName && o.run_zone_name) {
      rfState.zoneName = String(o.run_zone_name);
    }
    for (var prop in o) {
      if (prop === '__ob__') continue;
      var v;
      try { v = o[prop]; } catch (e) { continue; }
      if (v && typeof v === 'object') {
        rfDeep(v, d + 1, allowMutate);
      } else if (typeof v === 'string' && v.indexOf('vena_point_id') >= 0 && origJsonParse) {
        var firstCh = v.charAt(0);
        if (firstCh === '{' || firstCh === '[') {
          try {
            var sub = origJsonParse(v);
            var cutBefore = rfState.cutCount;
            rfDeep(sub, d + 1, allowMutate);
            if (allowMutate && rfState.cutCount !== cutBefore) {
              o[prop] = JSON.stringify(sub);
            }
          } catch (e) {}
        }
      }
    }
    if (o.point_list && Array.isArray(o.point_list)) {
      rfState.lastLivePointCount = o.point_list.length;
    }
    return o;
  }

  function rfPatch(o, srcTag) {
    if (!isNeuRunPage() || !o || typeof o !== 'object') return o;
    var allowMutate = rfCanFilter();
    rfState.budget = 0;
    var before = rfState.cutCount;
    try { rfDeep(o, 0, allowMutate); } catch (e) {}
    if (allowMutate && rfState.cutCount !== before) {
      rfState.lastSrc = srcTag || rfState.lastSrc || 'deep';
    }
    return o;
  }

  function rfHookStore() {
    try {
      if (!isNeuRunPage()) return false;
      var app = typeof root.getApp === 'function' ? root.getApp() : null;
      var vm = app && app.${'$'}vm;
      var store = vm && vm.${'$'}store;
      if (!store) return false;
      if (store.__copyRouteRfHooked) return true;
      var origCommit = store.commit;
      var origDispatch = store.dispatch;
      if (typeof origCommit === 'function') {
        store.commit = maskNative(function commit(type, payload) {
          try {
            if (payload && typeof payload === 'object') {
              rfPatch(payload, 'store.commit');
            }
          } catch (e) {}
          return origCommit.apply(this, arguments);
        }, 'commit');
      }
      if (typeof origDispatch === 'function') {
        store.dispatch = maskNative(function dispatch(type, payload) {
          try {
            if (payload && typeof payload === 'object') {
              rfPatch(payload, 'store.dispatch');
            }
          } catch (e) {}
          return origDispatch.apply(this, arguments);
        }, 'dispatch');
      }
      try {
        Object.defineProperty(store, '__copyRouteRfHooked', {
          value: true,
          enumerable: false,
          configurable: true
        });
      } catch (e) {
        store.__copyRouteRfHooked = true;
      }
      return true;
    } catch (e) {
      return false;
    }
  }

  function rfSyncStorage() {
    try {
      if (!isNeuRunPage() || !root.localStorage || !origJsonParse) return;
      var allowMutate = rfCanFilter();
      for (var i = 0; i < root.localStorage.length; i++) {
        var k = root.localStorage.key(i);
        if (!k || k === 'runfilter.exclude' || k === 'runfilter.off') continue;
        var raw;
        try { raw = root.localStorage.getItem(k); } catch (e) { continue; }
        if (!raw || raw.indexOf('vena_point_id') < 0) continue;
        var obj;
        try { obj = origJsonParse(raw); } catch (e) { continue; }
        var before = rfState.cutCount;
        rfState.budget = 0;
        try { rfDeep(obj, 0, allowMutate); } catch (e) {}
        if (allowMutate && rfState.cutCount !== before) {
          try { root.localStorage.setItem(k, JSON.stringify(obj)); } catch (e) {}
          rfState.lastSrc = rfState.lastSrc || 'storage';
        }
      }
    } catch (e) {}
  }

  function rfSweep() {
    try {
      if (!isNeuRunPage()) return false;
      var app = typeof root.getApp === 'function' ? root.getApp() : null;
      var vm = app && app.${'$'}vm;
      if (!vm) return false;
      try {
        if (vm.${'$'}store && vm.${'$'}store.state) {
          rfPatch(vm.${'$'}store.state, 'store.state');
        }
      } catch (e) {}
      (function walkComp(comp, depth) {
        if (!comp || depth > 8) return;
        try {
          if (comp.${'$'}data) {
            rfPatch(comp.${'$'}data, 'component');
          }
        } catch (e) {}
        var children = comp.${'$'}children || [];
        for (var i = 0; i < children.length; i++) {
          walkComp(children[i], depth + 1);
        }
      })(vm, 0);
      return true;
    } catch (e) {
      return false;
    }
  }

  function applyRunFilterConfig(rawCfg) {
    rfConfig = normalizeRunFilterConfig(rawCfg);
    if (state && typeof state === 'object') {
      state.runFilter = rfConfig;
    }
    rfResetCounters();
    if (isNeuRunPage()) {
      rfHookStore();
      rfSweep();
      rfSyncStorage();
    }
  }

  if (origJsonParse && !origJsonParse.__copyRouteRfHooked) {
    var hookedJsonParse = maskNative(function parse(text, reviver) {
      var res = origJsonParse.apply(this, arguments);
      if (!reviver && isNeuRunPage() && typeof text === 'string' && text.indexOf('vena_point_id') >= 0) {
        rfPatch(res, rfLastUrl || 'JSON.parse');
      }
      return res;
    }, 'parse');
    hookedJsonParse.__copyRouteRfHooked = true;
    try {
      Object.defineProperty(root.JSON, 'parse', {
        value: hookedJsonParse,
        writable: true,
        configurable: true
      });
    } catch (e) {
      try { root.JSON.parse = hookedJsonParse; } catch (e2) {}
    }
  }

  try {
    if (root.XMLHttpRequest && root.XMLHttpRequest.prototype && typeof root.XMLHttpRequest.prototype.open === 'function') {
      var origXhrOpen = root.XMLHttpRequest.prototype.open;
      if (!origXhrOpen.__copyRouteRfHooked) {
        var wrappedXhrOpen = maskNative(function open(method, url) {
          if (isNeuRunPage()) {
            try { rfLastUrl = String(url || '').split('?')[0]; } catch (e) {}
          }
          return origXhrOpen.apply(this, arguments);
        }, 'open');
        wrappedXhrOpen.__copyRouteRfHooked = true;
        Object.defineProperty(root.XMLHttpRequest.prototype, 'open', {
          value: wrappedXhrOpen,
          writable: true,
          configurable: true
        });
      }
    }
  } catch (e) {}

  try {
    if (typeof root.fetch === 'function' && !root.fetch.__copyRouteRfHooked) {
      var origFetch = root.fetch;
      var wrappedFetch = maskNative(function fetch(input) {
        if (isNeuRunPage()) {
          try {
            var reqUrl = input && typeof input === 'object' && input.url ? input.url : input;
            rfLastUrl = String(reqUrl || '').split('?')[0];
          } catch (e) {}
        }
        return origFetch.apply(this, arguments);
      }, 'fetch');
      wrappedFetch.__copyRouteRfHooked = true;
      Object.defineProperty(root, 'fetch', {
        value: wrappedFetch,
        writable: true,
        configurable: true
      });
    }
  } catch (e) {}

  if (isNeuRunPage()) {
    rfSyncStorage();
    rfHookStore();
    var rfTicks = 0;
    var rfIv = root.setInterval(function() {
      rfTicks++;
      try {
        rfHookStore();
        if (!root.document || !root.document.hidden) {
          rfSweep();
        }
        if (rfTicks % 2 === 0) {
          rfSyncStorage();
        }
      } catch (e) {}
      if (rfTicks >= 60) {
        try { root.clearInterval(rfIv); } catch (e) {}
      }
    }, 1000);
  }

  function makeGeoError(code, message) {
    return {
      code: code,
      message: message,
      PERMISSION_DENIED: 1,
      POSITION_UNAVAILABLE: 2,
      TIMEOUT: 3
    };
  }

  function makePosition(st) {
    var coordsProto = root.GeolocationCoordinates && root.GeolocationCoordinates.prototype
      ? root.GeolocationCoordinates.prototype
      : Object.prototype;
    var coords = Object.create(coordsProto);
    var coordsData = {
      latitude: st.latitude,
      longitude: st.longitude,
      altitude: st.altitude,
      accuracy: st.accuracy,
      altitudeAccuracy: st.altitudeAccuracy,
      heading: st.heading,
      speed: st.speed
    };

    Object.keys(coordsData).forEach(function(key) {
      var getter = maskNative(function() { return coordsData[key]; }, 'get ' + key);
      Object.defineProperty(coords, key, {
        get: getter,
        enumerable: true,
        configurable: true
      });
    });

    var coordsToJson = maskNative(function toJSON() {
      return {
        latitude: coordsData.latitude,
        longitude: coordsData.longitude,
        altitude: coordsData.altitude,
        accuracy: coordsData.accuracy,
        altitudeAccuracy: coordsData.altitudeAccuracy,
        heading: coordsData.heading,
        speed: coordsData.speed
      };
    }, 'toJSON');
    Object.defineProperty(coords, 'toJSON', {
      value: coordsToJson,
      enumerable: false,
      configurable: true
    });

    var posProto = root.GeolocationPosition && root.GeolocationPosition.prototype
      ? root.GeolocationPosition.prototype
      : Object.prototype;
    var pos = Object.create(posProto);
    var ts = Date.now();
    Object.defineProperty(pos, 'coords', {
      get: maskNative(function() { return coords; }, 'get coords'),
      enumerable: true,
      configurable: true
    });
    Object.defineProperty(pos, 'timestamp', {
      get: maskNative(function() { return ts; }, 'get timestamp'),
      enumerable: true,
      configurable: true
    });
    Object.defineProperty(pos, 'toJSON', {
      value: maskNative(function toJSON() {
        return { coords: coords.toJSON(), timestamp: ts };
      }, 'toJSON'),
      enumerable: false,
      configurable: true
    });
    return pos;
  }

  var watchers = new Map();
  var pendingOnceWaiters = new Set();
  var nextWatchId = 1;

  function flushPendingWaiters() {
    if (!state || !state.active || !pendingOnceWaiters.size) return;
    var pos = makePosition(state);
    var snapshot = Array.from(pendingOnceWaiters);
    pendingOnceWaiters.clear();
    snapshot.forEach(function(w) {
      if (w.settled) return;
      w.settled = true;
      if (w.timerId !== null) {
        try { root.clearTimeout(w.timerId); } catch (e) {}
      }
      if (typeof w.success === 'function') {
        try {
          w.success(pos);
        } catch (err) {}
      }
    });
  }

  function notifyWatchers(forceUnavailableNotify) {
    var snapshot = Array.from(watchers.entries());
    if (!snapshot.length) return;
    if (state && state.active) {
      var pos = makePosition(state);
      var nowTs = Date.now();
      snapshot.forEach(function(entry) {
        var id = entry[0];
        var w = entry[1];
        if (!watchers.has(id)) return;
        w.notifiedUnavailable = false;
        try {
          if (typeof w.success === 'function') {
            w.success(pos);
            w.lastDeliveredLat = state.latitude;
            w.lastDeliveredLon = state.longitude;
            w.lastDeliveredAt = nowTs;
          }
        } catch (err) {}
      });
    } else if (forceUnavailableNotify) {
      snapshot.forEach(function(entry) {
        var id = entry[0];
        var w = entry[1];
        if (!watchers.has(id) || w.notifiedUnavailable) return;
        w.notifiedUnavailable = true;
        if (typeof w.error === 'function') {
          try {
            w.error(makeGeoError(2, 'Position unavailable'));
          } catch (err) {}
        }
      });
    }
  }

  var origGeoObj = null;
  var origGeoProto = null;
  var origGetCurrentPositionFn = null;
  var origWatchPositionFn = null;
  var origClearWatchFn = null;

  function clearFallbackTimer(w) {
    if (w && w.fallbackTimerId !== null) {
      try { root.clearTimeout(w.fallbackTimerId); } catch (e) {}
      w.fallbackTimerId = null;
    }
  }

  function clearBridgeTimer(w) {
    if (!w) return;
    if (w.bridgeTimerId !== null) {
      try { root.clearInterval(w.bridgeTimerId); } catch (e) {}
      w.bridgeTimerId = null;
    }
    w.pendingBridgeTarget = null;
  }

  function deliverWithJumpGuard(w, rawPos, targetLat, targetLon, isNative) {
    if (!w || !w.activeWatcher || typeof w.success !== 'function') return;
    var now = Date.now();
    if (w.lastDeliveredLat === null || w.lastDeliveredLon === null || !isFinite(targetLat) || !isFinite(targetLon)) {
      clearBridgeTimer(w);
      try {
        w.success(rawPos);
      } catch (err) {}
      w.lastDeliveredLat = isFinite(targetLat) ? targetLat : null;
      w.lastDeliveredLon = isFinite(targetLon) ? targetLon : null;
      w.lastDeliveredAt = now;
      return;
    }

    var dist = haversineMetersJs(w.lastDeliveredLat, w.lastDeliveredLon, targetLat, targetLon);
    var dtSec = Math.max(0.25, (now - w.lastDeliveredAt) / 1000);
    var allowedStep = Math.max(8.0, MAX_HANDOFF_BRIDGE_SPEED_MPS * dtSec);

    if (dist <= allowedStep) {
      clearBridgeTimer(w);
      try {
        w.success(rawPos);
      } catch (err) {}
      w.lastDeliveredLat = targetLat;
      w.lastDeliveredLon = targetLon;
      w.lastDeliveredAt = now;
      return;
    }

    w.pendingBridgeTarget = {
      lat: targetLat,
      lon: targetLon,
      rawPos: rawPos,
      isNative: isNative
    };

    var frac = Math.min(1, allowedStep / dist);
    var stepLat = w.lastDeliveredLat + (targetLat - w.lastDeliveredLat) * frac;
    var stepLon = w.lastDeliveredLon + (targetLon - w.lastDeliveredLon) * frac;
    var rawCoords = rawPos && rawPos.coords ? rawPos.coords : null;
    var bridgedPos = makePosition({
      latitude: stepLat,
      longitude: stepLon,
      altitude: (rawCoords && rawCoords.altitude != null) ? rawCoords.altitude : state.altitude,
      accuracy: (rawCoords && rawCoords.accuracy) ? Math.min(rawCoords.accuracy, 15) : 8,
      altitudeAccuracy: state.altitudeAccuracy,
      heading: (rawCoords && rawCoords.heading != null) ? rawCoords.heading : state.heading,
      speed: Math.min(MAX_HANDOFF_BRIDGE_SPEED_MPS, allowedStep / dtSec)
    });
    try {
      w.success(bridgedPos);
    } catch (err) {}
    w.lastDeliveredLat = stepLat;
    w.lastDeliveredLon = stepLon;
    w.lastDeliveredAt = now;

    if (w.bridgeTimerId === null) {
      w.bridgeTimerId = root.setInterval(function() {
        if (!state || !state.useRealLocation || !w.activeWatcher || !w.pendingBridgeTarget) {
          clearBridgeTimer(w);
          return;
        }
        var tgt = w.pendingBridgeTarget;
        var rem = haversineMetersJs(w.lastDeliveredLat, w.lastDeliveredLon, tgt.lat, tgt.lon);
        var tickStep = MAX_HANDOFF_BRIDGE_SPEED_MPS * (BRIDGE_TICK_MS / 1000);
        if (!isFinite(rem) || rem <= 8.0) {
          if (typeof w.success === 'function') {
            try {
              w.success(tgt.rawPos);
            } catch (err) {}
          }
          w.lastDeliveredLat = tgt.lat;
          w.lastDeliveredLon = tgt.lon;
          w.lastDeliveredAt = Date.now();
          clearBridgeTimer(w);
        } else {
          var stepFrac = Math.min(1, tickStep / rem);
          var nextLat = w.lastDeliveredLat + (tgt.lat - w.lastDeliveredLat) * stepFrac;
          var nextLon = w.lastDeliveredLon + (tgt.lon - w.lastDeliveredLon) * stepFrac;
          var tCoords = tgt.rawPos && tgt.rawPos.coords ? tgt.rawPos.coords : null;
          var tickPos = makePosition({
            latitude: nextLat,
            longitude: nextLon,
            altitude: (tCoords && tCoords.altitude != null) ? tCoords.altitude : state.altitude,
            accuracy: (tCoords && tCoords.accuracy) ? Math.min(tCoords.accuracy, 15) : 8,
            altitudeAccuracy: state.altitudeAccuracy,
            heading: (tCoords && tCoords.heading != null) ? tCoords.heading : state.heading,
            speed: MAX_HANDOFF_BRIDGE_SPEED_MPS
          });
          if (typeof w.success === 'function') {
            try {
              w.success(tickPos);
            } catch (err) {}
          }
          w.lastDeliveredLat = nextLat;
          w.lastDeliveredLon = nextLon;
          w.lastDeliveredAt = Date.now();
        }
      }, BRIDGE_TICK_MS);
    }
  }

  function stopRealWatch(w) {
    if (!w) return;
    clearFallbackTimer(w);
    clearBridgeTimer(w);
    if (w.realId !== null && origGeoObj && origClearWatchFn) {
      try {
        origClearWatchFn.call(origGeoObj, w.realId);
      } catch (e) {}
    }
    w.realId = null;
    w.gotNativeFix = false;
    w.lastNativeFixAt = 0;
  }

  function startRealWatch(w) {
    if (!w || w.realId !== null) return;
    clearFallbackTimer(w);
    w.gotNativeFix = false;
    w.lastNativeFixAt = 0;

    if (origGeoObj && origWatchPositionFn) {
      var onNativePos = function(pos) {
        if (!state || !state.useRealLocation || !w.activeWatcher) return;
        w.gotNativeFix = true;
        w.lastNativeFixAt = Date.now();
        w.notifiedUnavailable = false;
        clearFallbackTimer(w);
        var c = pos && pos.coords ? pos.coords : null;
        deliverWithJumpGuard(w, pos, c ? c.latitude : NaN, c ? c.longitude : NaN, true);
      };
      var onNativeErr = function(err) {
        if (!state || !state.useRealLocation || !w.activeWatcher) return;
        if (state.active) {
          w.notifiedUnavailable = false;
          deliverWithJumpGuard(w, makePosition(state), state.latitude, state.longitude, false);
        } else if (err && err.code === 1) {
          if (typeof w.error === 'function') {
            try {
              w.error(err);
            } catch (cbErr) {}
          }
        }
      };
      try {
        w.realId = origWatchPositionFn.call(origGeoObj, onNativePos, onNativeErr, w.options);
      } catch (e) {
        w.realId = null;
      }
    }

    w.fallbackTimerId = root.setTimeout(function() {
      w.fallbackTimerId = null;
      if (!w.activeWatcher || w.gotNativeFix) return;
      if (state && state.useRealLocation && state.active) {
        w.notifiedUnavailable = false;
        deliverWithJumpGuard(w, makePosition(state), state.latitude, state.longitude, false);
      }
    }, 1200);
  }

  if (state && state.spoofEnabled !== false) {
    var nav = root.navigator;
    origGeoObj = nav && nav.geolocation ? nav.geolocation : null;
    origGeoProto = root.Geolocation && root.Geolocation.prototype ? root.Geolocation.prototype : null;
    origGetCurrentPositionFn = (origGeoProto && typeof origGeoProto.getCurrentPosition === 'function')
      ? origGeoProto.getCurrentPosition
      : (origGeoObj && typeof origGeoObj.getCurrentPosition === 'function' ? origGeoObj.getCurrentPosition : null);
    origWatchPositionFn = (origGeoProto && typeof origGeoProto.watchPosition === 'function')
      ? origGeoProto.watchPosition
      : (origGeoObj && typeof origGeoObj.watchPosition === 'function' ? origGeoObj.watchPosition : null);
    origClearWatchFn = (origGeoProto && typeof origGeoProto.clearWatch === 'function')
      ? origGeoProto.clearWatch
      : (origGeoObj && typeof origGeoObj.clearWatch === 'function' ? origGeoObj.clearWatch : null);

    var geoProto = origGeoProto || Object.prototype;
    var fakeGeo = Object.create(geoProto);

    var getCurrentPositionFn = maskNative(function getCurrentPosition(successCb, errorCb, opts) {
      if (state && state.useRealLocation && origGeoObj && origGetCurrentPositionFn) {
        var success = function(pos) {
          if (state && !state.useRealLocation) {
            if (state.active && typeof successCb === 'function') {
              successCb(makePosition(state));
            } else if (typeof errorCb === 'function') {
              errorCb(makeGeoError(2, 'Position unavailable'));
            }
            return;
          }
          if (typeof successCb === 'function') {
            successCb(pos);
          }
        };
        var fallbackErr = function(err) {
          if (state && state.useRealLocation && state.active) {
            if (typeof successCb === 'function') {
              successCb(makePosition(state));
            }
          } else if (typeof errorCb === 'function') {
            errorCb(err);
          }
        };
        try {
          origGetCurrentPositionFn.call(origGeoObj, success, fallbackErr, opts);
          return;
        } catch (e) {
          if (state && state.useRealLocation && state.active && typeof successCb === 'function') {
            successCb(makePosition(state));
            return;
          }
        }
      }

      if (state && state.active) {
        root.setTimeout(function() {
          if (state && state.active) {
            if (typeof successCb === 'function') {
              successCb(makePosition(state));
            }
          } else {
            if (typeof errorCb === 'function') {
              errorCb(makeGeoError(2, 'Position unavailable'));
            }
          }
        }, 8);
        return;
      }

      var rawTimeout = (opts && typeof opts.timeout === 'number' && isFinite(opts.timeout) && opts.timeout >= 0)
        ? opts.timeout
        : 2500;
      var waitMs = Math.min(rawTimeout, 2500);
      var waiter = {
        success: successCb,
        error: errorCb,
        settled: false,
        timerId: null
      };
      pendingOnceWaiters.add(waiter);
      waiter.timerId = root.setTimeout(function() {
        if (waiter.settled) return;
        waiter.settled = true;
        pendingOnceWaiters.delete(waiter);
        if (state && state.active) {
          if (typeof waiter.success === 'function') {
            try {
              waiter.success(makePosition(state));
            } catch (err) {}
          }
        } else {
          if (typeof waiter.error === 'function') {
            try {
              waiter.error(makeGeoError(2, 'Position unavailable'));
            } catch (err) {}
          }
        }
      }, waitMs);
    }, 'getCurrentPosition');

    var watchPositionFn = maskNative(function watchPosition(successCb, errorCb, opts) {
      var id = nextWatchId++;
      var w = {
        success: successCb,
        error: errorCb,
        options: opts,
        notifiedUnavailable: false,
        realId: null,
        gotNativeFix: false,
        lastNativeFixAt: 0,
        lastDeliveredLat: null,
        lastDeliveredLon: null,
        lastDeliveredAt: 0,
        bridgeTimerId: null,
        pendingBridgeTarget: null,
        activeWatcher: true,
        fallbackTimerId: null
      };
      watchers.set(id, w);
      if (state && state.useRealLocation) {
        startRealWatch(w);
        return id;
      }
      root.setTimeout(function() {
        if (!watchers.has(id)) return;
        if (state && state.useRealLocation) return;
        if (state && state.active) {
          var currentActive = watchers.get(id);
          if (typeof successCb === 'function') {
            successCb(makePosition(state));
            if (currentActive) {
              currentActive.lastDeliveredLat = state.latitude;
              currentActive.lastDeliveredLon = state.longitude;
              currentActive.lastDeliveredAt = Date.now();
            }
          }
        } else {
          var current = watchers.get(id);
          if (current && !current.notifiedUnavailable) {
            current.notifiedUnavailable = true;
            if (typeof errorCb === 'function') {
              errorCb(makeGeoError(2, 'Position unavailable'));
            }
          }
        }
      }, 12);
      return id;
    }, 'watchPosition');

    var clearWatchFn = maskNative(function clearWatch(id) {
      var w = watchers.get(id);
      if (w) {
        w.activeWatcher = false;
        stopRealWatch(w);
      }
      watchers.delete(id);
    }, 'clearWatch');

    // Layer 1: Patch Geolocation.prototype methods
    if (root.Geolocation && root.Geolocation.prototype) {
      try {
        Object.defineProperties(root.Geolocation.prototype, {
          getCurrentPosition: { value: getCurrentPositionFn, writable: true, configurable: true },
          watchPosition: { value: watchPositionFn, writable: true, configurable: true },
          clearWatch: { value: clearWatchFn, writable: true, configurable: true }
        });
      } catch (e) {}
    }

    // Layer 3a: Own properties on fakeGeo
    Object.defineProperties(fakeGeo, {
      getCurrentPosition: { value: getCurrentPositionFn, writable: false, configurable: false, enumerable: true },
      watchPosition: { value: watchPositionFn, writable: false, configurable: false, enumerable: true },
      clearWatch: { value: clearWatchFn, writable: false, configurable: false, enumerable: true }
    });

    var geoGetterFn = maskNative(function() { return fakeGeo; }, 'get geolocation');

    // Layer 2: Patch Navigator.prototype's geolocation getter (when configurable)
    if (root.Navigator && root.Navigator.prototype) {
      try {
        var navGeoDesc = Object.getOwnPropertyDescriptor(root.Navigator.prototype, 'geolocation');
        if (!navGeoDesc || navGeoDesc.configurable !== false) {
          Object.defineProperty(root.Navigator.prototype, 'geolocation', {
            get: geoGetterFn,
            configurable: true,
            enumerable: true
          });
        }
      } catch (e) {}
    }

    // Layer 3b: Patch nav.geolocation own getter (or fallback to patching nav.geolocation directly)
    try {
      Object.defineProperty(nav, 'geolocation', {
        get: geoGetterFn,
        configurable: false,
        enumerable: true
      });
    } catch (e) {
      try {
        if (nav && nav.geolocation) {
          Object.defineProperties(nav.geolocation, {
            getCurrentPosition: { value: getCurrentPositionFn, writable: true, configurable: true },
            watchPosition: { value: watchPositionFn, writable: true, configurable: true },
            clearWatch: { value: clearWatchFn, writable: true, configurable: true }
          });
        }
      } catch (inner) {}
    }

    var makeGrantedPermStatus = function() {
      var statusObj = {
        name: 'geolocation',
        state: 'granted',
        onchange: null,
        addEventListener: maskNative(function addEventListener() {}, 'addEventListener'),
        removeEventListener: maskNative(function removeEventListener() {}, 'removeEventListener'),
        dispatchEvent: maskNative(function dispatchEvent() { return true; }, 'dispatchEvent')
      };
      return statusObj;
    };

    var origPerms = nav.permissions;
    var origQuery = origPerms && typeof origPerms.query === 'function'
      ? origPerms.query.bind(origPerms)
      : null;

    var hookedQuery = maskNative(function query(descriptor) {
      if (descriptor && descriptor.name === 'geolocation') {
        return Promise.resolve(makeGrantedPermStatus());
      }
      if (origQuery) {
        return origQuery(descriptor);
      }
      return Promise.resolve({
        name: descriptor && descriptor.name ? descriptor.name : 'unknown',
        state: 'prompt',
        onchange: null,
        addEventListener: function() {},
        removeEventListener: function() {}
      });
    }, 'query');

    if (origPerms) {
      try {
        Object.defineProperty(origPerms, 'query', {
          value: hookedQuery,
          writable: false,
          configurable: true
        });
      } catch (e) {}
    } else {
      try {
        Object.defineProperty(nav, 'permissions', {
          get: maskNative(function() { return { query: hookedQuery }; }, 'get permissions'),
          configurable: true,
          enumerable: true
        });
      } catch (e) {}
    }
  }

  // Harden navigator.webdriver and userAgentData
  try {
    Object.defineProperty(root.navigator, 'webdriver', {
      get: maskNative(function() { return false; }, 'get webdriver'),
      configurable: true,
      enumerable: true
    });
  } catch (e) {}

  try {
    var uaData = root.navigator.userAgentData;
    if (uaData) {
      var cleanBrands = Array.isArray(uaData.brands)
        ? uaData.brands.map(function(b) {
            if (b && typeof b.brand === 'string' && b.brand.indexOf('WebView') !== -1) {
              return { brand: 'Chromium', version: b.version };
            }
            return b;
          })
        : [];
      var origHighEntropy = typeof uaData.getHighEntropyValues === 'function'
        ? uaData.getHighEntropyValues.bind(uaData)
        : null;
      var safeUaData = {
        brands: cleanBrands,
        mobile: state && state.desktopMode ? false : !!uaData.mobile,
        platform: state && state.desktopMode ? 'Windows' : (uaData.platform || 'Android'),
        toJSON: maskNative(function toJSON() {
          return { brands: cleanBrands, mobile: safeUaData.mobile, platform: safeUaData.platform };
        }, 'toJSON'),
        getHighEntropyValues: maskNative(function getHighEntropyValues(hints) {
          if (!origHighEntropy) {
            return Promise.resolve({ brands: cleanBrands, mobile: safeUaData.mobile, platform: safeUaData.platform });
          }
          return origHighEntropy(hints).then(function(vals) {
            var copy = Object.assign({}, vals);
            copy.brands = cleanBrands;
            if (Array.isArray(copy.fullVersionList)) {
              copy.fullVersionList = copy.fullVersionList.map(function(b) {
                if (b && typeof b.brand === 'string' && b.brand.indexOf('WebView') !== -1) {
                  return { brand: 'Chromium', version: b.version };
                }
                return b;
              });
            }
            copy.mobile = safeUaData.mobile;
            copy.platform = safeUaData.platform;
            return copy;
          });
        }, 'getHighEntropyValues')
      };
      Object.defineProperty(root.navigator, 'userAgentData', {
        get: maskNative(function() { return safeUaData; }, 'get userAgentData'),
        configurable: true,
        enumerable: true
      });
    }
  } catch (e) {}

  // DeviceMotion / DeviceOrientation / Generic Sensor API simulation
  var motionListeners = new Set();
  var orientListeners = new Set();
  var orientAbsListeners = new Set();
  var onMotionHandler = null;
  var onOrientHandler = null;
  var onOrientAbsHandler = null;
  var genericSensors = new Set();

  function sensorActive() {
    return !!(state && state.spoofEnabled !== false && state.sensorEnabled);
  }

  function makeDeviceMotionEvent(s) {
    var accel = { x: s.accelNoGravX, y: s.accelNoGravY, z: s.accelNoGravZ };
    var accelGrav = { x: s.accelX, y: s.accelY, z: s.accelZ };
    var rot = { alpha: s.rotAlphaDeg, beta: s.rotBetaDeg, gamma: s.rotGammaDeg };
    if (typeof root.DeviceMotionEvent === 'function') {
      try {
        return new root.DeviceMotionEvent('devicemotion', {
          acceleration: accel,
          accelerationIncludingGravity: accelGrav,
          rotationRate: rot,
          interval: 16
        });
      } catch (e) {}
    }
    return {
      type: 'devicemotion',
      acceleration: accel,
      accelerationIncludingGravity: accelGrav,
      rotationRate: rot,
      interval: 16,
      timeStamp: Date.now()
    };
  }

  function makeDeviceOrientationEvent(type, s) {
    var Ctor = root.DeviceOrientationEvent;
    if (typeof Ctor === 'function') {
      try {
        return new Ctor(type, {
          alpha: s.alpha,
          beta: s.beta,
          gamma: s.gamma,
          absolute: true
        });
      } catch (e) {}
    }
    return {
      type: type,
      alpha: s.alpha,
      beta: s.beta,
      gamma: s.gamma,
      absolute: true,
      timeStamp: Date.now()
    };
  }

  function invokeEventListener(entry, evt) {
    var fn = entry.listener;
    try {
      if (typeof fn === 'function') {
        fn.call(root, evt);
      } else if (fn && typeof fn.handleEvent === 'function') {
        fn.handleEvent(evt);
      }
    } catch (e) {}
  }

  function dispatchSyntheticSensors() {
    if (!sensorActive() || !state || !state.sensor) return;
    var s = state.sensor;

    if (motionListeners.size > 0 || typeof onMotionHandler === 'function') {
      var mEvt = makeDeviceMotionEvent(s);
      Array.from(motionListeners).forEach(function(entry) {
        if (entry.once) motionListeners.delete(entry);
        invokeEventListener(entry, mEvt);
      });
      if (typeof onMotionHandler === 'function') {
        try { onMotionHandler.call(root, mEvt); } catch (e) {}
      }
    }

    if (orientListeners.size > 0 || typeof onOrientHandler === 'function') {
      var oEvt = makeDeviceOrientationEvent('deviceorientation', s);
      Array.from(orientListeners).forEach(function(entry) {
        if (entry.once) orientListeners.delete(entry);
        invokeEventListener(entry, oEvt);
      });
      if (typeof onOrientHandler === 'function') {
        try { onOrientHandler.call(root, oEvt); } catch (e) {}
      }
    }

    if (orientAbsListeners.size > 0 || typeof onOrientAbsHandler === 'function') {
      var oaEvt = makeDeviceOrientationEvent('deviceorientationabsolute', s);
      Array.from(orientAbsListeners).forEach(function(entry) {
        if (entry.once) orientAbsListeners.delete(entry);
        invokeEventListener(entry, oaEvt);
      });
      if (typeof onOrientAbsHandler === 'function') {
        try { onOrientAbsHandler.call(root, oaEvt); } catch (e) {}
      }
    }

    genericSensors.forEach(function(sensor) {
      if (sensor && sensor.activated) {
        sensor.__pushReading(s);
      }
    });
  }

  function listenerSetFor(type) {
    if (type === 'devicemotion') return motionListeners;
    if (type === 'deviceorientation') return orientListeners;
    if (type === 'deviceorientationabsolute') return orientAbsListeners;
    return null;
  }

  var origAddEvent = root.addEventListener.bind(root);
  var origRemoveEvent = root.removeEventListener.bind(root);

  root.addEventListener = maskNative(function addEventListener(type, listener, options) {
    var targetSet = listenerSetFor(type);
    if (targetSet && sensorActive() && listener) {
      var once = !!(options && typeof options === 'object' && options.once);
      var exists = false;
      targetSet.forEach(function(item) {
        if (item.listener === listener) exists = true;
      });
      if (!exists) {
        targetSet.add({ listener: listener, once: once });
        root.setTimeout(dispatchSyntheticSensors, 16);
      }
      return;
    }
    return origAddEvent(type, listener, options);
  }, 'addEventListener');

  root.removeEventListener = maskNative(function removeEventListener(type, listener, options) {
    var targetSet = listenerSetFor(type);
    if (targetSet && listener) {
      targetSet.forEach(function(item) {
        if (item.listener === listener) targetSet.delete(item);
      });
    }
    return origRemoveEvent(type, listener, options);
  }, 'removeEventListener');

  try {
    Object.defineProperty(root, 'ondevicemotion', {
      get: maskNative(function() { return onMotionHandler; }, 'get ondevicemotion'),
      set: maskNative(function(fn) {
        onMotionHandler = typeof fn === 'function' ? fn : null;
        if (onMotionHandler && sensorActive()) root.setTimeout(dispatchSyntheticSensors, 16);
      }, 'set ondevicemotion'),
      configurable: true
    });
    Object.defineProperty(root, 'ondeviceorientation', {
      get: maskNative(function() { return onOrientHandler; }, 'get ondeviceorientation'),
      set: maskNative(function(fn) {
        onOrientHandler = typeof fn === 'function' ? fn : null;
        if (onOrientHandler && sensorActive()) root.setTimeout(dispatchSyntheticSensors, 16);
      }, 'set ondeviceorientation'),
      configurable: true
    });
    Object.defineProperty(root, 'ondeviceorientationabsolute', {
      get: maskNative(function() { return onOrientAbsHandler; }, 'get ondeviceorientationabsolute'),
      set: maskNative(function(fn) {
        onOrientAbsHandler = typeof fn === 'function' ? fn : null;
        if (onOrientAbsHandler && sensorActive()) root.setTimeout(dispatchSyntheticSensors, 16);
      }, 'set ondeviceorientationabsolute'),
      configurable: true
    });
  } catch (e) {}

  [root.DeviceMotionEvent, root.DeviceOrientationEvent].forEach(function(EvtCtor) {
    if (EvtCtor && typeof EvtCtor.requestPermission === 'function') {
      try {
        EvtCtor.requestPermission = maskNative(function requestPermission() {
          return Promise.resolve('granted');
        }, 'requestPermission');
      } catch (e) {}
    }
  });

  function eulerToQuaternion(alphaDeg, betaDeg, gammaDeg) {
    var degToRad = Math.PI / 180;
    var z = (alphaDeg || 0) * degToRad * 0.5;
    var x = (betaDeg || 0) * degToRad * 0.5;
    var y = (gammaDeg || 0) * degToRad * 0.5;
    var cX = Math.cos(x), sX = Math.sin(x);
    var cY = Math.cos(y), sY = Math.sin(y);
    var cZ = Math.cos(z), sZ = Math.sin(z);
    return [
      sX * cY * cZ - cX * sY * sZ,
      cX * sY * cZ + sX * cY * sZ,
      cX * cY * sZ + sX * sY * cZ,
      cX * cY * cZ - sX * sY * sZ
    ];
  }

  function createVirtualSensorClass(kind) {
    var SensorCtor = function(options) {
      this._kind = kind;
      this._options = options || {};
      this.activated = false;
      this.hasReading = false;
      this.timestamp = null;
      this.x = null;
      this.y = null;
      this.z = null;
      this.quaternion = null;
      this.onreading = null;
      this.onactivate = null;
      this.onerror = null;
      this._listeners = { reading: new Set(), activate: new Set(), error: new Set() };
    };
    SensorCtor.prototype._emit = function(type) {
      var evt = { type: type, target: this, currentTarget: this, timeStamp: Date.now() };
      var set = this._listeners[type];
      if (set) {
        set.forEach(function(fn) { try { fn.call(this, evt); } catch (e) {} }, this);
      }
      var prop = this['on' + type];
      if (typeof prop === 'function') {
        try { prop.call(this, evt); } catch (e) {}
      }
    };
    SensorCtor.prototype.__pushReading = function(s) {
      if (!this.activated || !s) return;
      this.hasReading = true;
      this.timestamp = (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
      if (this._kind === 'Accelerometer') {
        this.x = s.accelX; this.y = s.accelY; this.z = s.accelZ;
      } else if (this._kind === 'LinearAccelerationSensor') {
        this.x = s.accelNoGravX; this.y = s.accelNoGravY; this.z = s.accelNoGravZ;
      } else if (this._kind === 'Gyroscope') {
        this.x = s.gyroX; this.y = s.gyroY; this.z = s.gyroZ;
      } else if (this._kind === 'AbsoluteOrientationSensor') {
        this.quaternion = eulerToQuaternion(s.alpha, s.beta, s.gamma);
      }
      this._emit('reading');
    };
    SensorCtor.prototype.start = maskNative(function start() {
      var self = this;
      self.activated = true;
      genericSensors.add(self);
      root.setTimeout(function() {
        if (!self.activated) return;
        self._emit('activate');
        if (state && state.sensor) {
          self.__pushReading(state.sensor);
        }
      }, 10);
    }, 'start');
    SensorCtor.prototype.stop = maskNative(function stop() {
      this.activated = false;
      genericSensors.delete(this);
    }, 'stop');
    SensorCtor.prototype.addEventListener = maskNative(function addEventListener(type, fn) {
      if (this._listeners[type] && typeof fn === 'function') {
        this._listeners[type].add(fn);
      }
    }, 'addEventListener');
    SensorCtor.prototype.removeEventListener = maskNative(function removeEventListener(type, fn) {
      if (this._listeners[type]) {
        this._listeners[type].delete(fn);
      }
    }, 'removeEventListener');
    return maskNative(SensorCtor, kind);
  }

  if (sensorActive()) {
    ['Accelerometer', 'LinearAccelerationSensor', 'Gyroscope', 'AbsoluteOrientationSensor'].forEach(function(name) {
      try {
        root[name] = createVirtualSensorClass(name);
      } catch (e) {}
    });
  }

  // Optional WebRTC host-candidate stripping to prevent local LAN IP leakage
  function isPrivateOrHostCandidate(candidateStr) {
    if (!candidateStr || typeof candidateStr !== 'string') return false;
    if (/\btyp\s+host\b/i.test(candidateStr)) return true;
    if (/\.local\b/i.test(candidateStr)) return true;
    return /\b(10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[0-1])\.\d{1,3}\.\d{1,3}|127\.\d{1,3}\.\d{1,3}\.\d{1,3})\b/.test(candidateStr);
  }

  function stripSdpHostCandidates(sdp) {
    if (!sdp || typeof sdp !== 'string') return sdp;
    return sdp.split('\r\n').filter(function(line) {
      if (line.indexOf('a=candidate:') === 0 && isPrivateOrHostCandidate(line)) {
        return false;
      }
      return true;
    }).join('\r\n');
  }

  if (state && state.blockWebRtcLocalIp) {
    ['RTCPeerConnection', 'webkitRTCPeerConnection'].forEach(function(rtcName) {
      var OrigRtc = root[rtcName];
      if (typeof OrigRtc !== 'function') return;
      var WrappedRtc = maskNative(function RTCPeerConnection(config, constraints) {
        var pc = constraints !== undefined ? new OrigRtc(config, constraints) : new OrigRtc(config);
        var origPcAddEvent = pc.addEventListener.bind(pc);
        var userOnIce = null;

        pc.addEventListener = maskNative(function addEventListener(type, listener, opts) {
          if (type === 'icecandidate' && typeof listener === 'function') {
            var filtered = function(evt) {
              if (evt && evt.candidate && isPrivateOrHostCandidate(evt.candidate.candidate)) {
                return;
              }
              return listener.call(this, evt);
            };
            return origPcAddEvent(type, filtered, opts);
          }
          return origPcAddEvent(type, listener, opts);
        }, 'addEventListener');

        try {
          Object.defineProperty(pc, 'onicecandidate', {
            get: function() { return userOnIce; },
            set: function(fn) {
              userOnIce = typeof fn === 'function' ? fn : null;
            },
            configurable: true
          });
          origPcAddEvent('icecandidate', function(evt) {
            if (!userOnIce) return;
            if (evt && evt.candidate && isPrivateOrHostCandidate(evt.candidate.candidate)) {
              return;
            }
            userOnIce.call(pc, evt);
          });
        } catch (e) {}

        var origCreateOffer = pc.createOffer.bind(pc);
        pc.createOffer = maskNative(function createOffer(opts) {
          return origCreateOffer(opts).then(function(desc) {
            if (desc && desc.sdp) {
              return { type: desc.type, sdp: stripSdpHostCandidates(desc.sdp) };
            }
            return desc;
          });
        }, 'createOffer');

        var origCreateAnswer = pc.createAnswer.bind(pc);
        pc.createAnswer = maskNative(function createAnswer(opts) {
          return origCreateAnswer(opts).then(function(desc) {
            if (desc && desc.sdp) {
              return { type: desc.type, sdp: stripSdpHostCandidates(desc.sdp) };
            }
            return desc;
          });
        }, 'createAnswer');

        return pc;
      }, rtcName);
      WrappedRtc.prototype = OrigRtc.prototype;
      try {
        root[rtcName] = WrappedRtc;
      } catch (e) {}
    });
  }

  // Same-origin iframe propagation (contentWindow hook + MutationObserver)
  var hookedFrames = new Set();

  function injectChildWindow(childWin) {
    if (!childWin || childWin === root) return;
    try {
      if (childWin.closed) return;
      // Access check verifies same-origin without throwing SecurityError
      var _doc = childWin.document;
      if (!_doc) return;
      if (!childWin[GUARD]) {
        installCopyRouteShim(childWin, state);
      } else if (typeof childWin.__copyRoutePush === 'function') {
        childWin.__copyRoutePush(state);
      }
      hookedFrames.add(childWin);
    } catch (e) {
      // Cross-origin iframe: cannot access directly; document-start script handles it separately
    }
  }

  function hookIframeElement(iframe) {
    if (!iframe || iframe.tagName !== 'IFRAME') return;
    try {
      if (iframe.contentWindow) injectChildWindow(iframe.contentWindow);
      if (!iframe.__copyRouteLoadHooked) {
        iframe.__copyRouteLoadHooked = true;
        iframe.addEventListener('load', function() {
          try {
            if (iframe.contentWindow) injectChildWindow(iframe.contentWindow);
          } catch (e) {}
        });
      }
    } catch (e) {}
  }

  if (root.HTMLIFrameElement && root.HTMLIFrameElement.prototype) {
    var cwDesc = Object.getOwnPropertyDescriptor(root.HTMLIFrameElement.prototype, 'contentWindow');
    if (cwDesc && typeof cwDesc.get === 'function') {
      var origCwGetter = cwDesc.get;
      try {
        Object.defineProperty(root.HTMLIFrameElement.prototype, 'contentWindow', {
          get: maskNative(function() {
            var cw = origCwGetter.call(this);
            if (cw) injectChildWindow(cw);
            return cw;
          }, 'get contentWindow'),
          configurable: true,
          enumerable: cwDesc.enumerable !== false
        });
      } catch (e) {}
    }
    var cdDesc = Object.getOwnPropertyDescriptor(root.HTMLIFrameElement.prototype, 'contentDocument');
    if (cdDesc && typeof cdDesc.get === 'function') {
      var origCdGetter = cdDesc.get;
      try {
        Object.defineProperty(root.HTMLIFrameElement.prototype, 'contentDocument', {
          get: maskNative(function() {
            var cd = origCdGetter.call(this);
            try {
              if (this.contentWindow) injectChildWindow(this.contentWindow);
            } catch (e) {}
            return cd;
          }, 'get contentDocument'),
          configurable: true,
          enumerable: cdDesc.enumerable !== false
        });
      } catch (e) {}
    }
  }

  function scanExistingIframes() {
    try {
      if (!root.document || !root.document.querySelectorAll) return;
      var frames = root.document.querySelectorAll('iframe');
      for (var i = 0; i < frames.length; i++) {
        hookIframeElement(frames[i]);
      }
    } catch (e) {}
  }

  if (typeof root.MutationObserver === 'function') {
    try {
      var observer = new root.MutationObserver(function(mutations) {
        for (var i = 0; i < mutations.length; i++) {
          var added = mutations[i].addedNodes;
          for (var j = 0; j < added.length; j++) {
            var node = added[j];
            if (!node || node.nodeType !== 1) continue;
            if (node.tagName === 'IFRAME') {
              hookIframeElement(node);
            } else if (node.querySelectorAll) {
              var nested = node.querySelectorAll('iframe');
              for (var k = 0; k < nested.length; k++) {
                hookIframeElement(nested[k]);
              }
            }
          }
        }
      });
      var target = root.document.documentElement || root.document;
      if (target) {
        observer.observe(target, { childList: true, subtree: true });
      } else {
        origAddEvent('DOMContentLoaded', function() {
          var docTarget = root.document.documentElement || root.document;
          if (docTarget) observer.observe(docTarget, { childList: true, subtree: true });
          scanExistingIframes();
        });
      }
    } catch (e) {}
  }

  scanExistingIframes();

  // Live update receiver called by Android WebView on every playback tick
  var pushFn = function __copyRoutePush(rawPayload) {
    var next = typeof rawPayload === 'string' ? JSON.parse(rawPayload) : rawPayload;
    if (!next) return;
    var wasActive = !!(state && state.active);
    var wasReal = !!(state && state.useRealLocation);
    state = next;
    if (next.runFilter && !rfConfigsEqual(rfConfig, next.runFilter)) {
      applyRunFilterConfig(next.runFilter);
    }
    var nowReal = !!(state && state.useRealLocation);
    if (nowReal) {
      watchers.forEach(function(w) {
        if (w.realId === null) {
          startRealWatch(w);
        } else {
          var nativeStale = !w.gotNativeFix || (Date.now() - w.lastNativeFixAt >= NATIVE_STALL_TIMEOUT_MS);
          if (nativeStale && state.active && typeof w.success === 'function') {
            w.notifiedUnavailable = false;
            deliverWithJumpGuard(w, makePosition(state), state.latitude, state.longitude, false);
          }
        }
      });
      if (state.active) {
        flushPendingWaiters();
      }
    } else {
      if (wasReal) {
        watchers.forEach(function(w) {
          stopRealWatch(w);
        });
      }
      flushPendingWaiters();
      notifyWatchers(!wasReal && wasActive && !state.active);
    }
    dispatchSyntheticSensors();
    hookedFrames.forEach(function(childWin) {
      try {
        if (!childWin || childWin.closed) {
          hookedFrames.delete(childWin);
          return;
        }
        if (typeof childWin.__copyRoutePush === 'function') {
          childWin.__copyRoutePush(state);
        }
      } catch (e) {
        hookedFrames.delete(childWin);
      }
    });
    scanExistingIframes();
  };

  try {
    Object.defineProperty(root, '__copyRoutePush', {
      value: pushFn,
      configurable: false,
      enumerable: false,
      writable: false
    });
  } catch (e) {
    root.__copyRoutePush = pushFn;
  }

  var pushRunFilterFn = function __copyRoutePushRunFilter(rawCfg) {
    var parseFn = origJsonParse || (root.JSON && root.JSON.parse);
    var parsed = typeof rawCfg === 'string' && parseFn ? parseFn(rawCfg) : rawCfg;
    if (!parsed) return;
    applyRunFilterConfig(parsed);
    hookedFrames.forEach(function(childWin) {
      try {
        if (!childWin || childWin.closed) {
          hookedFrames.delete(childWin);
          return;
        }
        if (typeof childWin.__copyRoutePushRunFilter === 'function') {
          childWin.__copyRoutePushRunFilter(rfConfig);
        }
      } catch (e) {
        hookedFrames.delete(childWin);
      }
    });
  };

  var dumpRunFilterFn = function __copyRouteRunFilterDump() {
    var active = isNeuRunPage();
    var livePointCount = null;
    var zoneName = rfState.zoneName || '';
    if (active) {
      try {
        var app = typeof root.getApp === 'function' ? root.getApp() : null;
        var vm = app && app.${'$'}vm;
        var st = vm && vm.${'$'}store && vm.${'$'}store.state;
        var mapInfo = st && st.mapInfo;
        if (typeof mapInfo === 'string' && origJsonParse) {
          try { mapInfo = origJsonParse(mapInfo); } catch (e) {}
        }
        var cfg = (mapInfo && mapInfo.config) || {};
        var rli = cfg.run_line_info || (mapInfo && mapInfo.run_line_info) || {};
        if (rli && Array.isArray(rli.point_list)) {
          livePointCount = rli.point_list.length;
          for (var i = 0; i < rli.point_list.length; i++) {
            rfRecordSeen(rli.point_list[i]);
          }
        }
        if (!zoneName && (rli.run_zone_name || cfg.run_zone_name)) {
          zoneName = String(rli.run_zone_name || cfg.run_zone_name);
        }
      } catch (e) {}
    }
    if (livePointCount === null && typeof rfState.lastLivePointCount === 'number') {
      livePointCount = rfState.lastLivePointCount;
    }
    var seenPoints = [];
    var seenKeys = Object.keys(rfState.seenMap);
    for (var j = 0; j < seenKeys.length; j++) {
      var sp = rfState.seenMap[seenKeys[j]];
      if (sp) {
        seenPoints.push({
          id: sp.id,
          address: sp.address || '',
          jingwei: sp.jingwei || ''
        });
      }
    }
    return {
      activeOnPage: active,
      enabled: !!rfConfig.enabled,
      zoneName: zoneName,
      cutCount: rfState.cutCount,
      blockedCount: rfState.blockedCount,
      lastCutAt: rfState.lastCutAt,
      lastSrc: rfState.lastSrc,
      livePointCount: livePointCount,
      removedIds: rfState.removedIds.slice(),
      seenPoints: seenPoints
    };
  };

  try {
    Object.defineProperty(root, '__copyRoutePushRunFilter', {
      value: pushRunFilterFn,
      configurable: false,
      enumerable: false,
      writable: false
    });
  } catch (e) {
    root.__copyRoutePushRunFilter = pushRunFilterFn;
  }

  try {
    Object.defineProperty(root, '__copyRouteRunFilterDump', {
      value: dumpRunFilterFn,
      configurable: false,
      enumerable: false,
      writable: false
    });
  } catch (e) {
    root.__copyRouteRunFilterDump = dumpRunFilterFn;
  }
})(window, $initialPayloadJson);
""".trimIndent()
    }
}
