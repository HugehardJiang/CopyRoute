// ==UserScript==
// @name         CopyRoute
// @namespace    https://github.com/HugehardJiang/CopyRoute
// @version      1.2.9
// @description  原生路线回放、坐标转换、双向等速真实位置切回与 NEU 打卡点位过滤（适配 iOS/macOS Safari Userscripts / Stay / Tampermonkey）
// @author       HugehardJiang
// @match        *://*/*
// @run-at       document-start
// @inject-into  page
// @grant        GM_getValue
// @grant        GM_setValue
// @grant        GM.getValue
// @grant        GM.setValue
// @grant        GM_addValueChangeListener
// @grant        unsafeWindow
// @downloadURL  https://raw.githubusercontent.com/HugehardJiang/CopyRoute/main/userscript/CopyRoute.user.js
// @updateURL    https://raw.githubusercontent.com/HugehardJiang/CopyRoute/main/userscript/CopyRoute.user.js
// ==/UserScript==

(function (globalScope) {
  'use strict';

  var IS_NODE = typeof module !== 'undefined' && !!module.exports && typeof window === 'undefined';
  var PAGE_WIN = (function () {
    try {
      if (typeof unsafeWindow !== 'undefined' && unsafeWindow) return unsafeWindow;
    } catch (e) {}
    if (typeof window !== 'undefined') return window;
    return globalScope;
  })();

  var IS_TOP_FRAME = (function () {
    if (IS_NODE || typeof window === 'undefined') return false;
    try {
      return window.top === window.self;
    } catch (e) {
      return false;
    }
  })();

  var STORE_KEY = 'copyroute_userscript_store_v1';
  var STORE_META_KEY = 'copyroute_userscript_meta_v1';
  var STORE_ROUTES_KEY = 'copyroute_userscript_routes_v1';
  var CHANNEL_NAME = 'copyroute_sync_channel_v1';
  var BRIDGE_MSG_TYPE = '__COPYROUTE_USERSCRIPT_SYNC__';
  var EARTH_RADIUS_METERS = 6371000.0;
  var NEU_PORTAL_URL = 'https://pass.neu.edu.cn/';

  // ==================== 1. Coordinate Transform ====================
  var CoordTransform = (function () {
    var X_PI = Math.PI * 3000.0 / 180.0;
    var A = 6378245.0;
    var EE = 0.00669342162296594323;

    function outOfChina(lat, lon) {
      return lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271;
    }

    function transformLat(x, y) {
      var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
      ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
      ret += (20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin(y / 3.0 * Math.PI)) * 2.0 / 3.0;
      ret += (160.0 * Math.sin(y / 12.0 * Math.PI) + 320.0 * Math.sin(y * Math.PI / 30.0)) * 2.0 / 3.0;
      return ret;
    }

    function transformLon(x, y) {
      var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
      ret += (20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0 / 3.0;
      ret += (20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin(x / 3.0 * Math.PI)) * 2.0 / 3.0;
      ret += (150.0 * Math.sin(x / 12.0 * Math.PI) + 300.0 * Math.sin(x / 30.0 * Math.PI)) * 2.0 / 3.0;
      return ret;
    }

    function delta(lat, lon) {
      var dLatRaw = transformLat(lon - 105.0, lat - 35.0);
      var dLonRaw = transformLon(lon - 105.0, lat - 35.0);
      var radLat = lat / 180.0 * Math.PI;
      var magic = Math.sin(radLat);
      magic = 1.0 - EE * magic * magic;
      var sqrtMagic = Math.sqrt(magic);
      var dLat = (dLatRaw * 180.0) / ((A * (1.0 - EE)) / (magic * sqrtMagic) * Math.PI);
      var dLon = (dLonRaw * 180.0) / (A / sqrtMagic * Math.cos(radLat) * Math.PI);
      return { lat: dLat, lon: dLon };
    }

    function wgs84ToGcj02(lat, lon) {
      if (outOfChina(lat, lon)) return { lat: lat, lon: lon };
      var d = delta(lat, lon);
      return { lat: lat + d.lat, lon: lon + d.lon };
    }

    function gcj02ToWgs84(lat, lon) {
      if (outOfChina(lat, lon)) return { lat: lat, lon: lon };
      var wgsLat = lat;
      var wgsLon = lon;
      for (var i = 0; i < 5; i++) {
        var g = wgs84ToGcj02(wgsLat, wgsLon);
        var errLat = lat - g.lat;
        var errLon = lon - g.lon;
        wgsLat += errLat;
        wgsLon += errLon;
        if (Math.abs(errLat) < 1e-11 && Math.abs(errLon) < 1e-11) break;
      }
      return { lat: wgsLat, lon: wgsLon };
    }

    function gcj02ToBd09(lat, lon) {
      var x = lon;
      var y = lat;
      var z = Math.sqrt(x * x + y * y) + 0.00002 * Math.sin(y * X_PI);
      var theta = Math.atan2(y, x) + 0.000003 * Math.cos(x * X_PI);
      return {
        lat: z * Math.sin(theta) + 0.006,
        lon: z * Math.cos(theta) + 0.0065
      };
    }

    function bd09ToGcj02(lat, lon) {
      var x = lon - 0.0065;
      var y = lat - 0.006;
      var z = Math.sqrt(x * x + y * y) - 0.00002 * Math.sin(y * X_PI);
      var theta = Math.atan2(y, x) - 0.000003 * Math.cos(x * X_PI);
      var gcjLat = z * Math.sin(theta);
      var gcjLon = z * Math.cos(theta);
      for (var i = 0; i < 4; i++) {
        var b = gcj02ToBd09(gcjLat, gcjLon);
        var errLat = lat - b.lat;
        var errLon = lon - b.lon;
        gcjLat += errLat;
        gcjLon += errLon;
        if (Math.abs(errLat) < 1e-11 && Math.abs(errLon) < 1e-11) break;
      }
      return { lat: gcjLat, lon: gcjLon };
    }

    function wgs84ToBd09(lat, lon) {
      var g = wgs84ToGcj02(lat, lon);
      return gcj02ToBd09(g.lat, g.lon);
    }

    function bd09ToWgs84(lat, lon) {
      var g = bd09ToGcj02(lat, lon);
      return gcj02ToWgs84(g.lat, g.lon);
    }

    function convert(lat, lon, from, to) {
      var src = String(from || 'WGS84').toUpperCase();
      var dst = String(to || 'WGS84').toUpperCase();
      if (src === dst) return { lat: lat, lon: lon };
      if (src === 'WGS84' && dst === 'GCJ02') return wgs84ToGcj02(lat, lon);
      if (src === 'WGS84' && dst === 'BD09') return wgs84ToBd09(lat, lon);
      if (src === 'GCJ02' && dst === 'WGS84') return gcj02ToWgs84(lat, lon);
      if (src === 'GCJ02' && dst === 'BD09') return gcj02ToBd09(lat, lon);
      if (src === 'BD09' && dst === 'WGS84') return bd09ToWgs84(lat, lon);
      if (src === 'BD09' && dst === 'GCJ02') return bd09ToGcj02(lat, lon);
      return { lat: lat, lon: lon };
    }

    return {
      outOfChina: outOfChina,
      wgs84ToGcj02: wgs84ToGcj02,
      gcj02ToWgs84: gcj02ToWgs84,
      gcj02ToBd09: gcj02ToBd09,
      bd09ToGcj02: bd09ToGcj02,
      wgs84ToBd09: wgs84ToBd09,
      bd09ToWgs84: bd09ToWgs84,
      convert: convert
    };
  })();

  // ==================== 2. GeoMath ====================
  var GeoMath = (function () {
    function toRad(deg) {
      return deg * Math.PI / 180.0;
    }

    function toDeg(rad) {
      return rad * 180.0 / Math.PI;
    }

    function haversineMeters(lat1, lon1, lat2, lon2) {
      var dLat = toRad(lat2 - lat1);
      var dLon = toRad(lon2 - lon1);
      var rLat1 = toRad(lat1);
      var rLat2 = toRad(lat2);
      var sLat = Math.sin(dLat * 0.5);
      var sLon = Math.sin(dLon * 0.5);
      var a = sLat * sLat + Math.cos(rLat1) * Math.cos(rLat2) * sLon * sLon;
      if (a < 0) a = 0;
      if (a > 1) a = 1;
      return EARTH_RADIUS_METERS * 2.0 * Math.asin(Math.sqrt(a));
    }

    function totalDistanceMeters(points) {
      if (!Array.isArray(points) || points.length < 2) return 0.0;
      var total = 0.0;
      for (var i = 0; i < points.length - 1; i++) {
        total += haversineMeters(points[i].lat, points[i].lon, points[i + 1].lat, points[i + 1].lon);
      }
      return total;
    }

    function bearingDegrees(lat1, lon1, lat2, lon2) {
      if (lat1 === lat2 && lon1 === lon2) return 0.0;
      var rLat1 = toRad(lat1);
      var rLat2 = toRad(lat2);
      var dLon = toRad(lon2 - lon1);
      var y = Math.sin(dLon) * Math.cos(rLat2);
      var x = Math.cos(rLat1) * Math.sin(rLat2) - Math.sin(rLat1) * Math.cos(rLat2) * Math.cos(dLon);
      var deg = toDeg(Math.atan2(y, x));
      var normalized = ((deg % 360.0) + 360.0) % 360.0;
      return normalized >= 360.0 ? 0.0 : normalized;
    }

    function interpolatePoint(p1, p2, fraction) {
      var t = Math.max(0.0, Math.min(1.0, fraction));
      var lat = p1.lat + (p2.lat - p1.lat) * t;
      var lon = p1.lon + (p2.lon - p1.lon) * t;
      var altitude = (p1.altitude || 0) + ((p2.altitude || 0) - (p1.altitude || 0)) * t;
      var accuracy = (p1.accuracy || 5) + ((p2.accuracy || 5) - (p1.accuracy || 5)) * t;
      var speedMps = (p1.speedMps || 0) + ((p2.speedMps || 0) - (p1.speedMps || 0)) * t;
      var tsOffset = Math.round((p1.timestampOffsetMs || 0) + ((p2.timestampOffsetMs || 0) - (p1.timestampOffsetMs || 0)) * t);
      var bearing = (p1.lat === p2.lat && p1.lon === p2.lon)
        ? (p1.bearingDeg || 0)
        : bearingDegrees(p1.lat, p1.lon, p2.lat, p2.lon);
      return {
        seqIndex: p1.seqIndex || 0,
        lat: lat,
        lon: lon,
        altitude: altitude,
        accuracy: accuracy,
        speedMps: speedMps,
        bearingDeg: bearing,
        timestampOffsetMs: tsOffset
      };
    }

    function offsetMeters(lat, lon, northMeters, eastMeters) {
      var dLatDeg = toDeg(northMeters / EARTH_RADIUS_METERS);
      var cosLat = Math.max(1e-6, Math.cos(toRad(lat)));
      var dLonDeg = toDeg(eastMeters / (EARTH_RADIUS_METERS * cosLat));
      var newLat = Math.max(-90.0, Math.min(90.0, lat + dLatDeg));
      var rawLon = lon + dLonDeg;
      var newLon = ((rawLon + 540.0) % 360.0) - 180.0;
      return { lat: newLat, lon: newLon };
    }

    return {
      haversineMeters: haversineMeters,
      totalDistanceMeters: totalDistanceMeters,
      bearingDegrees: bearingDegrees,
      interpolatePoint: interpolatePoint,
      offsetMeters: offsetMeters
    };
  })();

  // ==================== 3. RouteSerializer (JSON / GPX / GeoJSON / Plain Text) ====================
  var RouteSerializer = (function () {
    var DEFAULT_GPX_BASE_TIME_MS = 1700000000000;
    var DEFAULT_SPEED_MPS = 1.5;

    function isValidLatLon(lat, lon) {
      return isFinite(lat) && isFinite(lon) && lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0;
    }

    function normalizeCoordSystem(cs) {
      var u = String(cs || 'WGS84').toUpperCase();
      if (u === 'GCJ02' || u === 'BD09' || u === 'WGS84') return u;
      return 'WGS84';
    }

    function normalizeRawPoints(rawPoints, defaultSpeedMps) {
      var speedDefault = defaultSpeedMps || DEFAULT_SPEED_MPS;
      var firstTime = rawPoints.length && rawPoints[0].timeMs != null ? rawPoints[0].timeMs : null;
      var hasAllTimes = firstTime !== null && rawPoints.every(function (p) { return p.timeMs != null; });
      var cumulativeMs = 0;
      var out = [];

      for (var i = 0; i < rawPoints.length; i++) {
        var cur = rawPoints[i];
        var offsetMs = 0;
        if (hasAllTimes) {
          offsetMs = Math.max(0, Math.round(cur.timeMs - firstTime));
        } else if (i > 0) {
          var prev = rawPoints[i - 1];
          var dist = GeoMath.haversineMeters(prev.lat, prev.lon, cur.lat, cur.lon);
          var segSpeed = Math.max(0.2, Number(cur.speedMps || prev.speedMps || speedDefault));
          cumulativeMs += Math.round((dist / segSpeed) * 1000.0);
          offsetMs = cumulativeMs;
        }

        var bearing = cur.bearingDeg != null ? Number(cur.bearingDeg) : (
          i < rawPoints.length - 1
            ? GeoMath.bearingDegrees(cur.lat, cur.lon, rawPoints[i + 1].lat, rawPoints[i + 1].lon)
            : (i > 0 ? GeoMath.bearingDegrees(rawPoints[i - 1].lat, rawPoints[i - 1].lon, cur.lat, cur.lon) : 0.0)
        );

        var computedSpeed = cur.speedMps != null ? Number(cur.speedMps) : speedDefault;
        if (cur.speedMps == null && i > 0) {
          var prevOut = out[i - 1];
          var dtMs = Math.max(1, offsetMs - prevOut.timestampOffsetMs);
          var d = GeoMath.haversineMeters(rawPoints[i - 1].lat, rawPoints[i - 1].lon, cur.lat, cur.lon);
          if (hasAllTimes && d > 0) {
            computedSpeed = Math.max(0.1, Math.min(100.0, d / (dtMs / 1000.0)));
          }
        }

        out.push({
          seqIndex: i,
          lat: Number(cur.lat),
          lon: Number(cur.lon),
          altitude: Number(cur.altitude != null ? cur.altitude : 0.0),
          accuracy: Number(cur.accuracy != null ? cur.accuracy : 5.0),
          speedMps: Number(computedSpeed),
          bearingDeg: Number(isFinite(bearing) ? bearing : 0.0),
          timestampOffsetMs: offsetMs
        });
      }
      return out;
    }

    function finalizeRoute(name, desc, coordSystem, points, idPrefix) {
      var pts = normalizeRawPoints(points, DEFAULT_SPEED_MPS);
      if (!pts.length) throw new Error('路线不包含有效航点');
      var totalDist = GeoMath.totalDistanceMeters(pts);
      var totalDur = pts[pts.length - 1].timestampOffsetMs || 0;
      var createdAt = Date.now();
      return {
        formatVersion: 1,
        summary: {
          id: (idPrefix || 'r_') + createdAt + '_' + Math.floor(Math.random() * 10000),
          name: String(name || '未命名路线').trim() || '未命名路线',
          description: String(desc || ''),
          pointCount: pts.length,
          totalDistanceMeters: totalDist,
          durationMs: totalDur,
          coordSystem: normalizeCoordSystem(coordSystem),
          createdAtMs: createdAt
        },
        points: pts
      };
    }

    function escapeXml(text) {
      return String(text || '')
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&apos;');
    }

    function unescapeXml(text) {
      return String(text || '')
        .replace(/&apos;/g, "'")
        .replace(/&quot;/g, '"')
        .replace(/&gt;/g, '>')
        .replace(/&lt;/g, '<')
        .replace(/&amp;/g, '&');
    }

    function exportToJson(route) {
      var normalized = {
        formatVersion: 1,
        route: {
          summary: {
            name: route.summary.name,
            description: route.summary.description || '',
            pointCount: route.points.length,
            totalDistanceMeters: GeoMath.totalDistanceMeters(route.points),
            durationMs: route.points.length ? (route.points[route.points.length - 1].timestampOffsetMs || 0) : 0,
            coordSystem: normalizeCoordSystem(route.summary.coordSystem),
            createdAtMs: route.summary.createdAtMs || Date.now()
          },
          points: route.points.map(function (pt, idx) {
            return {
              seqIndex: idx,
              lat: pt.lat,
              lon: pt.lon,
              altitude: pt.altitude || 0,
              accuracy: pt.accuracy || 5,
              speedMps: pt.speedMps || DEFAULT_SPEED_MPS,
              bearingDeg: pt.bearingDeg || 0,
              timestampOffsetMs: pt.timestampOffsetMs || 0
            };
          })
        }
      };
      return JSON.stringify(normalized, null, 2);
    }

    function exportToGpx(route) {
      var summary = route.summary || {};
      var baseMs = summary.createdAtMs > 0 ? summary.createdAtMs : DEFAULT_GPX_BASE_TIME_MS;
      var lines = [];
      lines.push('<?xml version="1.0" encoding="UTF-8"?>');
      lines.push('<gpx version="1.1" creator="CopyRoute" xmlns="http://www.topografix.com/GPX/1/1" xmlns:copyroute="https://copyroute.app/gpx/1">');
      lines.push('  <metadata>');
      lines.push('    <name>' + escapeXml(summary.name || 'CopyRoute') + '</name>');
      if (summary.description) {
        lines.push('    <desc>' + escapeXml(summary.description) + '</desc>');
      }
      lines.push('    <time>' + new Date(baseMs).toISOString() + '</time>');
      lines.push('    <extensions>');
      lines.push('      <copyroute:coordSystem>' + normalizeCoordSystem(summary.coordSystem) + '</copyroute:coordSystem>');
      lines.push('    </extensions>');
      lines.push('  </metadata>');
      lines.push('  <trk>');
      lines.push('    <name>' + escapeXml(summary.name || 'CopyRoute') + '</name>');
      lines.push('    <trkseg>');
      for (var i = 0; i < route.points.length; i++) {
        var pt = route.points[i];
        var tStr = new Date(baseMs + (pt.timestampOffsetMs || 0)).toISOString();
        lines.push('      <trkpt lat="' + Number(pt.lat).toFixed(7) + '" lon="' + Number(pt.lon).toFixed(7) + '">');
        lines.push('        <ele>' + Number(pt.altitude || 0).toFixed(2) + '</ele>');
        lines.push('        <time>' + tStr + '</time>');
        lines.push('        <extensions>');
        lines.push('          <copyroute:speed>' + Number(pt.speedMps || DEFAULT_SPEED_MPS).toFixed(3) + '</copyroute:speed>');
        lines.push('          <copyroute:bearing>' + Number(pt.bearingDeg || 0).toFixed(2) + '</copyroute:bearing>');
        lines.push('          <copyroute:accuracy>' + Number(pt.accuracy || 5).toFixed(2) + '</copyroute:accuracy>');
        lines.push('        </extensions>');
        lines.push('      </trkpt>');
      }
      lines.push('    </trkseg>');
      lines.push('  </trk>');
      lines.push('</gpx>');
      return lines.join('\n');
    }

    function extractTagText(xml, tag) {
      var re = new RegExp('<(?:[a-zA-Z0-9_-]+:)?' + tag + '(?:\\s[^>]*)?>([\\s\\S]*?)<\\/(?:[a-zA-Z0-9_-]+:)?' + tag + '>', 'i');
      var m = re.exec(xml);
      return m ? unescapeXml(m[1].trim()) : '';
    }

    function parseGpx(xmlText, fallbackName) {
      var raw = String(xmlText || '').replace(/^\uFEFF/, '').trim();
      if (raw.toLowerCase().indexOf('<gpx') < 0) throw new Error('无效 GPX 文档');

      var name = fallbackName || 'GPX 导入路线';
      var desc = '';
      var coordSystem = 'WGS84';

      var trkMatch = /<trk\b[\s\S]*?>([\s\S]*?)<\/trk>/i.exec(raw);
      var metaMatch = /<metadata\b[\s\S]*?>([\s\S]*?)<\/metadata>/i.exec(raw);
      if (trkMatch) {
        var tName = extractTagText(trkMatch[1], 'name');
        if (tName) name = tName;
        var tDesc = extractTagText(trkMatch[1], 'desc');
        if (tDesc) desc = tDesc;
      }
      if (metaMatch) {
        if (!trkMatch || name === (fallbackName || 'GPX 导入路线')) {
          var mName = extractTagText(metaMatch[1], 'name');
          if (mName) name = mName;
        }
        if (!desc) desc = extractTagText(metaMatch[1], 'desc');
        var csMatch = extractTagText(metaMatch[1], 'coordSystem');
        if (csMatch) coordSystem = normalizeCoordSystem(csMatch);
      }

      var pts = [];
      var ptRegex = /<(?:trkpt|rtept|wpt)\b([^>]*)>([\s\S]*?)<\/(?:trkpt|rtept|wpt)>|<(?:trkpt|rtept|wpt)\b([^>]*)\/>/gi;
      var match;
      while ((match = ptRegex.exec(raw)) !== null) {
        var attrs = match[1] || match[3] || '';
        var inner = match[2] || '';
        var latM = /\blat\s*=\s*["']([-+]?\d+(?:\.\d+)?)["']/i.exec(attrs);
        var lonM = /\blon\s*=\s*["']([-+]?\d+(?:\.\d+)?)["']/i.exec(attrs);
        if (!latM || !lonM) continue;
        var lat = parseFloat(latM[1]);
        var lon = parseFloat(lonM[1]);
        if (!isValidLatLon(lat, lon)) continue;
        var eleStr = extractTagText(inner, 'ele');
        var timeStr = extractTagText(inner, 'time');
        var speedStr = extractTagText(inner, 'speed');
        var bearingStr = extractTagText(inner, 'bearing');
        var accStr = extractTagText(inner, 'accuracy');
        var timeMs = timeStr ? Date.parse(timeStr) : NaN;
        pts.push({
          lat: lat,
          lon: lon,
          altitude: eleStr !== '' && isFinite(parseFloat(eleStr)) ? parseFloat(eleStr) : 0.0,
          timeMs: isFinite(timeMs) ? timeMs : null,
          speedMps: speedStr !== '' && isFinite(parseFloat(speedStr)) ? parseFloat(speedStr) : null,
          bearingDeg: bearingStr !== '' && isFinite(parseFloat(bearingStr)) ? parseFloat(bearingStr) : null,
          accuracy: accStr !== '' && isFinite(parseFloat(accStr)) ? parseFloat(accStr) : null
        });
      }

      if (!pts.length) throw new Error('GPX 中未找到有效坐标点');
      return { format: 'GPX', detail: finalizeRoute(name, desc, coordSystem, pts, 'gpx_') };
    }

    function extractGeoJsonCoords(geom, out) {
      if (!geom || typeof geom !== 'object') return;
      var t = String(geom.type || '');
      if (t === 'LineString' && Array.isArray(geom.coordinates)) {
        for (var i = 0; i < geom.coordinates.length; i++) {
          var c = geom.coordinates[i];
          if (Array.isArray(c) && c.length >= 2) {
            var lon = Number(c[0]);
            var lat = Number(c[1]);
            var alt = c.length >= 3 ? Number(c[2]) : 0.0;
            if (isValidLatLon(lat, lon)) out.push({ lat: lat, lon: lon, altitude: isFinite(alt) ? alt : 0.0 });
          }
        }
      } else if (t === 'MultiLineString' && Array.isArray(geom.coordinates)) {
        for (var j = 0; j < geom.coordinates.length; j++) {
          var line = geom.coordinates[j];
          if (!Array.isArray(line)) continue;
          for (var k = 0; k < line.length; k++) {
            var mc = line[k];
            if (Array.isArray(mc) && mc.length >= 2) {
              var mLon = Number(mc[0]);
              var mLat = Number(mc[1]);
              var mAlt = mc.length >= 3 ? Number(mc[2]) : 0.0;
              if (isValidLatLon(mLat, mLon)) out.push({ lat: mLat, lon: mLon, altitude: isFinite(mAlt) ? mAlt : 0.0 });
            }
          }
        }
      } else if (t === 'GeometryCollection' && Array.isArray(geom.geometries)) {
        for (var g = 0; g < geom.geometries.length; g++) {
          extractGeoJsonCoords(geom.geometries[g], out);
        }
      }
    }

    function parseJsonOrGeoJson(rawText, fallbackName) {
      var parsed = JSON.parse(rawText);
      if (!parsed || typeof parsed !== 'object') throw new Error('无效 JSON 对象');

      // 1. CopyRoute JSON ({ formatVersion, route: { summary, points } } or { summary, points } or { points })
      var candidate = parsed.route && typeof parsed.route === 'object' ? parsed.route : parsed;
      if (Array.isArray(candidate.points) && candidate.points.length > 0) {
        var sum = candidate.summary || {};
        var cleanPts = candidate.points.filter(function (p) {
          return p && isValidLatLon(Number(p.lat), Number(p.lon));
        }).map(function (p) {
          return {
            lat: Number(p.lat),
            lon: Number(p.lon),
            altitude: Number(p.altitude || 0),
            accuracy: Number(p.accuracy != null ? p.accuracy : 5),
            speedMps: p.speedMps != null ? Number(p.speedMps) : null,
            bearingDeg: p.bearingDeg != null ? Number(p.bearingDeg) : null,
            timeMs: p.timestampOffsetMs != null ? (DEFAULT_GPX_BASE_TIME_MS + Number(p.timestampOffsetMs)) : null
          };
        });
        if (!cleanPts.length) throw new Error('JSON 路线不包含有效航点');
        return {
          format: 'JSON',
          detail: finalizeRoute(sum.name || fallbackName || 'JSON 导入路线', sum.description || '', sum.coordSystem || 'WGS84', cleanPts, 'json_')
        };
      }

      // 2. GeoJSON (FeatureCollection / Feature / Geometry)
      if (parsed.type) {
        var coords = [];
        var gjName = fallbackName || 'GeoJSON 导入路线';
        if (parsed.type === 'FeatureCollection' && Array.isArray(parsed.features)) {
          for (var i = 0; i < parsed.features.length; i++) {
            var feat = parsed.features[i];
            if (feat && feat.properties && feat.properties.name && gjName === (fallbackName || 'GeoJSON 导入路线')) {
              gjName = String(feat.properties.name);
            }
            if (feat && feat.geometry) extractGeoJsonCoords(feat.geometry, coords);
          }
        } else if (parsed.type === 'Feature') {
          if (parsed.properties && parsed.properties.name) gjName = String(parsed.properties.name);
          extractGeoJsonCoords(parsed.geometry, coords);
        } else {
          extractGeoJsonCoords(parsed, coords);
        }
        if (coords.length > 0) {
          return { format: 'GEOJSON', detail: finalizeRoute(gjName, '', 'WGS84', coords, 'gj_') };
        }
      }

      throw new Error('无法识别该 JSON 路线结构');
    }

    function looksLikeChinaLonLat(a, b) {
      return a >= 70.0 && a <= 140.0 && b >= 0.0 && b <= 60.0;
    }

    function looksLikeChinaLatLon(a, b) {
      return a >= 0.0 && a <= 60.0 && b >= 70.0 && b <= 140.0;
    }

    function parsePlainTextCoords(rawText, fallbackName) {
      var lines = String(rawText || '').split(/\r?\n/);
      var rawPairs = [];
      var chinaLonLatVotes = 0;
      var chinaLatLonVotes = 0;

      for (var i = 0; i < lines.length; i++) {
        var line = lines[i].trim();
        if (!line || line.charAt(0) === '#') continue;

        var latMatch = /\blat(?:itude)?\s*[=:]\s*([-+]?\d+(?:\.\d+)?)/i.exec(line);
        var lonMatch = /\b(?:lon|lng|longitude)\s*[=:]\s*([-+]?\d+(?:\.\d+)?)/i.exec(line);
        if (latMatch && lonMatch) {
          var nLat = parseFloat(latMatch[1]);
          var nLon = parseFloat(lonMatch[1]);
          if (isValidLatLon(nLat, nLon)) {
            rawPairs.push({ a: nLat, b: nLon, forcedLatLon: true, alt: 0 });
          }
          continue;
        }

        // Strip leading ordinal markers like "1. " or "1) "
        line = line.replace(/^\d+\s*[.:：、)\]]\s+/, '');
        var nums = line.match(/[-+]?\d+(?:\.\d+)?/g);
        if (!nums || nums.length < 2) continue;

        // If separated by semicolons with multiple points on a single line
        var chunks = line.indexOf(';') >= 0 ? line.split(';') : [line];
        for (var c = 0; c < chunks.length; c++) {
          var subNums = chunks[c].trim().match(/[-+]?\d+(?:\.\d+)?/g);
          if (!subNums || subNums.length < 2) continue;
          var a = parseFloat(subNums[0]);
          var b = parseFloat(subNums[1]);
          var alt = subNums.length >= 3 && Math.abs(parseFloat(subNums[2])) < 20000 ? parseFloat(subNums[2]) : 0.0;
          if (!isFinite(a) || !isFinite(b)) continue;
          if (looksLikeChinaLonLat(a, b)) chinaLonLatVotes++;
          else if (looksLikeChinaLatLon(a, b)) chinaLatLonVotes++;
          rawPairs.push({ a: a, b: b, forcedLatLon: false, alt: alt });
        }
      }

      if (!rawPairs.length) throw new Error('未能从文本中识别出有效轨迹坐标');

      var defaultSwapped = chinaLonLatVotes > chinaLatLonVotes;
      var pts = [];
      for (var k = 0; k < rawPairs.length; k++) {
        var rp = rawPairs[k];
        var lat, lon;
        if (rp.forcedLatLon) {
          lat = rp.a;
          lon = rp.b;
        } else if (defaultSwapped && isValidLatLon(rp.b, rp.a)) {
          lat = rp.b;
          lon = rp.a;
        } else if (Math.abs(rp.a) > 90 && isValidLatLon(rp.b, rp.a)) {
          lat = rp.b;
          lon = rp.a;
        } else {
          lat = rp.a;
          lon = rp.b;
        }
        if (isValidLatLon(lat, lon)) {
          pts.push({ lat: lat, lon: lon, altitude: rp.alt });
        }
      }
      if (!pts.length) throw new Error('未能从文本中识别出有效轨迹坐标');
      return {
        format: 'COORD_LIST',
        detail: finalizeRoute(fallbackName || '文本导入路线', '', 'WGS84', pts, 'txt_')
      };
    }

    function parseRouteText(text, fallbackName) {
      var trimmed = String(text || '').replace(/^\uFEFF/, '').trim();
      if (!trimmed) throw new Error('导入内容为空');
      if (trimmed.charAt(0) === '<' || trimmed.toLowerCase().indexOf('<gpx') >= 0) {
        return parseGpx(trimmed, fallbackName);
      }
      if (trimmed.charAt(0) === '{' || trimmed.charAt(0) === '[') {
        try {
          if (trimmed.charAt(0) === '[') {
            var arr = JSON.parse(trimmed);
            if (Array.isArray(arr) && arr.length) {
              var arrPts = arr.map(function (item) {
                if (Array.isArray(item) && item.length >= 2) {
                  var a = Number(item[0]);
                  var b = Number(item[1]);
                  return looksLikeChinaLonLat(a, b) ? { lat: b, lon: a } : { lat: a, lon: b };
                }
                if (item && item.lat != null && (item.lon != null || item.lng != null)) {
                  return { lat: Number(item.lat), lon: Number(item.lon != null ? item.lon : item.lng) };
                }
                return null;
              }).filter(Boolean);
              if (arrPts.length) {
                return { format: 'JSON', detail: finalizeRoute(fallbackName || 'JSON 导入路线', '', 'WGS84', arrPts, 'arr_') };
              }
            }
          } else {
            return parseJsonOrGeoJson(trimmed, fallbackName);
          }
        } catch (e) {}
      }
      return parsePlainTextCoords(trimmed, fallbackName);
    }

    return {
      parseRouteText: parseRouteText,
      exportToJson: exportToJson,
      exportToGpx: exportToGpx,
      finalizeRoute: finalizeRoute
    };
  })();

  // ==================== 4. Playback Engine ====================
  var PlaybackEngine = (function () {
    function clamp(v, lo, hi) {
      return Math.max(lo, Math.min(hi, v));
    }

    function buildDefaultConfig() {
      return {
        speedMode: 'FIXED_MPS',
        fixedSpeedMps: 2.8,
        speedMultiplier: 1.0,
        loopMode: 'INFINITE',
        repeatCount: 2,
        speedFluctuation: 0.08,
        jitterMeters: 1.2,
        altitudeMeters: 42.0,
        coordSystem: 'WGS84',
        spoofEnabled: true,
        sensorSynthesis: true,
        wakeLockEnabled: true
      };
    }

    function create(initialConfig) {
      var config = Object.assign(buildDefaultConfig(), initialConfig || {});
      var route = null;
      var status = 'IDLE'; // IDLE | PLAYING | PAUSED | COMPLETED
      var staticPin = null; // { lat, lon, coordSystem }
      var segDistances = [];
      var cumDistances = [0];
      var totalDistance = 0;
      var distanceAlong = 0;
      var direction = 1;
      var lap = 1;
      var lastTickMs = 0;
      var listeners = [];

      function emit() {
        var snap = getSnapshot();
        var state = getVirtualLocationState();
        for (var i = 0; i < listeners.length; i++) {
          try { listeners[i](snap, state); } catch (e) {}
        }
      }

      function loadRoute(routeDetail, autoPlay) {
        if (!routeDetail || !Array.isArray(routeDetail.points) || !routeDetail.points.length) {
          route = null;
          segDistances = [];
          cumDistances = [0];
          totalDistance = 0;
          distanceAlong = 0;
          direction = 1;
          lap = 1;
          status = 'IDLE';
          emit();
          return;
        }
        route = routeDetail;
        staticPin = null;
        segDistances = [];
        cumDistances = [0];
        var pts = route.points;
        var sum = 0;
        for (var i = 0; i < pts.length - 1; i++) {
          var d = GeoMath.haversineMeters(pts[i].lat, pts[i].lon, pts[i + 1].lat, pts[i + 1].lon);
          segDistances.push(d);
          sum += d;
          cumDistances.push(sum);
        }
        totalDistance = sum;
        distanceAlong = 0;
        direction = 1;
        lap = 1;
        lastTickMs = Date.now();
        status = autoPlay ? 'PLAYING' : 'PAUSED';
        emit();
      }

      function setStaticPin(lat, lon, coordSystem) {
        staticPin = {
          lat: Number(lat),
          lon: Number(lon),
          coordSystem: coordSystem || config.coordSystem || 'WGS84'
        };
        status = 'PAUSED';
        emit();
      }

      function clearStaticPin() {
        staticPin = null;
        emit();
      }

      function pointAtDistance(dist) {
        if (!route || !route.points || !route.points.length) return null;
        var pts = route.points;
        if (pts.length === 1 || totalDistance <= 0.001) {
          return Object.assign({}, pts[0]);
        }
        var d = clamp(dist, 0, totalDistance);
        for (var i = 0; i < segDistances.length; i++) {
          var start = cumDistances[i];
          var segLen = segDistances[i];
          var end = cumDistances[i + 1];
          if (d <= end || i === segDistances.length - 1) {
            var frac = segLen > 1e-6 ? (d - start) / segLen : 0;
            return GeoMath.interpolatePoint(pts[i], pts[i + 1], frac);
          }
        }
        return Object.assign({}, pts[pts.length - 1]);
      }

      function currentEffectiveSpeedMps(samplePt) {
        if (config.speedMode === 'RECORDED_MULTIPLIER') {
          var rec = samplePt && samplePt.speedMps > 0 ? samplePt.speedMps : 2.8;
          return clamp(rec * (config.speedMultiplier || 1.0), 0.1, 50.0);
        }
        return clamp(Number(config.fixedSpeedMps || 2.8), 0.2, 50.0);
      }

      function step(nowMs) {
        var tNow = typeof nowMs === 'number' ? nowMs : Date.now();
        if (status !== 'PLAYING' || !route) {
          lastTickMs = tNow;
          return getVirtualLocationState();
        }
        var dtSec = lastTickMs > 0 ? clamp((tNow - lastTickMs) / 1000.0, 0.0, 1.5) : 0.05;
        lastTickMs = tNow;

        var sample = pointAtDistance(distanceAlong);
        var baseSpeed = currentEffectiveSpeedMps(sample);
        var fluc = clamp(Number(config.speedFluctuation || 0), 0, 0.35);
        var speed = baseSpeed * (1.0 + (Math.random() * 2.0 - 1.0) * fluc);
        var delta = speed * dtSec * direction;

        if (totalDistance <= 0.001) {
          if (config.loopMode === 'ONCE') status = 'COMPLETED';
          emit();
          return getVirtualLocationState();
        }

        distanceAlong += delta;
        var mode = config.loopMode || 'INFINITE';
        var maxRepeats = Math.max(1, parseInt(config.repeatCount, 10) || 2);

        if (mode === 'ONCE') {
          if (distanceAlong >= totalDistance) {
            distanceAlong = totalDistance;
            status = 'COMPLETED';
          }
        } else if (mode === 'REPEAT_N') {
          while (distanceAlong >= totalDistance) {
            if (lap >= maxRepeats) {
              distanceAlong = totalDistance;
              status = 'COMPLETED';
              break;
            }
            distanceAlong -= totalDistance;
            lap++;
          }
        } else if (mode === 'INFINITE') {
          if (distanceAlong >= totalDistance) {
            distanceAlong = distanceAlong % totalDistance;
            lap++;
          }
        } else if (mode === 'PING_PONG_N' || mode === 'PING_PONG_INFINITE') {
          while (distanceAlong > totalDistance || distanceAlong < 0) {
            if (distanceAlong > totalDistance) {
              if (mode === 'PING_PONG_N' && lap >= maxRepeats) {
                distanceAlong = totalDistance;
                status = 'COMPLETED';
                break;
              }
              distanceAlong = totalDistance - (distanceAlong - totalDistance);
              direction = -1;
            } else if (distanceAlong < 0) {
              if (mode === 'PING_PONG_N' && lap >= maxRepeats) {
                distanceAlong = 0;
                status = 'COMPLETED';
                break;
              }
              distanceAlong = -distanceAlong;
              direction = 1;
              lap++;
            }
          }
        }

        emit();
        return getVirtualLocationState();
      }

      function play() {
        if (staticPin) return;
        if (!route) return;
        if (status === 'COMPLETED') {
          distanceAlong = 0;
          direction = 1;
          lap = 1;
        }
        lastTickMs = Date.now();
        status = 'PLAYING';
        emit();
      }

      function pause() {
        if (status === 'PLAYING') {
          status = 'PAUSED';
          emit();
        }
      }

      function togglePlayPause() {
        if (status === 'PLAYING') pause();
        else play();
      }

      function stop() {
        distanceAlong = 0;
        direction = 1;
        lap = 1;
        status = route ? 'PAUSED' : 'IDLE';
        emit();
      }

      function seekProgress(fraction) {
        if (!route || totalDistance <= 0) return;
        distanceAlong = clamp(Number(fraction) || 0, 0, 1) * totalDistance;
        if (status === 'COMPLETED') status = 'PAUSED';
        emit();
      }

      function updateConfig(patch) {
        Object.assign(config, patch || {});
        emit();
      }

      function getVirtualLocationState() {
        if (staticPin) {
          var wgsPin = CoordTransform.convert(staticPin.lat, staticPin.lon, staticPin.coordSystem || 'WGS84', 'WGS84');
          return {
            active: true,
            source: 'STATIC_PIN',
            wgsLat: wgsPin.lat,
            wgsLon: wgsPin.lon,
            altitude: Number(config.altitudeMeters || 42.0),
            accuracy: 4.5,
            speedMps: 0.0,
            bearingDeg: 0.0,
            timestampMs: Date.now()
          };
        }
        if (!route || status === 'IDLE') {
          return {
            active: false,
            source: 'NONE',
            wgsLat: 0,
            wgsLon: 0,
            altitude: Number(config.altitudeMeters || 42.0),
            accuracy: 6.0,
            speedMps: 0.0,
            bearingDeg: 0.0,
            timestampMs: Date.now()
          };
        }
        var pt = pointAtDistance(distanceAlong);
        var routeCs = (route.summary && route.summary.coordSystem) || 'WGS84';
        var wgs = CoordTransform.convert(pt.lat, pt.lon, routeCs, 'WGS84');
        var jitterM = status === 'PLAYING' ? clamp(Number(config.jitterMeters || 0), 0, 15) : 0;
        if (jitterM > 0) {
          var offN = (Math.random() * 2 - 1) * jitterM;
          var offE = (Math.random() * 2 - 1) * jitterM;
          wgs = GeoMath.offsetMeters(wgs.lat, wgs.lon, offN, offE);
        }
        var spd = status === 'PLAYING' ? currentEffectiveSpeedMps(pt) : 0.0;
        var brg = direction >= 0 ? (pt.bearingDeg || 0) : ((pt.bearingDeg || 0) + 180) % 360;
        var acc = status === 'PLAYING' ? (3.5 + Math.random() * 5.5) : 4.2;
        var alt = Number(config.altitudeMeters || pt.altitude || 42.0) + (status === 'PLAYING' ? (Math.random() * 1.4 - 0.7) : 0);
        return {
          active: true,
          source: 'ROUTE_PLAYBACK',
          wgsLat: wgs.lat,
          wgsLon: wgs.lon,
          altitude: alt,
          accuracy: acc,
          speedMps: spd,
          bearingDeg: brg,
          timestampMs: Date.now()
        };
      }

      function getSnapshot() {
        return {
          status: status,
          routeName: route && route.summary ? route.summary.name : '',
          routeId: route && route.summary ? route.summary.id : '',
          progress: totalDistance > 0 ? clamp(distanceAlong / totalDistance, 0, 1) : 0,
          distanceAlongMeters: distanceAlong,
          totalDistanceMeters: totalDistance,
          currentSpeedMps: currentEffectiveSpeedMps(pointAtDistance(distanceAlong)),
          lap: lap,
          direction: direction,
          hasStaticPin: !!staticPin
        };
      }

      return {
        loadRoute: loadRoute,
        setStaticPin: setStaticPin,
        clearStaticPin: clearStaticPin,
        step: step,
        play: play,
        pause: pause,
        togglePlayPause: togglePlayPause,
        stop: stop,
        seekProgress: seekProgress,
        updateConfig: updateConfig,
        getConfig: function () { return Object.assign({}, config); },
        getRoute: function () { return route; },
        getSnapshot: getSnapshot,
        getVirtualLocationState: getVirtualLocationState,
        onChange: function (fn) { if (typeof fn === 'function') listeners.push(fn); }
      };
    }

    return { create: create, buildDefaultConfig: buildDefaultConfig };
  })();

  // ==================== 5. Real Location Passthrough (Bidirectional Equal-Speed Pursuit) ====================
  var RealLocationPassthrough = (function () {
    var ARRIVAL_TOLERANCE_METERS = 3.0;
    var STALE_REAL_FIX_MS = 15000;
    var MAX_ACCEPT_ACCURACY_METERS = 200;

    function create(playbackEngine) {
      var phase = 'INACTIVE'; // INACTIVE | TRANSITING_TO_REAL | REAL_LIVE | RETURNING_TO_SIM
      var curWgs = null; // { lat, lon, speedMps, bearingDeg, altitude, accuracy }
      var realTargetWgs = null;
      var realFixError = '';
      var resumeSimOnReturn = false;
      var lastStepMs = 0;

      function getFallbackSimWgs() {
        var st = playbackEngine.getVirtualLocationState();
        if (st && st.active) return { lat: st.wgsLat, lon: st.wgsLon, altitude: st.altitude, bearingDeg: st.bearingDeg };
        return null;
      }

      function setRealFixError(msg) {
        if (msg) realFixError = String(msg);
      }

      function updateRealFix(lat, lon, accuracy, altitude, speedMps, headingDeg) {
        if (!isFinite(lat) || !isFinite(lon)) return;
        var acc = isFinite(accuracy) && accuracy > 0 ? accuracy : 8.0;
        if (acc > MAX_ACCEPT_ACCURACY_METERS) {
          if (!realTargetWgs) {
            realFixError = 'GPS 精度过低（±' + Math.round(acc) + 'm），等待精确锁定';
          }
          return;
        }
        realFixError = '';
        realTargetWgs = {
          lat: lat,
          lon: lon,
          accuracy: acc,
          altitude: isFinite(altitude) ? altitude : 42.0,
          speedMps: isFinite(speedMps) && speedMps >= 0 ? speedMps : 0.0,
          bearingDeg: isFinite(headingDeg) && headingDeg >= 0 ? headingDeg : 0.0,
          updatedAt: Date.now()
        };
        if (phase === 'REAL_LIVE' && !curWgs) {
          curWgs = Object.assign({}, realTargetWgs);
        }
      }

      function stepToward(target, dtSec, cfg, jitterM) {
        if (!curWgs || !target) return { arrived: true, remaining: 0 };
        var dist = GeoMath.haversineMeters(curWgs.lat, curWgs.lon, target.lat, target.lon);
        var baseSpeed = Math.max(0.5, Number(cfg.fixedSpeedMps || 2.8));
        var fluc = Math.max(0, Math.min(0.35, Number(cfg.speedFluctuation || 0.08)));
        var speed = baseSpeed * (1.0 + (Math.random() * 2.0 - 1.0) * fluc);
        var stepM = speed * dtSec;

        if (dist <= ARRIVAL_TOLERANCE_METERS || stepM >= dist) {
          curWgs = {
            lat: target.lat,
            lon: target.lon,
            altitude: target.altitude != null ? target.altitude : (cfg.altitudeMeters || 42),
            accuracy: 4.5 + Math.random() * 4.5,
            speedMps: speed,
            bearingDeg: GeoMath.bearingDegrees(curWgs.lat, curWgs.lon, target.lat, target.lon)
          };
          return { arrived: true, remaining: 0 };
        }

        var frac = stepM / dist;
        var nextLat = curWgs.lat + (target.lat - curWgs.lat) * frac;
        var nextLon = curWgs.lon + (target.lon - curWgs.lon) * frac;
        var brg = GeoMath.bearingDegrees(curWgs.lat, curWgs.lon, target.lat, target.lon);
        if (jitterM > 0) {
          var off = GeoMath.offsetMeters(nextLat, nextLon, (Math.random() * 2 - 1) * jitterM * 0.4, (Math.random() * 2 - 1) * jitterM * 0.4);
          nextLat = off.lat;
          nextLon = off.lon;
        }
        curWgs = {
          lat: nextLat,
          lon: nextLon,
          altitude: (curWgs.altitude || 42) + ((target.altitude || 42) - (curWgs.altitude || 42)) * frac,
          accuracy: 4.0 + Math.random() * 5.0,
          speedMps: speed,
          bearingDeg: brg
        };
        return { arrived: false, remaining: Math.max(0, dist - stepM) };
      }

      function enableRealLocation() {
        var snap = playbackEngine.getSnapshot();
        var sim = getFallbackSimWgs();
        var startLoc = (phase === 'RETURNING_TO_SIM' && curWgs) ? curWgs : sim;
        realFixError = '';
        if (realTargetWgs && (Date.now() - realTargetWgs.updatedAt) > STALE_REAL_FIX_MS) {
          realTargetWgs = null;
        }
        if (snap.status === 'PLAYING') {
          resumeSimOnReturn = true;
          playbackEngine.pause();
        }
        if (startLoc) {
          curWgs = {
            lat: startLoc.lat,
            lon: startLoc.lon,
            altitude: startLoc.altitude || 42.0,
            accuracy: 5.0,
            speedMps: Number(playbackEngine.getConfig().fixedSpeedMps || 2.8),
            bearingDeg: startLoc.bearingDeg || 0.0
          };
          phase = 'TRANSITING_TO_REAL';
        } else if (realTargetWgs) {
          curWgs = Object.assign({}, realTargetWgs);
          phase = 'REAL_LIVE';
        } else {
          curWgs = null;
          phase = 'REAL_LIVE';
        }
        lastStepMs = Date.now();
      }

      function returnToSimulated(autoPlayOnArrival) {
        realTargetWgs = null;
        realFixError = '';
        if (typeof autoPlayOnArrival === 'boolean') {
          resumeSimOnReturn = autoPlayOnArrival;
        }
        if (phase === 'INACTIVE') {
          if (autoPlayOnArrival === true) {
            resumeSimOnReturn = false;
            playbackEngine.play();
          }
          return;
        }
        var sim = getFallbackSimWgs();
        if (!sim || !curWgs) {
          phase = 'INACTIVE';
          if (resumeSimOnReturn) {
            resumeSimOnReturn = false;
            playbackEngine.play();
          }
          return;
        }
        phase = 'RETURNING_TO_SIM';
        lastStepMs = Date.now();
      }

      function setResumeOnArrival(flag) {
        resumeSimOnReturn = !!flag;
      }

      function disable() {
        phase = 'INACTIVE';
        resumeSimOnReturn = false;
        curWgs = null;
        realTargetWgs = null;
        realFixError = '';
        lastStepMs = 0;
      }

      function toggle() {
        if (phase === 'INACTIVE' || phase === 'RETURNING_TO_SIM') {
          enableRealLocation();
        } else {
          returnToSimulated(false);
        }
      }

      function tick(nowMs) {
        var tNow = typeof nowMs === 'number' ? nowMs : Date.now();
        var dtSec = lastStepMs > 0 ? Math.max(0.01, Math.min(1.5, (tNow - lastStepMs) / 1000.0)) : 0.2;
        lastStepMs = tNow;
        var cfg = playbackEngine.getConfig();

        if (phase === 'TRANSITING_TO_REAL') {
          if (realTargetWgs && curWgs) {
            var res = stepToward(realTargetWgs, dtSec, cfg, Number(cfg.jitterMeters || 0));
            if (res.arrived) phase = 'REAL_LIVE';
          }
        } else if (phase === 'REAL_LIVE') {
          if (realTargetWgs) {
            if (!curWgs) {
              curWgs = Object.assign({}, realTargetWgs);
            } else {
              var liveDist = GeoMath.haversineMeters(curWgs.lat, curWgs.lon, realTargetWgs.lat, realTargetWgs.lon);
              if (liveDist > 15.0) {
                stepToward(realTargetWgs, dtSec, cfg, 0);
              } else {
                curWgs = Object.assign({}, realTargetWgs);
              }
            }
          }
        } else if (phase === 'RETURNING_TO_SIM') {
          var sim = getFallbackSimWgs();
          if (!sim || !curWgs) {
            phase = 'INACTIVE';
            if (resumeSimOnReturn) {
              resumeSimOnReturn = false;
              playbackEngine.play();
            }
          } else {
            var ret = stepToward(sim, dtSec, cfg, Number(cfg.jitterMeters || 0));
            if (ret.arrived) {
              phase = 'INACTIVE';
              if (resumeSimOnReturn) {
                resumeSimOnReturn = false;
                playbackEngine.play();
              }
            }
          }
        }
        return getState();
      }

      function getState() {
        var remaining = 0;
        if (phase === 'TRANSITING_TO_REAL' && curWgs && realTargetWgs) {
          remaining = GeoMath.haversineMeters(curWgs.lat, curWgs.lon, realTargetWgs.lat, realTargetWgs.lon);
        } else if (phase === 'RETURNING_TO_SIM' && curWgs) {
          var sim = getFallbackSimWgs();
          if (sim) remaining = GeoMath.haversineMeters(curWgs.lat, curWgs.lon, sim.lat, sim.lon);
        }
        return {
          phase: phase,
          isUsingRealLocation: phase === 'TRANSITING_TO_REAL' || phase === 'REAL_LIVE',
          isTransitioningToReal: phase === 'TRANSITING_TO_REAL',
          isReturningToSim: phase === 'RETURNING_TO_SIM',
          isRealLive: phase === 'REAL_LIVE',
          willResumeOnArrival: resumeSimOnReturn,
          remainingTransitMeters: remaining,
          currentWgs: curWgs ? Object.assign({}, curWgs) : null,
          hasRealFix: !!realTargetWgs,
          realFixError: realFixError,
          realFixAccuracy: realTargetWgs ? realTargetWgs.accuracy : null,
          realTargetLat: realTargetWgs ? realTargetWgs.lat : null,
          realTargetLon: realTargetWgs ? realTargetWgs.lon : null
        };
      }

      return {
        enableRealLocation: enableRealLocation,
        returnToSimulated: returnToSimulated,
        setResumeOnArrival: setResumeOnArrival,
        setRealFixError: setRealFixError,
        disable: disable,
        toggle: toggle,
        updateRealFix: updateRealFix,
        tick: tick,
        getState: getState
      };
    }

    return { create: create };
  })();

  // ==================== 6. NEU RunFilter Catalog & Engine ====================
  var NeuRunFilterCatalog = (function () {
    var zones = [
      {
        zoneId: 'hunnan',
        zoneName: '浑南校区田径场',
        checkpoints: [
          { id: 4, zoneId: 'hunnan', zoneName: '浑南校区田径场', shortName: '浑南·南', positionLabel: '体育场南', coordLabel: '41.6529, 123.4201' },
          { id: 5, zoneId: 'hunnan', zoneName: '浑南校区田径场', shortName: '浑南·东', positionLabel: '体育场东', coordLabel: '41.6533, 123.4207' },
          { id: 6, zoneId: 'hunnan', zoneName: '浑南校区田径场', shortName: '浑南·北', positionLabel: '体育场北', coordLabel: '41.6545, 123.4201' },
          { id: 7, zoneId: 'hunnan', zoneName: '浑南校区田径场', shortName: '浑南·东北', positionLabel: '体育场东北', coordLabel: '41.6541, 123.4207' }
        ]
      },
      {
        zoneId: 'wusi',
        zoneName: '南湖校区五四体育场',
        checkpoints: [
          { id: 1, zoneId: 'wusi', zoneName: '南湖校区五四体育场', shortName: '南湖五四·西', positionLabel: '田径场西', coordLabel: '41.7670, 123.4231' },
          { id: 2, zoneId: 'wusi', zoneName: '南湖校区五四体育场', shortName: '南湖五四·东南', positionLabel: '田径场东南', coordLabel: '41.7674, 123.4239' },
          { id: 3, zoneId: 'wusi', zoneName: '南湖校区五四体育场', shortName: '南湖五四·东北', positionLabel: '田径场东北', coordLabel: '41.7683, 123.4240' },
          { id: 8, zoneId: 'wusi', zoneName: '南湖校区五四体育场', shortName: '南湖五四·东', positionLabel: '田径场东', coordLabel: '41.7677, 123.4240' }
        ]
      },
      {
        zoneId: 'wuwu',
        zoneName: '南湖校区五五体育场',
        checkpoints: [
          { id: 9, zoneId: 'wuwu', zoneName: '南湖校区五五体育场', shortName: '南湖五五·北', positionLabel: '五五北', coordLabel: '41.7662, 123.4141' },
          { id: 10, zoneId: 'wuwu', zoneName: '南湖校区五五体育场', shortName: '南湖五五·东北', positionLabel: '五五东北', coordLabel: '41.7657, 123.4147' },
          { id: 11, zoneId: 'wuwu', zoneName: '南湖校区五五体育场', shortName: '南湖五五·东南', positionLabel: '五五东南', coordLabel: '41.7650, 123.4146' },
          { id: 12, zoneId: 'wuwu', zoneName: '南湖校区五五体育场', shortName: '南湖五五·南', positionLabel: '五五南', coordLabel: '41.7646, 123.4141' }
        ]
      }
    ];

    var knownById = Object.create(null);
    zones.forEach(function (z) {
      z.checkpoints.forEach(function (cp) { knownById[cp.id] = cp; });
    });

    function sanitizeIds(ids) {
      var seen = Object.create(null);
      var out = [];
      if (!Array.isArray(ids)) return out;
      for (var i = 0; i < ids.length; i++) {
        var n = parseInt(ids[i], 10);
        if (!isNaN(n) && n > 0 && !seen[n]) {
          seen[n] = true;
          out.push(n);
        }
      }
      return out;
    }

    function shortNameFor(id, address) {
      if (knownById[id]) return knownById[id].shortName;
      var clean = String(address || '').replace(/\s+/g, '');
      return clean || ('点位 ' + id);
    }

    function remainingInZone(zone, excludedIds) {
      var set = Object.create(null);
      (excludedIds || []).forEach(function (id) { set[id] = true; });
      var c = 0;
      zone.checkpoints.forEach(function (cp) { if (!set[cp.id]) c++; });
      return c;
    }

    function underMinimumZones(excludedIds, minRecommended) {
      var minKeep = minRecommended == null ? 2 : minRecommended;
      return zones.filter(function (z) { return remainingInZone(z, excludedIds) < minKeep; });
    }

    function isNeuRunUrl(url) {
      if (!url) return false;
      var low = String(url).toLowerCase();
      return low.indexOf('bdlp_h5_fitness_test') >= 0 || low.indexOf('tybzhtypt') >= 0;
    }

    return {
      zones: zones,
      knownById: knownById,
      sanitizeIds: sanitizeIds,
      shortNameFor: shortNameFor,
      remainingInZone: remainingInZone,
      underMinimumZones: underMinimumZones,
      isNeuRunUrl: isNeuRunUrl
    };
  })();

  function createRunFilterEngine(root, initialConfig, maskNativeFn) {
    var RF_MAX_DEPTH = 9;
    var RF_BUDGET = 4000;
    var rfLastUrl = '';
    var origJsonParse = root.JSON && typeof root.JSON.parse === 'function' ? root.JSON.parse : null;
    var maskFn = typeof maskNativeFn === 'function' ? maskNativeFn : function (fn) { return fn; };

    function normalizeConfig(raw) {
      var cfg = raw && typeof raw === 'object' ? raw : {};
      var minKeep = parseInt(cfg.minKeepPerZone, 10);
      if (isNaN(minKeep) || minKeep < 0) minKeep = 0;
      if (minKeep > 2) minKeep = 2;
      return {
        enabled: cfg.enabled !== false,
        excludedIds: NeuRunFilterCatalog.sanitizeIds(cfg.excludedIds),
        minKeepPerZone: minKeep
      };
    }

    var rfConfig = normalizeConfig(initialConfig);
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

    function isActiveUrl() {
      try {
        var href = String((root.location && root.location.href) || '');
        return NeuRunFilterCatalog.isNeuRunUrl(href);
      } catch (e) {
        return false;
      }
    }

    function canFilter() {
      return isActiveUrl() && rfConfig.enabled && rfConfig.excludedIds.length > 0;
    }

    function isExcludedItem(item) {
      if (!item || typeof item !== 'object') return false;
      var v = item.vena_point_id;
      if (v === undefined || v === null || v === '') return false;
      var n = parseInt(v, 10);
      return !isNaN(n) && n > 0 && rfConfig.excludedIds.indexOf(n) >= 0;
    }

    function recordSeen(obj) {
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

    function isSkippableNode(o) {
      if (!o || typeof o !== 'object') return true;
      if (o === root || (root.document && o === root.document)) return true;
      if (typeof o.nodeType === 'number') return true;
      if (o instanceof Date || o instanceof RegExp) return true;
      if (typeof ArrayBuffer !== 'undefined' && ArrayBuffer.isView && ArrayBuffer.isView(o)) return true;
      return false;
    }

    function deepWalk(o, d, allowMutate, seen) {
      if (d > RF_MAX_DEPTH || rfState.budget++ > RF_BUDGET || isSkippableNode(o)) return o;
      if (seen) {
        if (seen.has(o)) return o;
        try { seen.add(o); } catch (e) {}
      }

      if (Array.isArray(o)) {
        var hit = 0;
        for (var j = 0; j < o.length; j++) {
          var it = o[j];
          if (it && typeof it === 'object' && it.vena_point_id != null) recordSeen(it);
          if (allowMutate && isExcludedItem(it)) hit++;
        }
        if (allowMutate && hit > 0 && rfConfig.minKeepPerZone > 0 && (o.length - hit) < rfConfig.minKeepPerZone) {
          rfState.blockedCount += hit;
          for (var b = 0; b < o.length; b++) deepWalk(o[b], d + 1, allowMutate, seen);
          return o;
        }
        if (allowMutate && hit > 0) {
          for (var i = o.length - 1; i >= 0; i--) {
            var item = o[i];
            if (isExcludedItem(item)) {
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
            deepWalk(item, d + 1, allowMutate, seen);
          }
        } else {
          for (var k = 0; k < o.length; k++) deepWalk(o[k], d + 1, allowMutate, seen);
        }
        return o;
      }

      recordSeen(o);
      if (!rfState.zoneName && o.run_zone_name) rfState.zoneName = String(o.run_zone_name);
      for (var prop in o) {
        if (!prop || prop.charAt(0) === '_' || prop.charAt(0) === '$') continue;
        var v;
        try { v = o[prop]; } catch (e) { continue; }
        if (v && typeof v === 'object') {
          deepWalk(v, d + 1, allowMutate, seen);
        } else if (typeof v === 'string' && v.indexOf('vena_point_id') >= 0 && origJsonParse) {
          var firstCh = v.charAt(0);
          if (firstCh === '{' || firstCh === '[') {
            try {
              var sub = origJsonParse(v);
              var cutBefore = rfState.cutCount;
              deepWalk(sub, d + 1, allowMutate, seen);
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

    function patchObj(o, srcTag) {
      if (!isActiveUrl() || isSkippableNode(o)) return o;
      var allowMutate = canFilter();
      rfState.budget = 0;
      var before = rfState.cutCount;
      var seen = typeof WeakSet === 'function' ? new WeakSet() : null;
      try { deepWalk(o, 0, allowMutate, seen); } catch (e) {}
      if (allowMutate && rfState.cutCount !== before) {
        rfState.lastSrc = srcTag || rfState.lastSrc || 'deep';
      }
      return o;
    }

    function hookStore() {
      try {
        if (!isActiveUrl()) return false;
        var app = typeof root.getApp === 'function' ? root.getApp() : null;
        var vm = app && app.$vm;
        var store = vm && vm.$store;
        if (!store) return false;
        if (store.__copyRouteRfHooked) return true;
        if (typeof store.commit === 'function') {
          var origCommit = store.commit;
          store.commit = maskFn(function commit(type, payload) {
            try {
              if (payload && typeof payload === 'object') patchObj(payload, 'store.commit');
            } catch (e) {}
            return origCommit.apply(this, arguments);
          }, 'commit');
        }
        if (typeof store.dispatch === 'function') {
          var origDispatch = store.dispatch;
          store.dispatch = maskFn(function dispatch(type, payload) {
            try {
              if (payload && typeof payload === 'object') patchObj(payload, 'store.dispatch');
            } catch (e) {}
            return origDispatch.apply(this, arguments);
          }, 'dispatch');
        }
        try {
          Object.defineProperty(store, '__copyRouteRfHooked', { value: true, enumerable: false, configurable: true });
        } catch (e) { store.__copyRouteRfHooked = true; }
        return true;
      } catch (e) {
        return false;
      }
    }

    function syncStorage() {
      try {
        if (!isActiveUrl() || !root.localStorage || !origJsonParse) return;
        var allowMutate = canFilter();
        for (var i = 0; i < root.localStorage.length; i++) {
          var k = root.localStorage.key(i);
          if (!k || k.indexOf('copyroute_') === 0 || k === 'runfilter.exclude' || k === 'runfilter.off') continue;
          var raw;
          try { raw = root.localStorage.getItem(k); } catch (e) { continue; }
          if (!raw || raw.indexOf('vena_point_id') < 0) continue;
          var obj;
          try { obj = origJsonParse(raw); } catch (e) { continue; }
          var before = rfState.cutCount;
          rfState.budget = 0;
          var seenStorage = typeof WeakSet === 'function' ? new WeakSet() : null;
          try { deepWalk(obj, 0, allowMutate, seenStorage); } catch (e) {}
          if (allowMutate && rfState.cutCount !== before) {
            try { root.localStorage.setItem(k, JSON.stringify(obj)); } catch (e) {}
            rfState.lastSrc = rfState.lastSrc || 'storage';
          }
        }
      } catch (e) {}
    }

    function sweep() {
      try {
        if (!isActiveUrl()) return false;
        var app = typeof root.getApp === 'function' ? root.getApp() : null;
        var vm = app && app.$vm;
        if (!vm) return false;
        try {
          if (vm.$store && vm.$store.state) patchObj(vm.$store.state, 'store.state');
        } catch (e) {}
        (function walkComp(comp, depth) {
          if (!comp || depth > 8) return;
          try { if (comp.$data) patchObj(comp.$data, 'component'); } catch (e) {}
          var children = comp.$children || [];
          for (var i = 0; i < children.length; i++) walkComp(children[i], depth + 1);
        })(vm, 0);
        return true;
      } catch (e) {
        return false;
      }
    }

    function installHooks() {
      if (origJsonParse && !origJsonParse.__copyRouteRfHooked) {
        var hookedJsonParse = maskFn(function parse(text, reviver) {
          var res = origJsonParse.apply(root.JSON, arguments);
          try {
            if (!reviver && isActiveUrl() && typeof text === 'string' && text.indexOf('vena_point_id') >= 0) {
              patchObj(res, 'JSON.parse');
            }
          } catch (e) {}
          return res;
        }, 'parse');
        hookedJsonParse.__copyRouteRfHooked = true;
        try {
          Object.defineProperty(root.JSON, 'parse', { value: hookedJsonParse, writable: true, configurable: true });
        } catch (e) {
          try { root.JSON.parse = hookedJsonParse; } catch (e2) {}
        }
      }
    }

    function applyConfig(nextCfg) {
      rfConfig = normalizeConfig(nextCfg);
      rfState.cutCount = 0;
      rfState.blockedCount = 0;
      rfState.lastCutAt = '';
      rfState.lastSrc = '';
      rfState.removedMap = Object.create(null);
      rfState.removedIds = [];
      if (isActiveUrl()) {
        hookStore();
        sweep();
        syncStorage();
      }
    }

    function getTelemetry() {
      var seenPoints = Object.keys(rfState.seenMap).map(function (k) {
        return rfState.seenMap[k];
      });
      return {
        activeOnPage: isActiveUrl(),
        enabled: rfConfig.enabled,
        zoneName: rfState.zoneName,
        cutCount: rfState.cutCount,
        blockedCount: rfState.blockedCount,
        lastCutAt: rfState.lastCutAt,
        lastSrc: rfState.lastSrc,
        livePointCount: rfState.lastLivePointCount,
        removedIds: rfState.removedIds.slice(),
        seenPoints: seenPoints
      };
    }

    installHooks();
    if (isActiveUrl()) {
      syncStorage();
      hookStore();
      var ticks = 0;
      if (typeof root.setInterval === 'function') {
        var iv = root.setInterval(function () {
          ticks++;
          try {
            hookStore();
            if (!root.document || !root.document.hidden) sweep();
            if (ticks % 2 === 0) syncStorage();
          } catch (e) {}
          if (ticks >= 60 && typeof root.clearInterval === 'function') {
            try { root.clearInterval(iv); } catch (e) {}
          }
        }, 1000);
      }
    }

    return {
      applyConfig: applyConfig,
      getConfig: function () { return Object.assign({}, rfConfig); },
      getTelemetry: getTelemetry,
      hookStore: hookStore,
      sweep: sweep,
      syncStorage: syncStorage,
      isActiveUrl: isActiveUrl
    };
  }

  // ==================== 7. Geolocation & Sensor Shim (Anti-Detect + Jump Guard) ====================
  function createGeoShim(root) {
    var NATIVE_STALL_TIMEOUT_MS = 5000;
    var MAX_HANDOFF_BRIDGE_SPEED_MPS = 8.0;
    var BRIDGE_TICK_MS = 500;

    function maskNative(fn, name) {
      if (typeof fn !== 'function') return fn;
      var nativeStr = 'function ' + (name || fn.name || '') + '() { [native code] }';
      try {
        Object.defineProperty(fn, 'toString', {
          value: function toString() { return nativeStr; },
          writable: true,
          configurable: true
        });
      } catch (e) {}
      return fn;
    }

    var state = {
      active: false,
      spoofEnabled: true,
      useRealLocation: false,
      coordSystem: 'WGS84',
      latitude: 0,
      longitude: 0,
      altitude: 42.0,
      accuracy: 5.0,
      altitudeAccuracy: 6.0,
      heading: 0,
      speed: 0,
      sensorEnabled: true
    };

    var watchers = new Map();
    var pendingOnce = new Set();
    var nextWatchId = 1;
    var nativeWatchId = null;
    var nativeWatchFallbackUsed = false;
    var deliverCount = 0;
    var lastGlobalLat = null;
    var lastGlobalLon = null;
    var lastGlobalAt = 0;

    function recordDelivered(lat, lon, ts) {
      if (isFinite(lat) && isFinite(lon)) {
        lastGlobalLat = lat;
        lastGlobalLon = lon;
        lastGlobalAt = ts || Date.now();
      }
    }
    var onRealFixCb = null;
    var onPermissionErrorCb = null;

    var origGeoObj = root.navigator && root.navigator.geolocation ? root.navigator.geolocation : null;
    var origGeoProto = root.Geolocation && root.Geolocation.prototype ? root.Geolocation.prototype : null;
    var origGetCurrent = origGeoObj && typeof origGeoObj.getCurrentPosition === 'function'
      ? origGeoObj.getCurrentPosition.bind(origGeoObj) : null;
    var origWatch = origGeoObj && typeof origGeoObj.watchPosition === 'function'
      ? origGeoObj.watchPosition.bind(origGeoObj) : null;
    var origClear = origGeoObj && typeof origGeoObj.clearWatch === 'function'
      ? origGeoObj.clearWatch.bind(origGeoObj) : null;

    function makeGeoError(code, msg) {
      return { code: code, message: msg, PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 };
    }

    function makePosition(st) {
      // Build plain own-property objects to avoid WebKit prototype Illegal invocation on floorLevel/etc.
      var data = {
        latitude: st.latitude,
        longitude: st.longitude,
        altitude: st.altitude,
        accuracy: st.accuracy,
        altitudeAccuracy: st.altitudeAccuracy,
        heading: st.heading,
        speed: st.speed
      };
      var coords = Object.assign({}, data);
      Object.defineProperty(coords, 'toJSON', {
        value: maskNative(function toJSON() { return Object.assign({}, data); }, 'toJSON'),
        enumerable: false,
        configurable: true
      });

      var ts = Date.now();
      var pos = { coords: coords, timestamp: ts };
      Object.defineProperty(pos, 'toJSON', {
        value: maskNative(function toJSON() { return { coords: coords.toJSON(), timestamp: ts }; }, 'toJSON'),
        enumerable: false,
        configurable: true
      });
      return pos;
    }

    function clearFallbackTimer(w) {
      if (w && w.fallbackTimerId !== null) {
        try { root.clearTimeout(w.fallbackTimerId); } catch (e) {}
        w.fallbackTimerId = null;
      }
    }

    function clearBridgeTimer(w) {
      if (w && w.bridgeTimerId !== null) {
        try { root.clearInterval(w.bridgeTimerId); } catch (e) {}
        w.bridgeTimerId = null;
      }
      if (w) w.pendingBridgeTarget = null;
    }

    function cloneWithCoords(rawPos, lat, lon, speedVal) {
      var c = rawPos && rawPos.coords ? rawPos.coords : {};
      var ts = Date.now();
      return makePosition({
        latitude: lat,
        longitude: lon,
        altitude: c.altitude != null ? c.altitude : 42.0,
        accuracy: c.accuracy != null ? c.accuracy : 6.0,
        altitudeAccuracy: c.altitudeAccuracy != null ? c.altitudeAccuracy : 6.0,
        heading: c.heading != null ? c.heading : 0,
        speed: speedVal != null ? speedVal : (c.speed || 0),
        timestamp: ts
      });
    }

    function deliverWithJumpGuard(w, rawPos, targetLat, targetLon) {
      if (!w || !w.activeWatcher || typeof w.success !== 'function') return;
      var now = Date.now();
      if (w.lastDeliveredLat === null || w.lastDeliveredLon === null || !isFinite(targetLat) || !isFinite(targetLon)) {
        clearBridgeTimer(w);
        try { w.success(rawPos); } catch (e) {}
        w.lastDeliveredLat = isFinite(targetLat) ? targetLat : null;
        w.lastDeliveredLon = isFinite(targetLon) ? targetLon : null;
        w.lastDeliveredAt = now;
        return;
      }
      var dist = GeoMath.haversineMeters(w.lastDeliveredLat, w.lastDeliveredLon, targetLat, targetLon);
      var dtSec = w.lastDeliveredAt > 0 ? Math.max(0.25, (now - w.lastDeliveredAt) / 1000.0) : 1.0;
      var maxStep = Math.max(4.0, MAX_HANDOFF_BRIDGE_SPEED_MPS * dtSec);
      if (dist <= maxStep) {
        clearBridgeTimer(w);
        try { w.success(rawPos); } catch (e) {}
        w.lastDeliveredLat = targetLat;
        w.lastDeliveredLon = targetLon;
        w.lastDeliveredAt = now;
        return;
      }
      w.pendingBridgeTarget = { lat: targetLat, lon: targetLon, rawPos: rawPos };
      if (w.bridgeTimerId !== null) return;
      w.bridgeTimerId = root.setInterval(function () {
        if (!w.activeWatcher || !w.pendingBridgeTarget) {
          clearBridgeTimer(w);
          return;
        }
        var t = w.pendingBridgeTarget;
        var curLat = w.lastDeliveredLat;
        var curLon = w.lastDeliveredLon;
        var rem = GeoMath.haversineMeters(curLat, curLon, t.lat, t.lon);
        var stepM = MAX_HANDOFF_BRIDGE_SPEED_MPS * (BRIDGE_TICK_MS / 1000.0);
        if (rem <= stepM) {
          clearBridgeTimer(w);
          try { w.success(t.rawPos); } catch (e) {}
          w.lastDeliveredLat = t.lat;
          w.lastDeliveredLon = t.lon;
          w.lastDeliveredAt = Date.now();
          return;
        }
        var frac = stepM / rem;
        var nextLat = curLat + (t.lat - curLat) * frac;
        var nextLon = curLon + (t.lon - curLon) * frac;
        var bridgePos = cloneWithCoords(t.rawPos, nextLat, nextLon, MAX_HANDOFF_BRIDGE_SPEED_MPS);
        try { w.success(bridgePos); } catch (e) {}
        w.lastDeliveredLat = nextLat;
        w.lastDeliveredLon = nextLon;
        w.lastDeliveredAt = Date.now();
      }, BRIDGE_TICK_MS);
    }

    function startNativeWatchForPassthrough() {
      if (nativeWatchId !== null || !origWatch) return;
      try {
        nativeWatchId = origWatch(
          function (pos) {
            if (pos && pos.coords && typeof onRealFixCb === 'function') {
              onRealFixCb(
                pos.coords.latitude,
                pos.coords.longitude,
                pos.coords.accuracy,
                pos.coords.altitude,
                pos.coords.speed,
                pos.coords.heading
              );
            }
          },
          function (err) {
            if (typeof onPermissionErrorCb === 'function') onPermissionErrorCb(err);
          },
          { enableHighAccuracy: true, maximumAge: 3000, timeout: 12000 }
        );
      } catch (e) {}
    }

    function stopNativeWatchForPassthrough() {
      if (nativeWatchId !== null && origClear) {
        try { origClear(nativeWatchId); } catch (e) {}
      }
      nativeWatchId = null;
    }

    function shouldPassthroughNative() {
      return !state.spoofEnabled || (!!state.useRealLocation && !state.active);
    }

    function spoofedGetCurrentPosition(success, error, options) {
      if (shouldPassthroughNative() && origGetCurrent) {
        return origGetCurrent(success, error, options);
      }
      if (state.active) {
        if (typeof success === 'function') {
          var pos = makePosition(state);
          root.setTimeout(function () {
            try { success(pos); } catch (e) {}
          }, 8);
        }
        return;
      }
      var timeoutMs = options && typeof options.timeout === 'number' && options.timeout > 0 ? options.timeout : 10000;
      var w = { success: success, error: error, settled: false, timerId: null };
      pendingOnce.add(w);
      w.timerId = root.setTimeout(function () {
        if (w.settled) return;
        w.settled = true;
        pendingOnce.delete(w);
        if (typeof error === 'function') {
          try { error(makeGeoError(3, 'Position acquisition timed out')); } catch (e) {}
        }
      }, timeoutMs);
    }

    function spoofedWatchPosition(success, error, options) {
      var id = nextWatchId++;
      var w = {
        id: id,
        success: success,
        error: error,
        options: options,
        notifiedUnavailable: false,
        nativeId: null,
        activeWatcher: true,
        nativeDelivered: false,
        fallbackTimerId: null,
        bridgeTimerId: null,
        pendingBridgeTarget: null,
        lastDeliveredLat: null,
        lastDeliveredLon: null,
        lastDeliveredAt: 0
      };
      watchers.set(id, w);

      if (shouldPassthroughNative() && origWatch) {
        attachNativeWatcher(w);
      } else if (state.active && typeof success === 'function') {
        var pos = makePosition(state);
        w.lastDeliveredLat = state.latitude;
        w.lastDeliveredLon = state.longitude;
        w.lastDeliveredAt = Date.now();
        root.setTimeout(function () {
          if (watchers.has(id)) {
            try { success(pos); } catch (e) {}
          }
        }, 10);
      }
      return id;
    }

    function attachNativeWatcher(w) {
      if (!w || w.nativeId !== null || !origWatch) return;
      clearFallbackTimer(w);
      w.nativeDelivered = false;
      try {
        w.nativeId = origWatch(
          function (pos) {
            if (!w.activeWatcher || !shouldPassthroughNative()) return;
            w.nativeDelivered = true;
            clearFallbackTimer(w);
            if (pos && pos.coords) {
              if (typeof onRealFixCb === 'function') {
                onRealFixCb(pos.coords.latitude, pos.coords.longitude, pos.coords.accuracy, pos.coords.altitude, pos.coords.speed, pos.coords.heading);
              }
              deliverWithJumpGuard(w, pos, pos.coords.latitude, pos.coords.longitude);
            }
          },
          function (err) {
            if (!w.activeWatcher || !shouldPassthroughNative()) return;
            if (!w.nativeDelivered && err && err.code !== 1 && state.active) {
              clearFallbackTimer(w);
              var fb = makePosition(state);
              deliverWithJumpGuard(w, fb, state.latitude, state.longitude);
              return;
            }
            if (typeof w.error === 'function') {
              try { w.error(err); } catch (e) {}
            }
          },
          w.options
        );
      } catch (e) {}

      w.fallbackTimerId = root.setTimeout(function () {
        if (!w.activeWatcher || !shouldPassthroughNative() || w.nativeDelivered) return;
        if (state.active) {
          var fb = makePosition(state);
          deliverWithJumpGuard(w, fb, state.latitude, state.longitude);
        }
      }, NATIVE_STALL_TIMEOUT_MS);
    }

    function detachNativeWatcher(w) {
      clearFallbackTimer(w);
      clearBridgeTimer(w);
      if (w && w.nativeId !== null && origClear) {
        try { origClear(w.nativeId); } catch (e) {}
      }
      if (w) w.nativeId = null;
    }

    function spoofedClearWatch(id) {
      var w = watchers.get(id);
      if (w) {
        w.activeWatcher = false;
        detachNativeWatcher(w);
      }
      watchers.delete(id);
    }

    function installHooks() {
      var wrappedGet = maskNative(spoofedGetCurrentPosition, 'getCurrentPosition');
      var wrappedWatch = maskNative(spoofedWatchPosition, 'watchPosition');
      var wrappedClear = maskNative(spoofedClearWatch, 'clearWatch');

      [origGeoProto, origGeoObj].forEach(function (target) {
        if (!target) return;
        try {
          Object.defineProperty(target, 'getCurrentPosition', { value: wrappedGet, writable: true, configurable: true });
          Object.defineProperty(target, 'watchPosition', { value: wrappedWatch, writable: true, configurable: true });
          Object.defineProperty(target, 'clearWatch', { value: wrappedClear, writable: true, configurable: true });
        } catch (e) {
          try {
            target.getCurrentPosition = wrappedGet;
            target.watchPosition = wrappedWatch;
            target.clearWatch = wrappedClear;
          } catch (e2) {}
        }
      });

      // Permissions API hook
      try {
        if (root.navigator && root.navigator.permissions && typeof root.navigator.permissions.query === 'function') {
          var perms = root.navigator.permissions;
          var origQuery = perms.query.bind(perms);
          if (!origQuery.__copyRouteHooked) {
            var wrappedQuery = maskNative(function query(desc) {
              if (desc && desc.name === 'geolocation' && state.spoofEnabled) {
                return Promise.resolve({
                  name: 'geolocation',
                  state: 'granted',
                  status: 'granted',
                  onchange: null,
                  addEventListener: maskNative(function () {}, 'addEventListener'),
                  removeEventListener: maskNative(function () {}, 'removeEventListener'),
                  dispatchEvent: maskNative(function () { return true; }, 'dispatchEvent')
                });
              }
              return origQuery(desc);
            }, 'query');
            wrappedQuery.__copyRouteHooked = true;
            Object.defineProperty(perms, 'query', { value: wrappedQuery, writable: true, configurable: true });
          }
        }
      } catch (e) {}

      // iOS Safari DeviceMotion / DeviceOrientation permission hook
      ['DeviceMotionEvent', 'DeviceOrientationEvent'].forEach(function (clsName) {
        try {
          var cls = root[clsName];
          if (cls && typeof cls.requestPermission === 'function' && !cls.requestPermission.__copyRouteHooked) {
            var origReq = cls.requestPermission.bind(cls);
            var wrappedReq = maskNative(function requestPermission() {
              if (state.sensorEnabled && state.spoofEnabled) {
                return Promise.resolve('granted');
              }
              return origReq();
            }, 'requestPermission');
            wrappedReq.__copyRouteHooked = true;
            Object.defineProperty(cls, 'requestPermission', { value: wrappedReq, writable: true, configurable: true });
          }
        } catch (e) {}
      });
    }

    function pushLocationState(next) {
      var prevPassthrough = shouldPassthroughNative();
      Object.assign(state, next || {});
      var nowPassthrough = shouldPassthroughNative();

      if (prevPassthrough !== nowPassthrough) {
        watchers.forEach(function (w) {
          if (nowPassthrough) attachNativeWatcher(w);
          else detachNativeWatcher(w);
        });
      }

      if (state.active) {
        if (pendingOnce.size) {
          var pos = makePosition(state);
          var list = Array.from(pendingOnce);
          pendingOnce.clear();
          list.forEach(function (w) {
            if (w.settled) return;
            w.settled = true;
            if (w.timerId !== null) try { root.clearTimeout(w.timerId); } catch (e) {}
            if (typeof w.success === 'function') try { w.success(pos); } catch (e) {}
          });
        }
        if (!nowPassthrough) {
          var snapPos = makePosition(state);
          watchers.forEach(function (w) {
            if (!w.activeWatcher || typeof w.success !== 'function') return;
            deliverWithJumpGuard(w, snapPos, state.latitude, state.longitude);
          });
        }
      }

      // Synthetic step / heading events only while moving in spoof mode
      if (state.sensorEnabled && state.spoofEnabled && state.active && state.speed > 0.05 && typeof root.dispatchEvent === 'function' && typeof root.Event === 'function') {
        try {
          var phase = (Date.now() % 1000) / 1000.0 * Math.PI * 2;
          var motionEv = new root.Event('devicemotion');
          motionEv.acceleration = { x: Math.sin(phase) * 0.4, y: Math.cos(phase) * 1.1, z: Math.sin(phase * 2) * 0.8 };
          motionEv.accelerationIncludingGravity = { x: Math.sin(phase) * 0.4, y: Math.cos(phase) * 1.1, z: 9.81 + Math.sin(phase * 2) * 0.8 };
          motionEv.rotationRate = { alpha: 0, beta: 0, gamma: 0 };
          motionEv.interval = 200;
          root.dispatchEvent(motionEv);

          var orientEv = new root.Event('deviceorientation');
          orientEv.alpha = (360 - (state.heading || 0) + 360) % 360;
          orientEv.beta = 42.0;
          orientEv.gamma = 0.0;
          orientEv.absolute = true;
          root.dispatchEvent(orientEv);
        } catch (e) {}
      }
    }

    function requestSingleNativeFix(onSuccess, onError) {
      if (!origGetCurrent) {
        if (typeof onError === 'function') onError(new Error('当前浏览器不支持定位接口'));
        return;
      }
      origGetCurrent(
        function (pos) {
          if (pos && pos.coords && typeof onSuccess === 'function') onSuccess(pos.coords);
        },
        function (err) {
          if (typeof onError === 'function') onError(err);
        },
        { enableHighAccuracy: true, timeout: 10000, maximumAge: 10000 }
      );
    }

    installHooks();

    return {
      maskNative: maskNative,
      pushLocationState: pushLocationState,
      startNativeWatchForPassthrough: startNativeWatchForPassthrough,
      stopNativeWatchForPassthrough: stopNativeWatchForPassthrough,
      requestSingleNativeFix: requestSingleNativeFix,
      setCallbacks: function (cbs) {
        onRealFixCb = cbs && cbs.onRealFix;
        onPermissionErrorCb = cbs && cbs.onPermissionError;
      },
      getState: function () { return Object.assign({}, state); },
      getWatcherCount: function () { return watchers.size; }
    };
  }

  // ==================== 8. Persistent Store & Sync (Split Meta/Routes + GM4 + Debounce) ====================
  function createStore() {
    var listeners = [];
    var bc = null;
    var metaDebounceTimer = null;
    try {
      if (!IS_NODE && typeof BroadcastChannel !== 'undefined') {
        bc = new BroadcastChannel(CHANNEL_NAME);
      }
    } catch (e) {}

    function defaultMeta() {
      return {
        config: PlaybackEngine.buildDefaultConfig(),
        runFilter: { enabled: true, excludedIds: [], minKeepPerZone: 2 },
        activeRouteId: '',
        staticPin: null,
        hudPos: { x: null, y: null, minimized: false },
        uiVersion: 1
      };
    }

    function readSyncKey(key) {
      try {
        if (typeof GM_getValue === 'function') {
          var val = GM_getValue(key, null);
          if (val) return typeof val === 'string' ? JSON.parse(val) : val;
        }
      } catch (e) {}
      try {
        if (!IS_NODE && PAGE_WIN.localStorage) {
          var s = PAGE_WIN.localStorage.getItem(key);
          if (s) return JSON.parse(s);
        }
      } catch (e) {}
      return null;
    }

    function writeKey(key, obj) {
      var json = JSON.stringify(obj);
      try {
        if (typeof GM_setValue === 'function') GM_setValue(key, json);
      } catch (e) {}
      try {
        if (typeof GM !== 'undefined' && GM && typeof GM.setValue === 'function') {
          GM.setValue(key, json).catch(function () {});
        }
      } catch (e) {}
      try {
        if (!IS_NODE && PAGE_WIN.localStorage) PAGE_WIN.localStorage.setItem(key, json);
      } catch (e) {}
      return json;
    }

    function normalizeMeta(raw) {
      var def = defaultMeta();
      if (!raw || typeof raw !== 'object') return def;
      return {
        config: Object.assign(def.config, raw.config || {}),
        runFilter: Object.assign(def.runFilter, raw.runFilter || {}),
        activeRouteId: typeof raw.activeRouteId === 'string' ? raw.activeRouteId : '',
        staticPin: raw.staticPin && isFinite(raw.staticPin.lat) ? raw.staticPin : null,
        hudPos: Object.assign(def.hudPos, raw.hudPos || {}),
        uiVersion: 1
      };
    }

    function readInitialState() {
      var metaRaw = readSyncKey(STORE_META_KEY);
      var routesRaw = readSyncKey(STORE_ROUTES_KEY);
      if (!metaRaw && !routesRaw) {
        var legacy = readSyncKey(STORE_KEY);
        if (legacy && typeof legacy === 'object') {
          metaRaw = legacy;
          routesRaw = legacy.routes;
        }
      }
      return {
        meta: normalizeMeta(metaRaw),
        routes: Array.isArray(routesRaw) ? routesRaw : []
      };
    }

    var state = readInitialState();

    function getCombined() {
      return {
        config: state.meta.config,
        runFilter: state.meta.runFilter,
        activeRouteId: state.meta.activeRouteId,
        staticPin: state.meta.staticPin,
        hudPos: state.meta.hudPos,
        routes: state.routes,
        uiVersion: 1
      };
    }

    function emit() {
      var combined = getCombined();
      for (var i = 0; i < listeners.length; i++) {
        try { listeners[i](combined); } catch (e) {}
      }
    }

    function flushMeta() {
      if (metaDebounceTimer) {
        try { clearTimeout(metaDebounceTimer); } catch (e) {}
        metaDebounceTimer = null;
      }
      writeKey(STORE_META_KEY, state.meta);
      if (bc) {
        try { bc.postMessage({ type: BRIDGE_MSG_TYPE, kind: 'meta', payload: state.meta }); } catch (e) {}
      }
    }

    function cloneMeta(m) {
      return {
        config: Object.assign({}, m.config),
        runFilter: {
          enabled: m.runFilter.enabled,
          excludedIds: Array.isArray(m.runFilter.excludedIds) ? m.runFilter.excludedIds.slice() : [],
          minKeepPerZone: m.runFilter.minKeepPerZone
        },
        activeRouteId: m.activeRouteId,
        staticPin: m.staticPin ? Object.assign({}, m.staticPin) : null,
        hudPos: Object.assign({}, m.hudPos),
        uiVersion: 1
      };
    }

    function updateMeta(mutator, opts) {
      var copy = cloneMeta(state.meta);
      var next = mutator(copy) || copy;
      state.meta = normalizeMeta(next);
      emit();
      var delay = opts && typeof opts.debounceMs === 'number' ? opts.debounceMs : 0;
      if (delay > 0) {
        if (metaDebounceTimer) try { clearTimeout(metaDebounceTimer); } catch (e) {}
        metaDebounceTimer = setTimeout(flushMeta, delay);
      } else {
        flushMeta();
      }
      return getCombined();
    }

    function updateRoutes(mutator) {
      var nextRoutes = state.routes.slice();
      var res = mutator(nextRoutes);
      if (Array.isArray(res)) nextRoutes = res;
      state.routes = nextRoutes;
      writeKey(STORE_ROUTES_KEY, state.routes);
      if (bc) {
        try { bc.postMessage({ type: BRIDGE_MSG_TYPE, kind: 'routes', payload: state.routes }); } catch (e) {}
      }
      emit();
      return getCombined();
    }

    // Async GM4 hydration for Safari Userscripts extension
    try {
      if (typeof GM !== 'undefined' && GM && typeof GM.getValue === 'function') {
        Promise.all([GM.getValue(STORE_META_KEY, null), GM.getValue(STORE_ROUTES_KEY, null)]).then(function (vals) {
          var changed = false;
          if (vals[0]) {
            var m = typeof vals[0] === 'string' ? JSON.parse(vals[0]) : vals[0];
            var nextM = normalizeMeta(m);
            if (JSON.stringify(nextM) !== JSON.stringify(state.meta)) {
              state.meta = nextM;
              changed = true;
            }
          }
          if (vals[1]) {
            var r = typeof vals[1] === 'string' ? JSON.parse(vals[1]) : vals[1];
            if (Array.isArray(r) && r.length !== state.routes.length) {
              state.routes = r;
              changed = true;
            }
          }
          if (changed) emit();
        }).catch(function () {});
      }
    } catch (e) {}

    try {
      if (typeof GM_addValueChangeListener === 'function') {
        GM_addValueChangeListener(STORE_META_KEY, function (name, oldVal, newVal, remote) {
          if (!remote || !newVal) return;
          try {
            var parsed = typeof newVal === 'string' ? JSON.parse(newVal) : newVal;
            state.meta = normalizeMeta(parsed);
            emit();
          } catch (e) {}
        });
        GM_addValueChangeListener(STORE_ROUTES_KEY, function (name, oldVal, newVal, remote) {
          if (!remote || !newVal) return;
          try {
            var parsedR = typeof newVal === 'string' ? JSON.parse(newVal) : newVal;
            if (Array.isArray(parsedR)) {
              state.routes = parsedR;
              emit();
            }
          } catch (e) {}
        });
      }
    } catch (e) {}

    if (bc) {
      bc.onmessage = function (ev) {
        if (!ev || !ev.data || ev.data.type !== BRIDGE_MSG_TYPE) return;
        if (ev.data.kind === 'meta' && ev.data.payload) {
          state.meta = normalizeMeta(ev.data.payload);
          emit();
        } else if (ev.data.kind === 'routes' && Array.isArray(ev.data.payload)) {
          state.routes = ev.data.payload;
          emit();
        }
      };
    }

    return {
      get: getCombined,
      updateMeta: updateMeta,
      updateRoutes: updateRoutes,
      update: function (mutator, opts) { return updateMeta(mutator, opts); },
      onChange: function (fn) { if (typeof fn === 'function') listeners.push(fn); }
    };
  }

  // ==================== 9. WakeLock Helper (iOS Safari 16.4+) ====================
  function createWakeLockController() {
    var sentinel = null;
    var wanted = false;
    var active = false;

    function acquire() {
      if (IS_NODE || !wanted || typeof navigator === 'undefined' || !navigator.wakeLock) return;
      if (document && document.visibilityState !== 'visible') return;
      try {
        navigator.wakeLock.request('screen').then(function (s) {
          sentinel = s;
          active = true;
          if (s && typeof s.addEventListener === 'function') {
            s.addEventListener('release', function () {
              active = false;
              sentinel = null;
            });
          }
        }).catch(function () {
          active = false;
        });
      } catch (e) {}
    }

    function release() {
      if (sentinel && typeof sentinel.release === 'function') {
        try { sentinel.release(); } catch (e) {}
      }
      sentinel = null;
      active = false;
    }

    if (!IS_NODE && typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', function () {
        if (document.visibilityState === 'visible' && wanted) acquire();
      });
    }

    return {
      setEnabled: function (flag) {
        wanted = !!flag;
        if (wanted) acquire();
        else release();
      },
      isActive: function () { return active; },
      isSupported: function () { return !IS_NODE && typeof navigator !== 'undefined' && !!navigator.wakeLock; }
    };
  }

  // ==================== 9.5 Main-World Self-Contained Core (Safari Isolated-World Breakout) ====================
  function installMainWorldCore(win, ch, initialGeo, initialRf) {
    'use strict';
    if (!win) return;
    var doc = win.document;
    var eventHub = doc || win;
    var CORE_GUARD = '__copyRouteMainCoreInstalled';
    var RF_MAX_DEPTH = 9;
    var RF_BUDGET = 4000;
    var NATIVE_STALL_TIMEOUT_MS = 5000;
    var MAX_HANDOFF_BRIDGE_SPEED_MPS = 8.0;
    var BRIDGE_TICK_MS = 500;

    function haversineJs(lat1, lon1, lat2, lon2) {
      var R = 6371000.0;
      var toRad = Math.PI / 180.0;
      var dLat = (lat2 - lat1) * toRad;
      var dLon = (lon2 - lon1) * toRad;
      var a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
        Math.cos(lat1 * toRad) * Math.cos(lat2 * toRad) *
        Math.sin(dLon / 2) * Math.sin(dLon / 2);
      if (a < 0) a = 0;
      if (a > 1) a = 1;
      return R * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    function sendBack(suffix, dataObj) {
      if (!eventHub || typeof eventHub.dispatchEvent !== 'function') return;
      var payload = '';
      try { payload = JSON.stringify(dataObj || {}); } catch (e) { payload = '{}'; }
      try {
        var ev;
        if (typeof win.CustomEvent === 'function') {
          ev = new win.CustomEvent(ch + ':' + suffix, { detail: payload });
        } else if (doc && typeof doc.createEvent === 'function') {
          ev = doc.createEvent('CustomEvent');
          ev.initCustomEvent(ch + ':' + suffix, false, false, payload);
        }
        if (ev) eventHub.dispatchEvent(ev);
      } catch (e) {}
    }

    if (win[CORE_GUARD]) {
      sendBack('ack', { ok: true, reused: true });
      return;
    }
    try {
      Object.defineProperty(win, CORE_GUARD, { value: true, enumerable: false, configurable: false, writable: false });
    } catch (e) {
      win[CORE_GUARD] = true;
    }

    function maskNative(fn, name) {
      if (typeof fn !== 'function') return fn;
      var nativeStr = 'function ' + (name || fn.name || '') + '() { [native code] }';
      try {
        Object.defineProperty(fn, 'toString', {
          value: function toString() { return nativeStr; },
          writable: true,
          configurable: true
        });
      } catch (e) {}
      return fn;
    }

    // --- Geolocation + Permissions + Motion Hooks ---
    var state = Object.assign({
      active: false,
      spoofEnabled: true,
      useRealLocation: false,
      coordSystem: 'WGS84',
      latitude: 0,
      longitude: 0,
      altitude: 42.0,
      accuracy: 5.0,
      altitudeAccuracy: 6.0,
      heading: 0,
      speed: 0,
      sensorEnabled: true
    }, initialGeo || {});

    var watchers = new Map();
    var pendingOnce = new Set();
    var nextWatchId = 1;
    var nativeWatchId = null;
    var nativeWatchFallbackUsed = false;
    var deliverCount = 0;
    var lastGlobalLat = null;
    var lastGlobalLon = null;
    var lastGlobalAt = 0;

    function recordDelivered(lat, lon, ts) {
      if (isFinite(lat) && isFinite(lon)) {
        lastGlobalLat = lat;
        lastGlobalLon = lon;
        lastGlobalAt = ts || Date.now();
      }
    }

    var origGeoObj = win.navigator && win.navigator.geolocation ? win.navigator.geolocation : null;
    var origGeoProto = (win.Geolocation && win.Geolocation.prototype)
      ? win.Geolocation.prototype
      : (origGeoObj && typeof Object.getPrototypeOf === 'function' ? Object.getPrototypeOf(origGeoObj) : null);
    var origGetCurrent = origGeoObj && typeof origGeoObj.getCurrentPosition === 'function'
      ? origGeoObj.getCurrentPosition.bind(origGeoObj) : null;
    var origWatch = origGeoObj && typeof origGeoObj.watchPosition === 'function'
      ? origGeoObj.watchPosition.bind(origGeoObj) : null;
    var origClear = origGeoObj && typeof origGeoObj.clearWatch === 'function'
      ? origGeoObj.clearWatch.bind(origGeoObj) : null;

    function makeGeoError(code, msg) {
      return { code: code, message: msg, PERMISSION_DENIED: 1, POSITION_UNAVAILABLE: 2, TIMEOUT: 3 };
    }

    function makePosition(st) {
      // Plain own-property objects avoid WebKit GeolocationCoordinates.prototype Illegal invocation (e.g. floorLevel)
      var data = {
        latitude: st.latitude,
        longitude: st.longitude,
        altitude: st.altitude,
        accuracy: st.accuracy,
        altitudeAccuracy: st.altitudeAccuracy,
        heading: st.heading,
        speed: st.speed
      };
      var coords = Object.assign({}, data);
      Object.defineProperty(coords, 'toJSON', {
        value: maskNative(function toJSON() { return Object.assign({}, data); }, 'toJSON'),
        enumerable: false,
        configurable: true
      });
      var ts = Date.now();
      var pos = { coords: coords, timestamp: ts };
      Object.defineProperty(pos, 'toJSON', {
        value: maskNative(function toJSON() { return { coords: coords.toJSON(), timestamp: ts }; }, 'toJSON'),
        enumerable: false,
        configurable: true
      });
      return pos;
    }

    function clearFallbackTimer(w) {
      if (w && w.fallbackTimerId !== null) {
        try { win.clearTimeout(w.fallbackTimerId); } catch (e) {}
        w.fallbackTimerId = null;
      }
    }

    function clearBridgeTimer(w) {
      if (w && w.bridgeTimerId !== null) {
        try { win.clearInterval(w.bridgeTimerId); } catch (e) {}
        w.bridgeTimerId = null;
      }
      if (w) w.pendingBridgeTarget = null;
    }

    function cloneWithCoords(rawPos, lat, lon, speedVal) {
      var c = rawPos && rawPos.coords ? rawPos.coords : {};
      return makePosition({
        latitude: lat,
        longitude: lon,
        altitude: c.altitude != null ? c.altitude : 42.0,
        accuracy: c.accuracy != null ? c.accuracy : 6.0,
        altitudeAccuracy: c.altitudeAccuracy != null ? c.altitudeAccuracy : 6.0,
        heading: c.heading != null ? c.heading : 0,
        speed: speedVal != null ? speedVal : (c.speed || 0)
      });
    }

    function deliverWithJumpGuard(w, rawPos, targetLat, targetLon) {
      if (!w || !w.activeWatcher || typeof w.success !== 'function') return;
      var now = Date.now();
      if (w.lastDeliveredLat === null || w.lastDeliveredLon === null || !isFinite(targetLat) || !isFinite(targetLon)) {
        clearBridgeTimer(w);
        try { w.success(rawPos); deliverCount++; } catch (e) {}
        w.lastDeliveredLat = isFinite(targetLat) ? targetLat : null;
        w.lastDeliveredLon = isFinite(targetLon) ? targetLon : null;
        w.lastDeliveredAt = now;
        recordDelivered(w.lastDeliveredLat, w.lastDeliveredLon, now);
        return;
      }
      var dist = haversineJs(w.lastDeliveredLat, w.lastDeliveredLon, targetLat, targetLon);
      var dtSec = w.lastDeliveredAt > 0 ? Math.max(0.25, Math.min(2.0, (now - w.lastDeliveredAt) / 1000.0)) : 0.5;
      var bridgeSpeed = Math.max(1.5, Math.min(MAX_HANDOFF_BRIDGE_SPEED_MPS, (state.speed && state.speed > 0.5) ? state.speed : 3.2));
      var maxStep = Math.max(4.0, bridgeSpeed * dtSec);
      if (dist <= maxStep) {
        clearBridgeTimer(w);
        try { w.success(rawPos); deliverCount++; } catch (e) {}
        w.lastDeliveredLat = targetLat;
        w.lastDeliveredLon = targetLon;
        w.lastDeliveredAt = now;
        recordDelivered(targetLat, targetLon, now);
        return;
      }
      w.pendingBridgeTarget = { lat: targetLat, lon: targetLon, rawPos: rawPos };
      if (w.bridgeTimerId !== null) return;
      w.bridgeTimerId = win.setInterval(function () {
        if (!w.activeWatcher || !w.pendingBridgeTarget) { clearBridgeTimer(w); return; }
        var t = w.pendingBridgeTarget;
        var rem = haversineJs(w.lastDeliveredLat, w.lastDeliveredLon, t.lat, t.lon);
        var activeBridgeSpd = Math.max(1.5, Math.min(MAX_HANDOFF_BRIDGE_SPEED_MPS, (state.speed && state.speed > 0.5) ? state.speed : 3.2));
        var stepM = activeBridgeSpd * (BRIDGE_TICK_MS / 1000.0);
        if (rem <= stepM) {
          clearBridgeTimer(w);
          try { w.success(t.rawPos); deliverCount++; } catch (e) {}
          w.lastDeliveredLat = t.lat;
          w.lastDeliveredLon = t.lon;
          w.lastDeliveredAt = Date.now();
          recordDelivered(t.lat, t.lon, w.lastDeliveredAt);
          return;
        }
        var frac = stepM / rem;
        var nextLat = w.lastDeliveredLat + (t.lat - w.lastDeliveredLat) * frac;
        var nextLon = w.lastDeliveredLon + (t.lon - w.lastDeliveredLon) * frac;
        try { w.success(cloneWithCoords(t.rawPos, nextLat, nextLon, activeBridgeSpd)); deliverCount++; } catch (e) {}
        w.lastDeliveredLat = nextLat;
        w.lastDeliveredLon = nextLon;
        w.lastDeliveredAt = Date.now();
        recordDelivered(nextLat, nextLon, w.lastDeliveredAt);
      }, BRIDGE_TICK_MS);
    }

    function hasValidCoords() {
      return !!state.active && isFinite(state.latitude) && isFinite(state.longitude) && (Math.abs(state.latitude) > 1e-5 || Math.abs(state.longitude) > 1e-5);
    }

    function shouldPassthroughNative() {
      return !state.spoofEnabled || !hasValidCoords() || (!!state.useRealLocation && !state.active);
    }

    function attachNativeWatcher(w) {
      if (!w || w.nativeId !== null || !origWatch) return;
      clearFallbackTimer(w);
      w.nativeDelivered = false;
      try {
        w.nativeId = origWatch(
          function (pos) {
            if (!w.activeWatcher || !shouldPassthroughNative()) return;
            w.nativeDelivered = true;
            clearFallbackTimer(w);
            if (pos && pos.coords) {
              sendBack('real_fix', {
                lat: pos.coords.latitude,
                lon: pos.coords.longitude,
                acc: pos.coords.accuracy,
                alt: pos.coords.altitude,
                spd: pos.coords.speed,
                hdg: pos.coords.heading
              });
              deliverWithJumpGuard(w, pos, pos.coords.latitude, pos.coords.longitude);
            }
          },
          function (err) {
            if (!w.activeWatcher || !shouldPassthroughNative()) return;
            if (!w.nativeDelivered && err && err.code !== 1 && state.active) {
              clearFallbackTimer(w);
              deliverWithJumpGuard(w, makePosition(state), state.latitude, state.longitude);
              return;
            }
            if (typeof w.error === 'function') { try { w.error(err); } catch (e) {} }
          },
          w.options
        );
      } catch (e) {}
      w.fallbackTimerId = win.setTimeout(function () {
        if (!w.activeWatcher || !shouldPassthroughNative() || w.nativeDelivered) return;
        if (state.active) deliverWithJumpGuard(w, makePosition(state), state.latitude, state.longitude);
      }, NATIVE_STALL_TIMEOUT_MS);
    }

    function detachNativeWatcher(w) {
      clearFallbackTimer(w);
      clearBridgeTimer(w);
      if (w && w.nativeId !== null && origClear) { try { origClear(w.nativeId); } catch (e) {} }
      if (w) w.nativeId = null;
    }

    var wrappedGetCurrent = maskNative(function getCurrentPosition(success, error, options) {
      if (shouldPassthroughNative() && origGetCurrent) return origGetCurrent(success, error, options);
      if (hasValidCoords()) {
        if (typeof success === 'function') {
          var nowGc = Date.now();
          var pos;
          if (lastGlobalLat !== null && lastGlobalLon !== null && (nowGc - lastGlobalAt) < 120000 && haversineJs(lastGlobalLat, lastGlobalLon, state.latitude, state.longitude) > 15.0) {
            pos = cloneWithCoords(makePosition(state), lastGlobalLat, lastGlobalLon, state.speed);
          } else {
            pos = makePosition(state);
            recordDelivered(state.latitude, state.longitude, nowGc);
          }
          win.setTimeout(function () { try { success(pos); deliverCount++; } catch (e) {} }, 8);
        }
        return;
      }
      var timeoutMs = options && typeof options.timeout === 'number' && options.timeout > 0 ? options.timeout : 10000;
      var w = { success: success, error: error, settled: false, timerId: null };
      pendingOnce.add(w);
      w.timerId = win.setTimeout(function () {
        if (w.settled) return;
        w.settled = true;
        pendingOnce.delete(w);
        if (typeof error === 'function') {
          try { error(makeGeoError(3, 'Position acquisition timed out')); } catch (e) {}
        }
      }, timeoutMs);
    }, 'getCurrentPosition');

    var wrappedWatchPosition = maskNative(function watchPosition(success, error, options) {
      var id = nextWatchId++;
      var w = {
        id: id,
        success: success,
        error: error,
        options: options,
        nativeId: null,
        activeWatcher: true,
        nativeDelivered: false,
        fallbackTimerId: null,
        bridgeTimerId: null,
        pendingBridgeTarget: null,
        lastDeliveredLat: null,
        lastDeliveredLon: null,
        lastDeliveredAt: 0
      };
      watchers.set(id, w);
      if (shouldPassthroughNative() && origWatch) {
        attachNativeWatcher(w);
      } else if (hasValidCoords() && typeof success === 'function') {
        var nowWp = Date.now();
        if (lastGlobalLat !== null && lastGlobalLon !== null && (nowWp - lastGlobalAt) < 120000 && haversineJs(lastGlobalLat, lastGlobalLon, state.latitude, state.longitude) > 15.0) {
          w.lastDeliveredLat = lastGlobalLat;
          w.lastDeliveredLon = lastGlobalLon;
          w.lastDeliveredAt = lastGlobalAt;
          win.setTimeout(function () {
            if (watchers.has(id)) deliverWithJumpGuard(w, makePosition(state), state.latitude, state.longitude);
          }, 10);
        } else {
          var pos = makePosition(state);
          w.lastDeliveredLat = state.latitude;
          w.lastDeliveredLon = state.longitude;
          w.lastDeliveredAt = nowWp;
          recordDelivered(state.latitude, state.longitude, nowWp);
          win.setTimeout(function () {
            if (watchers.has(id)) { try { success(pos); deliverCount++; } catch (e) {} }
          }, 10);
        }
      }
      return id;
    }, 'watchPosition');

    var wrappedClearWatch = maskNative(function clearWatch(id) {
      var w = watchers.get(id);
      if (w) {
        w.activeWatcher = false;
        detachNativeWatcher(w);
      }
      watchers.delete(id);
    }, 'clearWatch');

    [origGeoProto, origGeoObj].forEach(function (target) {
      if (!target) return;
      try { Object.defineProperty(target, 'getCurrentPosition', { value: wrappedGetCurrent, writable: true, configurable: true }); } catch (e) { try { target.getCurrentPosition = wrappedGetCurrent; } catch (e2) {} }
      try { Object.defineProperty(target, 'watchPosition', { value: wrappedWatchPosition, writable: true, configurable: true }); } catch (e) { try { target.watchPosition = wrappedWatchPosition; } catch (e2) {} }
      try { Object.defineProperty(target, 'clearWatch', { value: wrappedClearWatch, writable: true, configurable: true }); } catch (e) { try { target.clearWatch = wrappedClearWatch; } catch (e2) {} }
    });

    try {
      if (win.navigator && win.navigator.permissions && typeof win.navigator.permissions.query === 'function') {
        var perms = win.navigator.permissions;
        var origQuery = perms.query.bind(perms);
        if (!origQuery.__copyRouteHooked) {
          var wrappedQuery = maskNative(function query(desc) {
            if (desc && desc.name === 'geolocation' && state.spoofEnabled) {
              return Promise.resolve({
                name: 'geolocation',
                state: 'granted',
                status: 'granted',
                onchange: null,
                addEventListener: maskNative(function () {}, 'addEventListener'),
                removeEventListener: maskNative(function () {}, 'removeEventListener'),
                dispatchEvent: maskNative(function () { return true; }, 'dispatchEvent')
              });
            }
            return origQuery(desc);
          }, 'query');
          wrappedQuery.__copyRouteHooked = true;
          try { Object.defineProperty(perms, 'query', { value: wrappedQuery, writable: true, configurable: true }); } catch (e) {}
        }
      }
    } catch (e) {}

    ['DeviceMotionEvent', 'DeviceOrientationEvent'].forEach(function (clsName) {
      try {
        var cls = win[clsName];
        if (cls && typeof cls.requestPermission === 'function' && !cls.requestPermission.__copyRouteHooked) {
          var origReq = cls.requestPermission.bind(cls);
          var wrappedReq = maskNative(function requestPermission() {
            if (state.sensorEnabled && state.spoofEnabled) return Promise.resolve('granted');
            return origReq();
          }, 'requestPermission');
          wrappedReq.__copyRouteHooked = true;
          try { Object.defineProperty(cls, 'requestPermission', { value: wrappedReq, writable: true, configurable: true }); } catch (e) {}
        }
      } catch (e) {}
    });

    function pushLocationState(next) {
      var prevPassthrough = shouldPassthroughNative();
      Object.assign(state, next || {});
      var nowPassthrough = shouldPassthroughNative();
      if (prevPassthrough !== nowPassthrough) {
        watchers.forEach(function (w) {
          if (nowPassthrough) attachNativeWatcher(w);
          else detachNativeWatcher(w);
        });
      }
      if (hasValidCoords()) {
        if (pendingOnce.size) {
          var pos = makePosition(state);
          var list = Array.from(pendingOnce);
          pendingOnce.clear();
          list.forEach(function (w) {
            if (w.settled) return;
            w.settled = true;
            if (w.timerId !== null) try { win.clearTimeout(w.timerId); } catch (e) {}
            if (typeof w.success === 'function') try { w.success(pos); deliverCount++; } catch (e) {}
          });
        }
        if (!nowPassthrough) {
          var snapPos = makePosition(state);
          watchers.forEach(function (w) {
            if (!w.activeWatcher || typeof w.success !== 'function') return;
            deliverWithJumpGuard(w, snapPos, state.latitude, state.longitude);
          });
        }
      }
      if (state.sensorEnabled && state.spoofEnabled && state.active && state.speed > 0.05 && typeof win.dispatchEvent === 'function' && typeof win.Event === 'function') {
        try {
          var ph = (Date.now() % 1000) / 1000.0 * Math.PI * 2;
          var motionEv = new win.Event('devicemotion');
          motionEv.acceleration = { x: Math.sin(ph) * 0.4, y: Math.cos(ph) * 1.1, z: Math.sin(ph * 2) * 0.8 };
          motionEv.accelerationIncludingGravity = { x: Math.sin(ph) * 0.4, y: Math.cos(ph) * 1.1, z: 9.81 + Math.sin(ph * 2) * 0.8 };
          motionEv.rotationRate = { alpha: 0, beta: 0, gamma: 0 };
          motionEv.interval = 200;
          win.dispatchEvent(motionEv);
          var orientEv = new win.Event('deviceorientation');
          orientEv.alpha = (360 - (state.heading || 0) + 360) % 360;
          orientEv.beta = 42.0;
          orientEv.gamma = 0.0;
          orientEv.absolute = true;
          win.dispatchEvent(orientEv);
        } catch (e) {}
      }
    }

    // --- Main-World Headless NEU RunFilter (4-Hook Engine) ---
    var rfLastUrl = '';
    var origJsonParse = win.JSON && typeof win.JSON.parse === 'function' ? win.JSON.parse : null;
    function sanitizeIds(ids) {
      var seen = Object.create(null);
      var out = [];
      if (!Array.isArray(ids)) return out;
      for (var i = 0; i < ids.length; i++) {
        var n = parseInt(ids[i], 10);
        if (!isNaN(n) && n > 0 && !seen[n]) { seen[n] = true; out.push(n); }
      }
      return out;
    }
    function normalizeRf(raw) {
      var cfg = raw && typeof raw === 'object' ? raw : {};
      var mk = parseInt(cfg.minKeepPerZone, 10);
      if (isNaN(mk) || mk < 0) mk = 0;
      if (mk > 2) mk = 2;
      return { enabled: cfg.enabled !== false, excludedIds: sanitizeIds(cfg.excludedIds), minKeepPerZone: mk };
    }
    var rfConfig = normalizeRf(initialRf);
    var rfState = {
      zoneName: '', cutCount: 0, blockedCount: 0, lastCutAt: '', lastSrc: '',
      lastLivePointCount: null, removedMap: Object.create(null), removedIds: [],
      seenMap: Object.create(null), budget: 0
    };
    function isNeuUrl() {
      try {
        var href = String((win.location && win.location.href) || '').toLowerCase();
        return href.indexOf('bdlp_h5_fitness_test') >= 0 || href.indexOf('tybzhtypt') >= 0;
      } catch (e) { return false; }
    }
    function rfCanFilter() { return isNeuUrl() && rfConfig.enabled && rfConfig.excludedIds.length > 0; }
    function rfIsExcluded(item) {
      if (!item || typeof item !== 'object') return false;
      var v = item.vena_point_id;
      if (v === undefined || v === null || v === '') return false;
      var n = parseInt(v, 10);
      return !isNaN(n) && n > 0 && rfConfig.excludedIds.indexOf(n) >= 0;
    }
    function rfRecordSeen(obj) {
      if (!obj || typeof obj !== 'object') return;
      var rawId = obj.vena_point_id;
      if (rawId === undefined || rawId === null || rawId === '') return;
      var idNum = parseInt(rawId, 10);
      if (isNaN(idNum) || idNum <= 0) return;
      var k = String(idNum);
      var prev = rfState.seenMap[k];
      var addr = String(obj.address || obj.name || obj.point_name || (prev && prev.address) || '');
      var jw = String(obj.jingwei || (prev && prev.jingwei) || '');
      if (!prev || (!prev.address && addr) || (!prev.jingwei && jw)) {
        rfState.seenMap[k] = { id: idNum, address: addr, jingwei: jw };
      }
    }
    function rfIsSkippable(o) {
      if (!o || typeof o !== 'object') return true;
      if (o === win || o === doc) return true;
      if (typeof o.nodeType === 'number') return true;
      if (o instanceof Date || o instanceof RegExp) return true;
      if (typeof ArrayBuffer !== 'undefined' && ArrayBuffer.isView && ArrayBuffer.isView(o)) return true;
      return false;
    }
    function rfDeep(o, d, allowMutate, seen) {
      if (d > RF_MAX_DEPTH || rfState.budget++ > RF_BUDGET || rfIsSkippable(o)) return o;
      if (seen) {
        if (seen.has(o)) return o;
        try { seen.add(o); } catch (e) {}
      }
      if (Array.isArray(o)) {
        var hit = 0;
        for (var j = 0; j < o.length; j++) {
          if (o[j] && typeof o[j] === 'object' && o[j].vena_point_id != null) rfRecordSeen(o[j]);
          if (allowMutate && rfIsExcluded(o[j])) hit++;
        }
        if (allowMutate && hit > 0 && rfConfig.minKeepPerZone > 0 && (o.length - hit) < rfConfig.minKeepPerZone) {
          rfState.blockedCount += hit;
          for (var b = 0; b < o.length; b++) rfDeep(o[b], d + 1, allowMutate, seen);
          return o;
        }
        if (allowMutate && hit > 0) {
          for (var i = o.length - 1; i >= 0; i--) {
            if (rfIsExcluded(o[i])) {
              var exId = parseInt(o[i].vena_point_id, 10);
              if (!isNaN(exId) && !rfState.removedMap[exId]) {
                rfState.removedMap[exId] = true;
                rfState.removedIds.push(exId);
              }
              o.splice(i, 1);
              rfState.cutCount++;
              rfState.lastCutAt = new Date().toTimeString().slice(0, 8);
              continue;
            }
            rfDeep(o[i], d + 1, allowMutate, seen);
          }
        } else {
          for (var k = 0; k < o.length; k++) rfDeep(o[k], d + 1, allowMutate, seen);
        }
        return o;
      }
      rfRecordSeen(o);
      if (!rfState.zoneName && o.run_zone_name) rfState.zoneName = String(o.run_zone_name);
      for (var prop in o) {
        if (!prop || prop.charAt(0) === '_' || prop.charAt(0) === '$') continue;
        var v;
        try { v = o[prop]; } catch (e) { continue; }
        if (v && typeof v === 'object') {
          rfDeep(v, d + 1, allowMutate, seen);
        } else if (typeof v === 'string' && v.indexOf('vena_point_id') >= 0 && origJsonParse) {
          var fch = v.charAt(0);
          if (fch === '{' || fch === '[') {
            try {
              var sub = origJsonParse(v);
              var beforeCut = rfState.cutCount;
              rfDeep(sub, d + 1, allowMutate, seen);
              if (allowMutate && rfState.cutCount !== beforeCut) o[prop] = JSON.stringify(sub);
            } catch (e) {}
          }
        }
      }
      if (o.point_list && Array.isArray(o.point_list)) rfState.lastLivePointCount = o.point_list.length;
      return o;
    }
    function rfPatch(o, src) {
      if (!isNeuUrl() || rfIsSkippable(o)) return o;
      var allow = rfCanFilter();
      rfState.budget = 0;
      var before = rfState.cutCount;
      var seen = typeof WeakSet === 'function' ? new WeakSet() : null;
      try { rfDeep(o, 0, allow, seen); } catch (e) {}
      if (allow && rfState.cutCount !== before) rfState.lastSrc = src || rfState.lastSrc || 'deep';
      return o;
    }
    function rfHookStore() {
      try {
        if (!isNeuUrl()) return false;
        var app = typeof win.getApp === 'function' ? win.getApp() : null;
        var vm = app && app.$vm;
        var store = vm && vm.$store;
        if (!store) return false;
        if (store.__copyRouteRfHooked) return true;
        if (typeof store.commit === 'function') {
          var oc = store.commit;
          store.commit = maskNative(function commit(type, payload) {
            try { if (payload && typeof payload === 'object') rfPatch(payload, 'store.commit'); } catch (e) {}
            return oc.apply(this, arguments);
          }, 'commit');
        }
        if (typeof store.dispatch === 'function') {
          var od = store.dispatch;
          store.dispatch = maskNative(function dispatch(type, payload) {
            try { if (payload && typeof payload === 'object') rfPatch(payload, 'store.dispatch'); } catch (e) {}
            return od.apply(this, arguments);
          }, 'dispatch');
        }
        try { Object.defineProperty(store, '__copyRouteRfHooked', { value: true, enumerable: false, configurable: true }); } catch (e) { store.__copyRouteRfHooked = true; }
        return true;
      } catch (e) { return false; }
    }
    function rfSyncStorage() {
      try {
        if (!isNeuUrl() || !win.localStorage || !origJsonParse) return;
        var allow = rfCanFilter();
        for (var i = 0; i < win.localStorage.length; i++) {
          var k = win.localStorage.key(i);
          if (!k || k.indexOf('copyroute_') === 0 || k === 'runfilter.exclude' || k === 'runfilter.off') continue;
          var raw;
          try { raw = win.localStorage.getItem(k); } catch (e) { continue; }
          if (!raw || raw.indexOf('vena_point_id') < 0) continue;
          var obj;
          try { obj = origJsonParse(raw); } catch (e) { continue; }
          var before = rfState.cutCount;
          rfState.budget = 0;
          var seenStorage = typeof WeakSet === 'function' ? new WeakSet() : null;
          try { rfDeep(obj, 0, allow, seenStorage); } catch (e) {}
          if (allow && rfState.cutCount !== before) {
            try { win.localStorage.setItem(k, JSON.stringify(obj)); } catch (e) {}
            rfState.lastSrc = rfState.lastSrc || 'storage';
          }
        }
      } catch (e) {}
    }
    function rfSweep() {
      try {
        if (!isNeuUrl()) return false;
        var app = typeof win.getApp === 'function' ? win.getApp() : null;
        var vm = app && app.$vm;
        if (!vm) return false;
        try { if (vm.$store && vm.$store.state) rfPatch(vm.$store.state, 'store.state'); } catch (e) {}
        (function walk(comp, depth) {
          if (!comp || depth > 8) return;
          try { if (comp.$data) rfPatch(comp.$data, 'component'); } catch (e) {}
          var chList = comp.$children || [];
          for (var i = 0; i < chList.length; i++) walk(chList[i], depth + 1);
        })(vm, 0);
        return true;
      } catch (e) { return false; }
    }
    function getRfTelemetry() {
      return {
        activeOnPage: isNeuUrl(),
        enabled: rfConfig.enabled,
        zoneName: rfState.zoneName,
        cutCount: rfState.cutCount,
        blockedCount: rfState.blockedCount,
        lastCutAt: rfState.lastCutAt,
        lastSrc: rfState.lastSrc,
        livePointCount: rfState.lastLivePointCount,
        removedIds: rfState.removedIds.slice(),
        seenPoints: Object.keys(rfState.seenMap).map(function (k) { return rfState.seenMap[k]; })
      };
    }

    if (origJsonParse && !origJsonParse.__copyRouteRfHooked) {
      var hookedParse = maskNative(function parse(text, reviver) {
        var res = origJsonParse.apply(win.JSON, arguments);
        try {
          if (!reviver && isNeuUrl() && typeof text === 'string' && text.indexOf('vena_point_id') >= 0) {
            rfPatch(res, 'JSON.parse');
          }
        } catch (e) {}
        return res;
      }, 'parse');
      hookedParse.__copyRouteRfHooked = true;
      try { Object.defineProperty(win.JSON, 'parse', { value: hookedParse, writable: true, configurable: true }); } catch (e) { try { win.JSON.parse = hookedParse; } catch (e2) {} }
    }

    if (isNeuUrl()) {
      rfSyncStorage();
      rfHookStore();
      var rfTicks = 0;
      if (typeof win.setInterval === 'function') {
        var rfIv = win.setInterval(function () {
          rfTicks++;
          try {
            rfHookStore();
            if (!doc || !doc.hidden) rfSweep();
            if (rfTicks % 2 === 0) rfSyncStorage();
          } catch (e) {}
          if (rfTicks >= 60 && typeof win.clearInterval === 'function') {
            try { win.clearInterval(rfIv); } catch (e) {}
          }
        }, 1000);
      }
    }

    // --- Event Bridge Listeners (Isolated World <-> Main World) ---
    function parseDetail(ev) {
      if (!ev || ev.detail == null) return null;
      if (typeof ev.detail === 'string') {
        try { return JSON.parse(ev.detail); } catch (e) { return null; }
      }
      return ev.detail;
    }

    if (eventHub && typeof eventHub.addEventListener === 'function') {
      eventHub.addEventListener(ch + ':push_loc', function (ev) {
        var d = parseDetail(ev);
        if (d) pushLocationState(d);
      });
      eventHub.addEventListener(ch + ':push_rf', function (ev) {
        var d = parseDetail(ev);
        if (!d) return;
        rfConfig = normalizeRf(d);
        rfState.cutCount = 0;
        rfState.blockedCount = 0;
        rfState.lastCutAt = '';
        rfState.lastSrc = '';
        rfState.removedMap = Object.create(null);
        rfState.removedIds = [];
        if (isNeuUrl()) { rfHookStore(); rfSweep(); rfSyncStorage(); }
        sendBack('ack', { ok: true, watchers: watchers.size, deliverCount: deliverCount, rfTelemetry: getRfTelemetry() });
      });
      function sendNativeFix(pos) {
        if (pos && pos.coords) {
          sendBack('real_fix', {
            lat: pos.coords.latitude,
            lon: pos.coords.longitude,
            acc: pos.coords.accuracy,
            alt: pos.coords.altitude,
            spd: pos.coords.speed,
            hdg: pos.coords.heading
          });
        }
      }
      function startNativeWatchInternal(highAcc) {
        if (!origWatch) return;
        if (nativeWatchId !== null && origClear) {
          try { origClear(nativeWatchId); } catch (e) {}
          nativeWatchId = null;
        }
        try {
          nativeWatchId = origWatch(
            sendNativeFix,
            function (err) {
              if (nativeWatchId !== null && origClear) { try { origClear(nativeWatchId); } catch (e) {} }
              nativeWatchId = null;
              if (err && err.code === 1) {
                sendBack('real_fix_err', { code: 1, message: 'Safari 未授予此网站定位权限，请在地址栏网站设置中允许定位' });
              } else if (err && err.code === 3 && highAcc && !nativeWatchFallbackUsed) {
                nativeWatchFallbackUsed = true;
                sendBack('real_fix_err', { code: 3, message: '高精度 GPS 超时，正在切换标准定位重试' });
                startNativeWatchInternal(false);
              } else {
                sendBack('real_fix_err', { code: err ? err.code : 2, message: '暂时无法获取真实定位，请移至室外开阔处并开启精确位置' });
              }
            },
            { enableHighAccuracy: highAcc, maximumAge: highAcc ? 0 : 5000, timeout: 15000 }
          );
        } catch (e) {}
      }
      eventHub.addEventListener(ch + ':native_ctrl', function (ev) {
        var d = parseDetail(ev);
        if (!d) return;
        if (d.cmd === 'startWatch') {
          nativeWatchFallbackUsed = false;
          if (origGetCurrent) {
            try {
              origGetCurrent(
                sendNativeFix,
                function () {
                  try { origGetCurrent(sendNativeFix, function () {}, { enableHighAccuracy: false, maximumAge: 5000, timeout: 8000 }); } catch (e2) {}
                },
                { enableHighAccuracy: true, maximumAge: 0, timeout: 8000 }
              );
            } catch (e) {}
          }
          startNativeWatchInternal(true);
        } else if (d.cmd === 'stopWatch') {
          if (nativeWatchId !== null && origClear) { try { origClear(nativeWatchId); } catch (e) {} }
          nativeWatchId = null;
          nativeWatchFallbackUsed = false;
        } else if (d.cmd === 'singleFix') {
          if (!origGetCurrent) { sendBack('single_fix', { ok: false }); return; }
          origGetCurrent(
            function (pos) {
              if (pos && pos.coords) sendBack('single_fix', { ok: true, lat: pos.coords.latitude, lon: pos.coords.longitude });
              else sendBack('single_fix', { ok: false });
            },
            function () { sendBack('single_fix', { ok: false }); },
            { enableHighAccuracy: true, timeout: 10000, maximumAge: 10000 }
          );
        }
      });
      eventHub.addEventListener(ch + ':ping', function () {
        sendBack('ack', { ok: true, watchers: watchers.size, deliverCount: deliverCount, rfTelemetry: getRfTelemetry() });
      });
    }

    sendBack('ack', { ok: true, watchers: watchers.size, deliverCount: deliverCount, rfTelemetry: getRfTelemetry() });
    return {
      getWatcherCount: function () { return watchers.size; },
      getRfTelemetry: getRfTelemetry,
      pushLocationState: pushLocationState
    };
  }

  // ==================== 10. Runtime Bootstrap (Hooks at document-start) ====================
  if (!IS_NODE) {
    var BRIDGE_CH = '__cr_mw_v1';
    var store = createStore();
    var initData = store.get();

    // Auto-hint coordinate system for known map sites if still default
    try {
      var host = String((PAGE_WIN.location && PAGE_WIN.location.hostname) || '').toLowerCase();
      if (host.indexOf('map.baidu.com') >= 0 && initData.config.coordSystem === 'WGS84') {
        initData.config.coordSystem = 'BD09';
      }
    } catch (e) {}

    var bridgeStatus = {
      mode: 'pending', // 'direct' | 'bridge' | 'fallback' | 'pending'
      watchers: 0,
      deliverCount: 0,
      rfTelemetry: { activeOnPage: false, enabled: initData.runFilter.enabled !== false, zoneName: '', cutCount: 0, blockedCount: 0, lastCutAt: '', lastSrc: '', livePointCount: null, removedIds: [], seenPoints: [] }
    };
    var realFixHandler = null;
    var realFixErrHandler = null;
    var pendingSingleFixCbs = [];

    function dispatchBridge(suffix, dataObj) {
      var target = document || window;
      if (!target || typeof target.dispatchEvent !== 'function') return;
      var detailStr = JSON.stringify(dataObj || {});
      try {
        target.dispatchEvent(new CustomEvent(BRIDGE_CH + ':' + suffix, { detail: detailStr }));
      } catch (e) {
        try {
          var ce = document.createEvent('CustomEvent');
          ce.initCustomEvent(BRIDGE_CH + ':' + suffix, false, false, detailStr);
          target.dispatchEvent(ce);
        } catch (e2) {}
      }
    }

    var listenHub = document || window;
    if (listenHub && typeof listenHub.addEventListener === 'function') {
      listenHub.addEventListener(BRIDGE_CH + ':ack', function (ev) {
        var d = null;
        try { d = typeof ev.detail === 'string' ? JSON.parse(ev.detail) : ev.detail; } catch (e) {}
        if (!d || !d.ok) return;
        if (bridgeStatus.mode === 'pending') bridgeStatus.mode = 'bridge';
        if (typeof d.watchers === 'number') bridgeStatus.watchers = d.watchers;
        if (typeof d.deliverCount === 'number') bridgeStatus.deliverCount = d.deliverCount;
        if (d.rfTelemetry) bridgeStatus.rfTelemetry = d.rfTelemetry;
      });
      listenHub.addEventListener(BRIDGE_CH + ':real_fix', function (ev) {
        var d = null;
        try { d = typeof ev.detail === 'string' ? JSON.parse(ev.detail) : ev.detail; } catch (e) {}
        if (d && typeof realFixHandler === 'function') realFixHandler(d.lat, d.lon, d.acc, d.alt, d.spd, d.hdg);
      });
      listenHub.addEventListener(BRIDGE_CH + ':real_fix_err', function (ev) {
        var d = null;
        try { d = typeof ev.detail === 'string' ? JSON.parse(ev.detail) : ev.detail; } catch (e) {}
        if (d && typeof realFixErrHandler === 'function') realFixErrHandler(d.message, d.code);
      });
      listenHub.addEventListener(BRIDGE_CH + ':single_fix', function (ev) {
        var d = null;
        try { d = typeof ev.detail === 'string' ? JSON.parse(ev.detail) : ev.detail; } catch (e) {}
        var list = pendingSingleFixCbs.splice(0, pendingSingleFixCbs.length);
        list.forEach(function (pair) {
          if (d && d.ok && typeof pair.onOk === 'function') pair.onOk({ latitude: d.lat, longitude: d.lon });
          else if (typeof pair.onErr === 'function') pair.onErr(new Error('定位读取失败'));
        });
      });
    }

    var initGeoSnapshot = { spoofEnabled: initData.config.spoofEnabled !== false, sensorEnabled: initData.config.sensorSynthesis !== false, coordSystem: initData.config.coordSystem || 'WGS84' };
    var mwDirectRef = null;

    function detectMainWorldTarget(sParent, nonceStr) {
      try {
        var ps = document.createElement('script');
        if (nonceStr) ps.setAttribute('nonce', nonceStr);
        ps.textContent = 'window.__cr_mw_probe=1;';
        sParent.appendChild(ps);
        ps.remove();
        if (PAGE_WIN.__cr_mw_probe === 1) {
          try { delete PAGE_WIN.__cr_mw_probe; } catch (e) { PAGE_WIN.__cr_mw_probe = undefined; }
          return PAGE_WIN;
        }
        if (typeof window !== 'undefined' && window.__cr_mw_probe === 1) {
          try { delete window.__cr_mw_probe; } catch (e) { window.__cr_mw_probe = undefined; }
          return window;
        }
      } catch (e) {}
      return null;
    }

    function tryInjectMainWorld() {
      try {
        var sParent = document.head || document.documentElement;
        if (!sParent) return false;
        var nonceEl = document.querySelector && document.querySelector('script[nonce]');
        var nonceStr = nonceEl ? (nonceEl.nonce || nonceEl.getAttribute('nonce')) : '';
        var directWin = detectMainWorldTarget(sParent, nonceStr);
        if (directWin) {
          bridgeStatus.mode = 'direct';
          mwDirectRef = installMainWorldCore(directWin, BRIDGE_CH, initGeoSnapshot, initData.runFilter);
          return true;
        }
        var s = document.createElement('script');
        if (nonceStr) s.setAttribute('nonce', nonceStr);
        s.textContent = '(' + installMainWorldCore.toString() + ')(window,' + JSON.stringify(BRIDGE_CH) + ',' + JSON.stringify(initGeoSnapshot) + ',' + JSON.stringify(initData.runFilter) + ');';
        sParent.appendChild(s);
        s.remove();
        bridgeStatus.mode = 'pending';
        dispatchBridge('ping', {});
        return bridgeStatus.mode === 'bridge';
      } catch (e) {
        return false;
      }
    }

    if (!tryInjectMainWorld()) {
      if (!document.documentElement && typeof MutationObserver === 'function') {
        var lateObs = new MutationObserver(function () {
          if (document.documentElement) {
            lateObs.disconnect();
            tryInjectMainWorld();
          }
        });
        try { lateObs.observe(document, { childList: true }); } catch (e) {}
      }
      bridgeStatus.mode = 'fallback';
      mwDirectRef = installMainWorldCore(PAGE_WIN, BRIDGE_CH, initGeoSnapshot, initData.runFilter);
    }

    var geoShim = {
      pushLocationState: function (next) { dispatchBridge('push_loc', next); },
      startNativeWatchForPassthrough: function () { dispatchBridge('native_ctrl', { cmd: 'startWatch' }); },
      stopNativeWatchForPassthrough: function () { dispatchBridge('native_ctrl', { cmd: 'stopWatch' }); },
      requestSingleNativeFix: function (onOk, onErr) {
        pendingSingleFixCbs.push({ onOk: onOk, onErr: onErr });
        dispatchBridge('native_ctrl', { cmd: 'singleFix' });
      },
      setCallbacks: function (cbs) {
        realFixHandler = cbs && cbs.onRealFix;
        realFixErrHandler = cbs && cbs.onRealFixError;
      }
    };
    var runFilter = {
      applyConfig: function (cfg) { dispatchBridge('push_rf', cfg); },
      getTelemetry: function () {
        dispatchBridge('ping', {});
        return bridgeStatus.rfTelemetry;
      }
    };

    var playback = PlaybackEngine.create(initData.config);
    var passthrough = RealLocationPassthrough.create(playback);
    var wakeLock = createWakeLockController();
    wakeLock.setEnabled(initData.config.wakeLockEnabled !== false);

    // Load active route or static pin
    function syncRouteFromStore(data) {
      if (data.staticPin) {
        playback.setStaticPin(data.staticPin.lat, data.staticPin.lon, data.staticPin.coordSystem);
        return;
      }
      if (data.activeRouteId && data.routes.length) {
        var found = data.routes.find(function (r) { return r.summary && r.summary.id === data.activeRouteId; });
        if (found) playback.loadRoute(found, false);
      }
    }
    syncRouteFromStore(initData);

    // Child iframes listen for top-frame live coordinates over BroadcastChannel
    var liveLocBc = null;
    try {
      if (typeof BroadcastChannel !== 'undefined') liveLocBc = new BroadcastChannel(CHANNEL_NAME + '_loc');
    } catch (e) {}
    if (!IS_TOP_FRAME && liveLocBc) {
      liveLocBc.onmessage = function (ev) {
        if (ev && ev.data && ev.data.type === 'live_loc' && ev.data.payload) {
          geoShim.pushLocationState(ev.data.payload);
        }
      };
    }

    geoShim.setCallbacks({
      onRealFix: function (lat, lon, acc, alt, spd, hdg) {
        passthrough.updateRealFix(lat, lon, acc, alt, spd, hdg);
      },
      onRealFixError: function (msg) {
        passthrough.setRealFixError(msg);
        if (uiHooks.onToast && msg) uiHooks.onToast(msg);
      }
    });

    function computeEffectiveLocation() {
      var cfg = playback.getConfig();
      var ptState = passthrough.tick(Date.now());
      var targetCs = cfg.coordSystem || 'WGS84';

      if (ptState.phase === 'TRANSITING_TO_REAL' || ptState.phase === 'RETURNING_TO_SIM') {
        if (ptState.currentWgs) {
          var tConv = CoordTransform.convert(ptState.currentWgs.lat, ptState.currentWgs.lon, 'WGS84', targetCs);
          return {
            active: true,
            spoofEnabled: cfg.spoofEnabled !== false,
            useRealLocation: false,
            coordSystem: targetCs,
            latitude: tConv.lat,
            longitude: tConv.lon,
            altitude: ptState.currentWgs.altitude,
            accuracy: ptState.currentWgs.accuracy,
            speed: ptState.currentWgs.speedMps,
            heading: ptState.currentWgs.bearingDeg,
            sensorEnabled: cfg.sensorSynthesis !== false
          };
        }
      }

      if (ptState.phase === 'REAL_LIVE') {
        if (ptState.currentWgs) {
          var rConv = CoordTransform.convert(ptState.currentWgs.lat, ptState.currentWgs.lon, 'WGS84', targetCs);
          return {
            active: true,
            spoofEnabled: cfg.spoofEnabled !== false,
            useRealLocation: true,
            coordSystem: targetCs,
            latitude: rConv.lat,
            longitude: rConv.lon,
            altitude: ptState.currentWgs.altitude,
            accuracy: ptState.currentWgs.accuracy,
            speed: ptState.currentWgs.speedMps,
            heading: ptState.currentWgs.bearingDeg,
            sensorEnabled: cfg.sensorSynthesis !== false
          };
        }
        return {
          active: false,
          spoofEnabled: cfg.spoofEnabled !== false,
          useRealLocation: true,
          coordSystem: targetCs,
          latitude: 0,
          longitude: 0,
          altitude: 42,
          accuracy: 8,
          speed: 0,
          heading: 0,
          sensorEnabled: cfg.sensorSynthesis !== false
        };
      }

      var sim = playback.step(Date.now());
      if (!sim.active) {
        return {
          active: false,
          spoofEnabled: cfg.spoofEnabled !== false,
          useRealLocation: false,
          coordSystem: targetCs,
          latitude: 0,
          longitude: 0,
          altitude: cfg.altitudeMeters || 42,
          accuracy: 6,
          speed: 0,
          heading: 0,
          sensorEnabled: cfg.sensorSynthesis !== false
        };
      }
      var conv = CoordTransform.convert(sim.wgsLat, sim.wgsLon, 'WGS84', targetCs);
      return {
        active: true,
        spoofEnabled: cfg.spoofEnabled !== false,
        useRealLocation: false,
        coordSystem: targetCs,
        latitude: conv.lat,
        longitude: conv.lon,
        altitude: sim.altitude,
        accuracy: sim.accuracy,
        speed: sim.speedMps,
        heading: sim.bearingDeg,
        sensorEnabled: cfg.sensorSynthesis !== false
      };
    }

    var uiHooks = { onTick: null, onToast: null, onRecordPoint: null };
    var recorder = {
      recording: false,
      points: [],
      lastAddedAt: 0
    };

    var tickMs = 500;
    var prevPtPhase = 'INACTIVE';
    var lastPushedActive = null;
    var lastRunFilterJson = JSON.stringify(initData.runFilter || {});

    function runTick() {
      if (!IS_TOP_FRAME) return;
      var eff = computeEffectiveLocation();
      var ptNow = passthrough.getState();
      if (prevPtPhase !== 'INACTIVE' && ptNow.phase === 'INACTIVE') {
        geoShim.stopNativeWatchForPassthrough();
      }
      prevPtPhase = ptNow.phase;
      var curActive = !!(eff.active || eff.useRealLocation);
      if (curActive || lastPushedActive !== false) {
        geoShim.pushLocationState(eff);
        if (liveLocBc) {
          try { liveLocBc.postMessage({ type: 'live_loc', payload: eff }); } catch (e) {}
        }
      }
      lastPushedActive = curActive;
      if (typeof uiHooks.onTick === 'function' && (!document || !document.hidden)) {
        try { uiHooks.onTick(eff, playback.getSnapshot(), ptNow); } catch (e) {}
      }
    }

    if (IS_TOP_FRAME) {
      runTick();
      PAGE_WIN.setInterval(runTick, tickMs);
    }

    store.onChange(function (data) {
      playback.updateConfig(data.config);
      if (!playback.getRoute() && !playback.getSnapshot().hasStaticPin) {
        syncRouteFromStore(data);
        runTick();
      }
      var nextRfJson = JSON.stringify(data.runFilter || {});
      if (nextRfJson !== lastRunFilterJson) {
        lastRunFilterJson = nextRfJson;
        runFilter.applyConfig(data.runFilter);
      }
      wakeLock.setEnabled(data.config.wakeLockEnabled !== false);
    });

    // ==================== 11. BUUGOO Material Design 3 Shadow DOM UI (Top Frame Only) ====================
    if (IS_TOP_FRAME) {
      var runtimeErrors = [];
      var pushRuntimeErr = function (msg) {
        var s = String(msg || '').replace(/\s+/g, ' ').trim();
        if (!s) return;
        if (s.length > 90) s = s.slice(0, 87) + '...';
        if (runtimeErrors.length >= 3) runtimeErrors.shift();
        runtimeErrors.push(s);
      };
      if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') {
        try {
          window.addEventListener('error', function (ev) {
            pushRuntimeErr((ev && ev.message) || 'window error');
          });
          window.addEventListener('unhandledrejection', function (ev) {
            var r = ev && ev.reason;
            pushRuntimeErr('Promise: ' + ((r && r.message) ? r.message : String(r || 'rejected')));
          });
        } catch (e) {}
      }

      var mountUi = function () {
        if (document.getElementById('copyroute-shadow-host')) return;
        var rootEl = document.body || document.documentElement;
        if (!rootEl) return;

        var host = document.createElement('div');
        host.id = 'copyroute-shadow-host';
        host.style.cssText = 'position:fixed;top:0;left:0;width:0;height:0;pointer-events:none;z-index:2147483646;';
        rootEl.appendChild(host);

        var shadow = host.attachShadow({ mode: 'open' });

        var CSS = [
          ':host{--canvas:#FAF9F5;--surface:#FFFFFF;--surface-low:#F2F0E8;--surface-con:#EBE8DE;--surface-high:#E3E0D4;--surface-highest:#DAD6C8;--ink:#141413;--text-2:#5E5D59;--muted:#87867F;--accent:#5B7A4A;--primary-con:#DBE8D0;--on-primary-con:#1A3012;--danger:#B53333;--danger-soft:rgba(181,51,51,.10);--warn:#A0701C;--warn-soft:#FAF3E6;--outline:rgba(20,20,19,.14);--hairline:rgba(20,20,19,.08);--inverse:#292927;--on-inverse:#F6F5F0;font-family:-apple-system,BlinkMacSystemFont,"SF Pro Text","PingFang SC","Segoe UI",Roboto,sans-serif;-webkit-font-smoothing:antialiased;color:var(--ink)}',
          '*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}',
          '.hud-wrap{position:fixed;right:14px;bottom:calc(78px + env(safe-area-inset-bottom,0px));pointer-events:auto;touch-action:none;user-select:none;-webkit-user-select:none;will-change:transform;transition:opacity .16s}',
          '.hud-wrap.hidden{opacity:0;pointer-events:none;visibility:hidden}',
          '.hud-wrap.dragging{transition:none !important}',
          '.pill{display:flex;align-items:center;gap:8px;height:44px;padding:0 8px 0 12px;border-radius:999px;background:var(--surface);border:1px solid var(--outline);box-shadow:0 6px 20px rgba(20,20,19,.13),0 2px 5px rgba(20,20,19,.07);color:var(--ink);transition:background-color .18s,color .18s,border-color .18s}',
          '.pill.is-real{background:var(--danger);border-color:var(--danger);color:#FAF9F5}',
          '.pill.is-mini{width:38px;height:38px;padding:0;justify-content:center;border-radius:999px}',
          '.dot{width:8px;height:8px;border-radius:999px;background:var(--muted);flex-shrink:0}',
          '.dot.on{background:var(--accent)}',
          '.dot.pause{background:var(--warn)}',
          '.dot.real{background:#FAF9F5}',
          '.pill-meta{display:flex;flex-direction:column;min-width:68px;max-width:136px;cursor:grab}',
          '.pill-meta strong{font-size:12.5px;font-weight:600;line-height:1.15;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}',
          '.pill-meta small{font-size:10px;opacity:.75;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;line-height:1.15;white-space:nowrap}',
          '.cbtn{width:30px;height:30px;border:0;border-radius:999px;display:inline-flex;align-items:center;justify-content:center;background:var(--surface-con);color:var(--ink);cursor:pointer;padding:0;flex-shrink:0;touch-action:manipulation;transition:transform .1s}',
          '.cbtn:active,.btn:active,.chip:active,.tab:active{transform:scale(.95)}',
          '.cbtn svg,.btn svg,.tab svg{width:15px;height:15px;display:block;flex-shrink:0;pointer-events:none}',
          '.cbtn.primary{background:var(--ink);color:var(--canvas)}',
          '.pill.is-real .cbtn{background:rgba(255,255,255,.22);color:#FAF9F5}',
          '.backdrop{position:fixed;inset:0;background:rgba(20,20,19,.38);pointer-events:none;visibility:hidden;opacity:0;transition:opacity .18s ease,visibility .18s ease}',
          '.backdrop.open{pointer-events:auto;visibility:visible;opacity:1}',
          '.sheet{position:fixed;left:0;right:0;bottom:0;max-height:82vh;max-height:82dvh;background:var(--canvas);border-radius:28px 28px 0 0;box-shadow:0 -10px 32px rgba(20,20,19,.18);display:flex;flex-direction:column;pointer-events:none;visibility:hidden;padding-bottom:env(safe-area-inset-bottom,0px);will-change:transform;transform:translate3d(0,104%,0);transition:transform .24s cubic-bezier(.22,1,.36,1),visibility .24s}',
          '.sheet.open{pointer-events:auto;visibility:visible;transform:translate3d(0,0,0)}',
          '@media(min-width:640px){.sheet{max-width:460px;left:auto;right:18px;bottom:18px;max-height:80vh;max-height:80dvh;border-radius:28px}}',
          '.handle{width:36px;height:4px;border-radius:999px;background:var(--surface-highest);margin:10px auto 4px;flex-shrink:0}',
          '.sheet-head{display:flex;align-items:center;justify-content:space-between;padding:6px 18px 10px}',
          '.eyebrow{font-size:10.5px;font-weight:700;letter-spacing:1.3px;color:var(--muted);text-transform:uppercase}',
          '.title{font-size:18px;font-weight:500;letter-spacing:-.02em;margin:2px 0 0}',
          '.tabs{display:flex;gap:6px;padding:0 16px 10px}',
          '.tab{flex:1;height:34px;border:0;border-radius:999px;background:var(--surface-con);color:var(--text-2);font-size:12.5px;font-weight:500;cursor:pointer;touch-action:manipulation;transition:background-color .14s,color .14s,transform .1s}',
          '.tab.active{background:var(--primary-con);color:var(--on-primary-con);font-weight:600}',
          '.body{flex:1;overflow-y:auto;padding:2px 16px 18px;-webkit-overflow-scrolling:touch;overscroll-behavior:contain;display:flex;flex-direction:column;gap:12px}',
          '.card{background:var(--surface-low);border-radius:20px;padding:14px;contain:layout style}',
          '.card-hd{display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:8px}',
          '.card-ttl{font-size:14.5px;font-weight:600;letter-spacing:-.01em}',
          '.sub{font-size:12px;color:var(--text-2);line-height:1.45}',
          '.mono{font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:11.5px}',
          '.btn-row{display:flex;flex-wrap:wrap;gap:8px}',
          '.btn{height:38px;padding:0 16px;border:0;border-radius:999px;background:var(--surface-con);color:var(--ink);font-size:13px;font-weight:500;cursor:pointer;display:inline-flex;align-items:center;justify-content:center;gap:6px;touch-action:manipulation;transition:transform .1s,background-color .14s}',
          '.btn.pri{background:var(--ink);color:var(--canvas)}',
          '.btn.tonal{background:var(--primary-con);color:var(--on-primary-con);font-weight:600}',
          '.btn.danger{background:var(--danger);color:#FAF9F5;font-weight:600}',
          '.btn.danger-soft{background:var(--danger-soft);color:var(--danger);font-weight:600}',
          '.btn.out{background:transparent;border:1px solid var(--outline)}',
          '.btn.sm{height:32px;padding:0 12px;font-size:12px}',
          '.chip-row{display:flex;flex-wrap:wrap;gap:6px}',
          '.chip{height:30px;padding:0 12px;border:0;border-radius:999px;background:var(--surface-con);color:var(--text-2);font-size:12px;font-weight:500;cursor:pointer;display:inline-flex;align-items:center;gap:4px;touch-action:manipulation;transition:transform .1s,background-color .14s}',
          '.chip.active{background:var(--primary-con);color:var(--on-primary-con);font-weight:600}',
          '.chip.warn{background:var(--danger-soft);color:var(--danger);font-weight:600}',
          '.seg{display:flex;padding:4px;border-radius:999px;background:var(--surface-con);gap:4px}',
          '.seg button{flex:1;height:32px;border:0;border-radius:999px;background:transparent;color:var(--text-2);font-size:12.5px;font-weight:500;cursor:pointer;touch-action:manipulation}',
          '.seg button.active{background:var(--primary-con);color:var(--on-primary-con);font-weight:600}',
          '.inp,textarea.inp{width:100%;border:1px solid var(--outline);border-radius:12px;background:var(--surface);color:var(--ink);padding:9px 12px;font-size:14px;outline:none;font-family:inherit;-webkit-appearance:none}',
          '@media(pointer:coarse){.inp,textarea.inp{font-size:16px}}',
          '.inp:focus,textarea.inp:focus{border-color:var(--accent);border-width:1.5px}',
          'textarea.inp{min-height:84px;resize:vertical;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:13px}',
          '@media(pointer:coarse){textarea.inp{font-size:16px}}',
          '.row-sw{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:4px 0;cursor:pointer}',
          '.sw{position:relative;width:44px;height:26px;border-radius:999px;background:var(--surface-highest);border:1.8px solid rgba(20,20,19,.36);flex-shrink:0;transition:all .18s}',
          '.sw::after{content:"";position:absolute;top:50%;left:5px;width:12px;height:12px;border-radius:999px;background:rgba(20,20,19,.54);transform:translateY(-50%);transition:all .18s cubic-bezier(.34,1.56,.64,1)}',
          '.sw.on{background:var(--accent);border-color:var(--accent)}',
          '.sw.on::after{left:21px;width:18px;height:18px;background:#FFFFFF}',
          'input[type=range]{width:100%;accent-color:var(--accent);margin:6px 0}',
          '.alert{padding:10px 12px;border-radius:14px;background:var(--danger-soft);color:var(--danger);font-size:12px;line-height:1.4}',
          '.warn-box{padding:10px 12px;border-radius:14px;background:var(--warn-soft);color:var(--warn);font-size:12px;line-height:1.4}',
          '.badge{display:inline-flex;align-items:center;padding:3px 9px;border-radius:999px;font-size:11px;font-weight:500;background:var(--surface-con);color:var(--text-2)}',
          '.badge.ok{background:var(--primary-con);color:var(--on-primary-con)}',
          '.badge.err{background:var(--danger-soft);color:var(--danger)}',
          '.route-item{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:10px 12px;border-radius:16px;background:var(--surface);border:1px solid var(--hairline)}',
          '.route-item.active{border-color:var(--accent);background:#F5F9F2}',
          '.toast{position:fixed;left:16px;right:16px;bottom:calc(74px + env(safe-area-inset-bottom,0px));margin:0 auto;max-width:420px;background:var(--inverse);color:var(--on-inverse);padding:11px 16px;border-radius:16px;font-size:13px;font-weight:500;text-align:center;box-shadow:0 8px 24px rgba(20,20,19,.24);opacity:0;pointer-events:none;transform:translateY(8px);transition:all .2s}',
          '.toast.show{opacity:1;transform:translateY(0)}'
        ].join('\n');

        var styleEl = document.createElement('style');
        styleEl.textContent = CSS;
        shadow.appendChild(styleEl);

        var uiRoot = document.createElement('div');
        shadow.appendChild(uiRoot);

        function svgIcon(paths) {
          return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + paths + '</svg>';
        }
        var ICONS = {
          play: '<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M8 5.5v13l10-6.5-10-6.5z"/></svg>',
          pause: '<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><rect x="6.5" y="5" width="4" height="14" rx="1.2"/><rect x="13.5" y="5" width="4" height="14" rx="1.2"/></svg>',
          crosshair: svgIcon('<circle cx="12" cy="12" r="3"/><path d="M12 2v3m0 14v3M2 12h3m14 0h3"/><circle cx="12" cy="12" r="7"/>'),
          returnSim: svgIcon('<path d="M9 14l-4-4 4-4"/><path d="M5 10h10a4 4 0 0 1 0 8h-3"/>'),
          chevronUp: svgIcon('<path d="M6 15l6-6 6 6"/>'),
          close: svgIcon('<path d="M6 6l12 12M18 6L6 18"/>'),
          stop: '<svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><rect x="6" y="6" width="12" height="12" rx="2"/></svg>',
          minimize: svgIcon('<path d="M4 14h6v6M20 10h-6V4M14 10l7-7M10 14l-7 7"/>')
        };

        var isExpanded = false;
        var isMinimized = !!(store.get().hudPos && store.get().hudPos.minimized);
        var activeTab = 'control';
        var toastTimer = null;

        uiRoot.innerHTML = [
          '<div class="backdrop" id="backdrop"></div>',
          '<div class="sheet" id="sheet">',
          '  <div class="handle" id="sheet-handle"></div>',
          '  <div class="sheet-head">',
          '    <div><div class="eyebrow">COPYROUTE · BUUGOO M3</div><div class="title">Safari 定位与路线台</div></div>',
          '    <button class="cbtn" id="btn-close" title="收起">' + ICONS.close + '</button>',
          '  </div>',
          '  <div class="tabs" id="tabs">',
          '    <button class="tab active" data-tab="control">控制</button>',
          '    <button class="tab" data-tab="routes">路线</button>',
          '    <button class="tab" data-tab="filter">点位</button>',
          '    <button class="tab" data-tab="settings">设置</button>',
          '  </div>',
          '  <div class="body" id="sheet-body"></div>',
          '</div>',
          '<div class="hud-wrap" id="hud-wrap">',
          '  <div class="pill" id="hud-pill"></div>',
          '</div>',
          '<div class="toast" id="toast"></div>'
        ].join('');

        var backdrop = shadow.getElementById('backdrop');
        var sheet = shadow.getElementById('sheet');
        var sheetBody = shadow.getElementById('sheet-body');
        var tabsEl = shadow.getElementById('tabs');
        var hudWrap = shadow.getElementById('hud-wrap');
        var hudPill = shadow.getElementById('hud-pill');
        var toastEl = shadow.getElementById('toast');

        function showToast(msg) {
          if (!msg) return;
          toastEl.textContent = msg;
          toastEl.classList.add('show');
          if (toastTimer) clearTimeout(toastTimer);
          toastTimer = setTimeout(function () { toastEl.classList.remove('show'); }, 2400);
        }
        uiHooks.onToast = showToast;

        function setExpanded(flag) {
          isExpanded = !!flag;
          backdrop.classList.toggle('open', isExpanded);
          sheet.classList.toggle('open', isExpanded);
          hudWrap.classList.toggle('hidden', isExpanded);
          if (isExpanded) renderSheetBody();
        }

        backdrop.addEventListener('click', function () { setExpanded(false); });
        shadow.getElementById('btn-close').addEventListener('click', function () { setExpanded(false); });
        shadow.getElementById('sheet-handle').addEventListener('click', function () { setExpanded(false); });

        tabsEl.addEventListener('click', function (ev) {
          var btn = ev.target.closest('button[data-tab]');
          if (!btn) return;
          activeTab = btn.getAttribute('data-tab');
          Array.prototype.forEach.call(tabsEl.querySelectorAll('.tab'), function (t) {
            t.classList.toggle('active', t === btn);
          });
          renderSheetBody();
        });

        // Drag support for floating pill (GPU translate3d + rAF, attach window listeners only during active drag)
        var lastDraggedAt = 0;
        (function setupDrag() {
          var dragState = null;
          var rafId = 0;
          var pendingDx = 0;
          var pendingDy = 0;
          var pos = store.get().hudPos || {};
          if (typeof pos.x === 'number' && typeof pos.y === 'number') {
            hudWrap.style.right = 'auto';
            hudWrap.style.bottom = 'auto';
            hudWrap.style.left = Math.max(8, Math.min(window.innerWidth - 80, pos.x)) + 'px';
            hudWrap.style.top = Math.max(44, Math.min(window.innerHeight - 60, pos.y)) + 'px';
          }

          function getPt(e) {
            return e.touches && e.touches[0] ? { x: e.touches[0].clientX, y: e.touches[0].clientY } : { x: e.clientX, y: e.clientY };
          }
          function detachDragListeners() {
            window.removeEventListener('touchmove', onMove);
            window.removeEventListener('touchend', onEnd);
            window.removeEventListener('touchcancel', onEnd);
            window.removeEventListener('mousemove', onMove);
            window.removeEventListener('mouseup', onEnd);
          }
          function flushFrame() {
            rafId = 0;
            if (!dragState) return;
            hudWrap.style.transform = 'translate3d(' + pendingDx + 'px,' + pendingDy + 'px,0)';
          }
          function onStart(e) {
            if (e.target.closest('button')) return;
            var pt = getPt(e);
            var rect = hudWrap.getBoundingClientRect();
            dragState = {
              sx: pt.x,
              sy: pt.y,
              ox: rect.left,
              oy: rect.top,
              maxW: Math.max(8, window.innerWidth - rect.width - 8),
              maxH: Math.max(24, window.innerHeight - rect.height - 12),
              moved: false
            };
            pendingDx = 0;
            pendingDy = 0;
            if (e.type === 'touchstart') {
              window.addEventListener('touchmove', onMove, { passive: false });
              window.addEventListener('touchend', onEnd, { passive: true });
              window.addEventListener('touchcancel', onEnd, { passive: true });
            } else {
              window.addEventListener('mousemove', onMove);
              window.addEventListener('mouseup', onEnd);
            }
          }
          function onMove(e) {
            if (!dragState) return;
            var pt = getPt(e);
            var dx = pt.x - dragState.sx;
            var dy = pt.y - dragState.sy;
            if (!dragState.moved && Math.hypot(dx, dy) < 6) return;
            if (!dragState.moved) {
              dragState.moved = true;
              hudWrap.classList.add('dragging');
            }
            if (e.cancelable) e.preventDefault();
            var nx = Math.max(8, Math.min(dragState.maxW, dragState.ox + dx));
            var ny = Math.max(24, Math.min(dragState.maxH, dragState.oy + dy));
            pendingDx = nx - dragState.ox;
            pendingDy = ny - dragState.oy;
            if (!rafId && typeof requestAnimationFrame === 'function') {
              rafId = requestAnimationFrame(flushFrame);
            } else if (typeof requestAnimationFrame !== 'function') {
              flushFrame();
            }
          }
          function onEnd() {
            detachDragListeners();
            if (rafId && typeof cancelAnimationFrame === 'function') {
              cancelAnimationFrame(rafId);
              rafId = 0;
            }
            if (!dragState) return;
            hudWrap.classList.remove('dragging');
            if (dragState.moved) {
              lastDraggedAt = Date.now();
              var finalX = dragState.ox + pendingDx;
              var finalY = dragState.oy + pendingDy;
              hudWrap.style.transform = '';
              hudWrap.style.right = 'auto';
              hudWrap.style.bottom = 'auto';
              hudWrap.style.left = finalX + 'px';
              hudWrap.style.top = finalY + 'px';
              store.updateMeta(function (d) {
                d.hudPos = { x: finalX, y: finalY, minimized: isMinimized };
                return d;
              });
            }
            dragState = null;
          }
          hudWrap.addEventListener('touchstart', onStart, { passive: true });
          hudWrap.addEventListener('mousedown', onStart);
        })();

        var pillRefs = {
          mode: 'none',
          lastPlayIcon: null,
          lastRealIcon: null,
          dot: null,
          main: null,
          sub: null,
          playBtn: null,
          realBtn: null
        };

        function handlePlayPauseAction() {
          var ps = passthrough.getState();
          if (ps.isUsingRealLocation) {
            passthrough.returnToSimulated(true);
            geoShim.stopNativeWatchForPassthrough();
            showToast('正在按配置速度回归模拟路线，到达后自动继续');
            return;
          }
          if (ps.isReturningToSim) {
            passthrough.setResumeOnArrival(true);
            showToast('已设为回归模拟路线后自动继续');
            return;
          }
          if (!playback.getRoute()) {
            setExpanded(true);
            activeTab = 'routes';
            renderSheetBody();
            showToast('请先选择或导入路线');
            return;
          }
          playback.togglePlayPause();
        }

        function handleRealToggleAction() {
          passthrough.toggle();
          var ps = passthrough.getState();
          if (ps.isUsingRealLocation) {
            geoShim.startNativeWatchForPassthrough();
            showToast('正以配置速度切向真实位置');
          } else if (ps.isReturningToSim) {
            geoShim.stopNativeWatchForPassthrough();
            showToast('正在等速返回模拟路线');
          } else {
            geoShim.stopNativeWatchForPassthrough();
          }
        }

        function ensurePillDom(mode) {
          if (pillRefs.mode === mode) return;
          pillRefs.mode = mode;
          pillRefs.lastPlayIcon = null;
          pillRefs.lastRealIcon = null;
          if (mode === 'mini') {
            hudPill.innerHTML = '<span class="dot" id="pill-dot"></span>';
            pillRefs.dot = shadow.getElementById('pill-dot');
            pillRefs.main = null;
            pillRefs.sub = null;
            pillRefs.playBtn = null;
            pillRefs.realBtn = null;
            hudPill.onclick = function () {
              if (Date.now() - lastDraggedAt < 250) return;
              isMinimized = false;
              store.update(function (d) { d.hudPos.minimized = false; return d; });
              renderPill(computeEffectiveLocation(), playback.getSnapshot(), passthrough.getState());
            };
            return;
          }
          hudPill.onclick = null;
          hudPill.innerHTML = [
            '<span class="dot" id="pill-dot"></span>',
            '<div class="pill-meta" id="pill-open"><strong id="pill-main"></strong><small id="pill-sub"></small></div>',
            '<button class="cbtn primary" id="pill-play" title="播放/暂停"></button>',
            '<button class="cbtn" id="pill-real" title="切回真实位置"></button>',
            '<button class="cbtn" id="pill-expand" title="展开面板">' + ICONS.chevronUp + '</button>'
          ].join('');
          pillRefs.dot = shadow.getElementById('pill-dot');
          pillRefs.main = shadow.getElementById('pill-main');
          pillRefs.sub = shadow.getElementById('pill-sub');
          pillRefs.playBtn = shadow.getElementById('pill-play');
          pillRefs.realBtn = shadow.getElementById('pill-real');

          shadow.getElementById('pill-open').addEventListener('click', function () {
            if (Date.now() - lastDraggedAt < 250) return;
            setExpanded(true);
          });
          shadow.getElementById('pill-expand').addEventListener('click', function () { setExpanded(true); });
          pillRefs.playBtn.addEventListener('click', handlePlayPauseAction);
          pillRefs.realBtn.addEventListener('click', handleRealToggleAction);
        }

        function renderPill(eff, snap, ptState) {
          var cfg = playback.getConfig();
          var dotCls = ptState.isUsingRealLocation ? 'real' : (snap.status === 'PLAYING' ? 'on' : (eff.active ? 'pause' : ''));
          if (isMinimized) {
            ensurePillDom('mini');
            hudPill.className = 'pill is-mini' + (ptState.isUsingRealLocation ? ' is-real' : '');
            if (pillRefs.dot) pillRefs.dot.className = 'dot ' + dotCls;
            return;
          }
          ensurePillDom('full');
          hudPill.className = 'pill' + (ptState.isUsingRealLocation ? ' is-real' : '');
          if (pillRefs.dot) pillRefs.dot.className = 'dot ' + dotCls;

          var mainText = ptState.isTransitioningToReal
            ? (ptState.hasRealFix ? ('去真实 ' + Math.round(ptState.remainingTransitMeters) + 'm') : '等待真实GPS')
            : (ptState.isRealLive ? (ptState.hasRealFix ? '真实位置' : '等待真实GPS')
              : (ptState.isReturningToSim ? ('回模拟 ' + Math.round(ptState.remainingTransitMeters) + 'm')
                : (snap.status === 'PLAYING' ? Number(eff.speed).toFixed(1) + ' m/s'
                  : (eff.active ? (snap.hasStaticPin ? '静态钉点' : '已驻留') : '未加载路线'))));
          var subText = eff.active ? (Number(eff.latitude).toFixed(4) + ',' + Number(eff.longitude).toFixed(4) + ' · ' + cfg.coordSystem) : '点开导入路线';

          if (pillRefs.main && pillRefs.main.textContent !== mainText) pillRefs.main.textContent = mainText;
          if (pillRefs.sub && pillRefs.sub.textContent !== subText) pillRefs.sub.textContent = subText;

          var isPlaying = snap.status === 'PLAYING';
          if (pillRefs.playBtn && pillRefs.lastPlayIcon !== isPlaying) {
            pillRefs.lastPlayIcon = isPlaying;
            pillRefs.playBtn.innerHTML = isPlaying ? ICONS.pause : ICONS.play;
          }
          var isReal = !!ptState.isUsingRealLocation;
          if (pillRefs.realBtn && pillRefs.lastRealIcon !== isReal) {
            pillRefs.lastRealIcon = isReal;
            pillRefs.realBtn.innerHTML = isReal ? ICONS.returnSim : ICONS.crosshair;
            pillRefs.realBtn.title = isReal ? '返回模拟位置' : '切回真实位置';
          }
        }

        function copyTextSafe(text) {
          if (navigator.clipboard && navigator.clipboard.writeText) {
            return navigator.clipboard.writeText(text).then(function () { return true; }).catch(function () {
              return fallbackCopy();
            });
          }
          return Promise.resolve(fallbackCopy());

          function fallbackCopy() {
            try {
              var ta = document.createElement('textarea');
              ta.value = text;
              ta.setAttribute('readonly', '');
              ta.style.cssText = 'position:fixed;top:-9999px;left:-9999px;opacity:0;';
              (document.body || document.documentElement).appendChild(ta);
              ta.select();
              ta.setSelectionRange(0, text.length);
              var ok = document.execCommand && document.execCommand('copy');
              ta.remove();
              return !!ok;
            } catch (e) {
              return false;
            }
          }
        }

        function bridgeLabelText() {
          var modeTxt = bridgeStatus.mode === 'direct' ? '主世界直连' : (bridgeStatus.mode === 'bridge' ? '主世界桥接' : '兼容回退');
          var ok = bridgeStatus.mode === 'direct' || bridgeStatus.mode === 'bridge';
          return {
            ok: ok,
            text: modeTxt + ' · ' + bridgeStatus.watchers + ' 监听 · ' + bridgeStatus.deliverCount + ' 次下发'
          };
        }

        function escHtml(str) {
          return String(str == null ? '' : str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;');
        }

        function formatDist(m) {
          return m >= 1000 ? (m / 1000).toFixed(2) + ' km' : Math.round(m) + ' m';
        }

        function realAlertText(ptState) {
          var base = '当前处于真实位置通道。点击「继续并回归模拟」或「返回模拟位置」后，将保持当前速度平滑追回原轨迹。';
          if (ptState.hasRealFix && ptState.realTargetLat != null && ptState.realTargetLon != null) {
            var line = base + ' 真实 GPS 目标：' + Number(ptState.realTargetLat).toFixed(5) + ', ' + Number(ptState.realTargetLon).toFixed(5) + '（精度 ±' + Math.round(ptState.realFixAccuracy || 0) + ' m）';
            if ((ptState.realFixAccuracy || 0) > 65) line += '，精度较差，建议确认 iOS「精确位置」已开启';
            return line;
          }
          if (ptState.realFixError) return base + ' ' + ptState.realFixError;
          return base + ' 正在获取 Safari 原生 GPS 坐标，请稍候...';
        }

        function renderSheetBody() {
          if (!isExpanded) return;
          var data = store.get();
          var cfg = playback.getConfig();
          var snap = playback.getSnapshot();
          var ptState = passthrough.getState();
          var eff = computeEffectiveLocation();
          var tel = runFilter.getTelemetry();

          if (activeTab === 'control') {
            var loopList = [
              ['ONCE', '单次'],
              ['REPEAT_N', '循环N次'],
              ['INFINITE', '无限循环'],
              ['PING_PONG_N', '往返N次'],
              ['PING_PONG_INFINITE', '无限往返']
            ];
            sheetBody.innerHTML = [
              ptState.isUsingRealLocation
                ? '<div class="alert" id="ctrl-real-alert">' + escHtml(realAlertText(ptState)) + '</div>'
                : (ptState.isReturningToSim
                  ? '<div class="warn-box">正在按配置速度回归模拟路线（剩余约 ' + Math.round(ptState.remainingTransitMeters) + ' m）' + (ptState.willResumeOnArrival ? '，到达后将自动继续回放。' : '，到达后保持驻留。') + '</div>'
                  : ''),
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">' + escHtml(snap.routeName || (snap.hasStaticPin ? '静态钉点定位' : '尚未加载路线')) + '</span><span class="badge ok" id="ctrl-cs-badge">' + escHtml(cfg.coordSystem) + '</span></div>',
              '  <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;margin-bottom:4px">',
              '    <span class="badge ' + (bridgeLabelText().ok ? 'ok' : '') + '" id="ctrl-bridge-badge">' + bridgeLabelText().text + '</span>',
              '  </div>',
              '  <div class="mono" id="ctrl-coords">' + (eff.active ? (Number(eff.latitude).toFixed(6) + ', ' + Number(eff.longitude).toFixed(6) + ' · ' + Number(eff.speed).toFixed(1) + ' m/s') : '当前未激活定位输出，请在「路线」导入或选点') + '</div>',
              '  <input type="range" id="ctrl-seek" min="0" max="1000" value="' + Math.round(snap.progress * 1000) + '" ' + (snap.totalDistanceMeters > 0 ? '' : 'disabled') + ' />',
              '  <div class="btn-row">',
              '    <button class="btn pri" id="ctrl-play">' + (
                ptState.isUsingRealLocation
                  ? (ICONS.play + '<span>继续并回归模拟</span>')
                  : (ptState.isReturningToSim
                    ? (ICONS.play + '<span>' + (ptState.willResumeOnArrival ? '正在回归并继续' : '回归后自动继续') + '</span>')
                    : (snap.status === 'PLAYING' ? (ICONS.pause + '<span>暂停回放</span>') : (ICONS.play + '<span>开始回放</span>')))
              ) + '</button>',
              '    <button class="btn" id="ctrl-stop">' + ICONS.stop + '<span>重置</span></button>',
              '    <button class="btn ' + (ptState.isUsingRealLocation ? 'danger' : 'tonal') + '" id="ctrl-real">' + (ptState.isUsingRealLocation ? ICONS.returnSim + '<span>返回模拟位置</span>' : ICONS.crosshair + '<span>切回真实位置</span>') + '</button>',
              '    <button class="btn out sm" id="ctrl-min">' + ICONS.minimize + '<span>收起为圆点</span></button>',
              '  </div>',
              '</div>',
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">移动速度</span><span class="mono" id="ctrl-spd-lbl">' + Number(cfg.fixedSpeedMps).toFixed(1) + ' m/s</span></div>',
              '  <input type="range" id="ctrl-spd" min="0.5" max="12.0" step="0.1" value="' + cfg.fixedSpeedMps + '" />',
              '  <div class="chip-row" id="ctrl-presets">',
              '    <button class="chip ' + (Math.abs(cfg.fixedSpeedMps - 1.4) < 0.05 ? 'active' : '') + '" data-spd="1.4">步行 1.4</button>',
              '    <button class="chip ' + (Math.abs(cfg.fixedSpeedMps - 2.8) < 0.05 ? 'active' : '') + '" data-spd="2.8">慢跑 2.8</button>',
              '    <button class="chip ' + (Math.abs(cfg.fixedSpeedMps - 4.2) < 0.05 ? 'active' : '') + '" data-spd="4.2">快跑 4.2</button>',
              '    <button class="chip ' + (Math.abs(cfg.fixedSpeedMps - 5.5) < 0.05 ? 'active' : '') + '" data-spd="5.5">冲刺 5.5</button>',
              '  </div>',
              '  <div style="height:10px"></div>',
              '  <div class="card-hd" style="margin-bottom:6px"><span class="card-ttl">循环方式</span></div>',
              '  <div class="chip-row" id="ctrl-loops">' + loopList.map(function (it) {
                return '<button class="chip ' + (cfg.loopMode === it[0] ? 'active' : '') + '" data-loop="' + it[0] + '">' + it[1] + '</button>';
              }).join('') + '</div>',
              '</div>',
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">页面坐标系与全局开关</span></div>',
              '  <div class="seg" id="ctrl-cs">',
              '    <button class="' + (cfg.coordSystem === 'WGS84' ? 'active' : '') + '" data-cs="WGS84">WGS-84</button>',
              '    <button class="' + (cfg.coordSystem === 'GCJ02' ? 'active' : '') + '" data-cs="GCJ02">GCJ-02</button>',
              '    <button class="' + (cfg.coordSystem === 'BD09' ? 'active' : '') + '" data-cs="BD09">BD-09</button>',
              '  </div>',
              '  <div style="height:8px"></div>',
              '  <label class="row-sw" id="sw-spoof-row"><span class="sub" style="color:var(--ink);font-size:13.5px;font-weight:500">启用定位注入</span><span class="sw ' + (cfg.spoofEnabled !== false ? 'on' : '') + '"></span></label>',
              '  <label class="row-sw" id="sw-wake-row"><span class="sub" style="color:var(--ink);font-size:13.5px;font-weight:500">Safari 前台保持亮屏（Wake Lock）</span><span class="sw ' + (cfg.wakeLockEnabled !== false ? 'on' : '') + '"></span></label>',
              '</div>'
            ].join('');

            shadow.getElementById('ctrl-play').onclick = function () {
              handlePlayPauseAction();
              renderSheetBody();
            };
            shadow.getElementById('ctrl-stop').onclick = function () {
              passthrough.disable();
              geoShim.stopNativeWatchForPassthrough();
              playback.stop();
              renderSheetBody();
            };
            shadow.getElementById('ctrl-real').onclick = function () {
              handleRealToggleAction();
              renderSheetBody();
            };
            shadow.getElementById('ctrl-min').onclick = function () {
              isMinimized = true;
              setExpanded(false);
              store.updateMeta(function (d) { d.hudPos.minimized = true; return d; });
              renderPill(eff, snap, ptState);
            };
            shadow.getElementById('ctrl-seek').oninput = function (e) {
              playback.seekProgress(Number(e.target.value) / 1000.0);
            };
            var spdSlider = shadow.getElementById('ctrl-spd');
            var spdLbl = shadow.getElementById('ctrl-spd-lbl');
            var presetsWrap = shadow.getElementById('ctrl-presets');
            var loopsWrap = shadow.getElementById('ctrl-loops');
            var csWrap = shadow.getElementById('ctrl-cs');
            var csBadge = shadow.getElementById('ctrl-cs-badge');

            function syncPresetHighlight(v) {
              Array.prototype.forEach.call(presetsWrap.querySelectorAll('button[data-spd]'), function (btn) {
                btn.classList.toggle('active', Math.abs(parseFloat(btn.getAttribute('data-spd')) - v) < 0.05);
              });
            }

            spdSlider.oninput = function (e) {
              var v = parseFloat(e.target.value);
              spdLbl.textContent = v.toFixed(1) + ' m/s';
              syncPresetHighlight(v);
              store.updateMeta(function (d) { d.config.fixedSpeedMps = v; return d; }, { debounceMs: 220 });
            };
            presetsWrap.onclick = function (e) {
              var b = e.target.closest('button[data-spd]');
              if (!b) return;
              var v = parseFloat(b.getAttribute('data-spd'));
              spdSlider.value = String(v);
              spdLbl.textContent = v.toFixed(1) + ' m/s';
              syncPresetHighlight(v);
              store.updateMeta(function (d) { d.config.fixedSpeedMps = v; return d; });
            };
            loopsWrap.onclick = function (e) {
              var b = e.target.closest('button[data-loop]');
              if (!b) return;
              var m = b.getAttribute('data-loop');
              Array.prototype.forEach.call(loopsWrap.querySelectorAll('button[data-loop]'), function (btn) {
                btn.classList.toggle('active', btn === b);
              });
              store.updateMeta(function (d) { d.config.loopMode = m; return d; });
            };
            csWrap.onclick = function (e) {
              var b = e.target.closest('button[data-cs]');
              if (!b) return;
              var cs = b.getAttribute('data-cs');
              Array.prototype.forEach.call(csWrap.querySelectorAll('button[data-cs]'), function (btn) {
                btn.classList.toggle('active', btn === b);
              });
              if (csBadge) csBadge.textContent = cs;
              store.updateMeta(function (d) { d.config.coordSystem = cs; d.config._coordExplicit = true; return d; });
            };
            shadow.getElementById('sw-spoof-row').onclick = function (e) {
              var sw = e.currentTarget.querySelector('.sw');
              var nextVal = !(store.get().config.spoofEnabled !== false);
              if (sw) sw.classList.toggle('on', nextVal);
              store.updateMeta(function (d) { d.config.spoofEnabled = nextVal; return d; });
            };
            shadow.getElementById('sw-wake-row').onclick = function (e) {
              var sw = e.currentTarget.querySelector('.sw');
              var nextVal = !(store.get().config.wakeLockEnabled !== false);
              if (sw) sw.classList.toggle('on', nextVal);
              store.updateMeta(function (d) { d.config.wakeLockEnabled = nextVal; return d; });
            };
          } else if (activeTab === 'routes') {
            var routesHtml = data.routes.length
              ? data.routes.map(function (r) {
                var active = r.summary.id === data.activeRouteId;
                return [
                  '<div class="route-item ' + (active ? 'active' : '') + '">',
                  '  <div style="min-width:0;flex:1"><div style="font-size:13.5px;font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap">' + escHtml(r.summary.name) + '</div>',
                  '  <div class="sub">' + r.summary.pointCount + ' 点 · ' + formatDist(r.summary.totalDistanceMeters) + ' · ' + escHtml(r.summary.coordSystem) + '</div></div>',
                  '  <div class="btn-row" style="gap:5px">',
                  '    <button class="btn sm ' + (active ? 'tonal' : 'pri') + '" data-act="use" data-id="' + r.summary.id + '">' + (active ? '已加载' : '使用') + '</button>',
                  '    <button class="btn sm out" data-act="copy" data-id="' + r.summary.id + '">导出</button>',
                  '    <button class="btn sm danger-soft" data-act="del" data-id="' + r.summary.id + '">删</button>',
                  '  </div>',
                  '</div>'
                ].join('');
              }).join('')
              : '<div class="sub">暂无路线。可从安卓端 CopyRoute 导出 GPX / JSON / 纯文本坐标后粘贴到下方导入，或在浏览器保持亮屏时直接录制。</div>';

            sheetBody.innerHTML = [
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">已保存路线（' + data.routes.length + '）</span><button class="btn sm tonal" id="rt-loc-once">读取当前真实坐标</button></div>',
              '  <div style="display:flex;flex-direction:column;gap:8px" id="rt-list">' + routesHtml + '</div>',
              '</div>',
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">导入路线（互通安卓端 GPX / JSON / GeoJSON / 坐标文本）</span></div>',
              '  <input class="inp" id="rt-name" placeholder="路线名称（可选）" style="margin-bottom:8px" />',
              '  <textarea class="inp" id="rt-text" placeholder="粘贴 GPX、CopyRoute JSON、GeoJSON，或每行一个 lat,lon 坐标"></textarea>',
              '  <div class="btn-row" style="margin-top:10px">',
              '    <button class="btn pri" id="rt-import-btn">解析并保存路线</button>',
              '    <label class="btn out" style="cursor:pointer">选择文件导入<input type="file" id="rt-file" accept=".gpx,.json,.geojson,.txt" style="display:none" /></label>',
              '  </div>',
              '</div>',
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">静态钉点（快速定在单点）</span></div>',
              '  <input class="inp mono" id="pin-inp" placeholder="输入 lat, lon（例如 41.7652, 123.4143）" value="' + (data.staticPin ? (data.staticPin.lat.toFixed(6) + ', ' + data.staticPin.lon.toFixed(6)) : '') + '" />',
              '  <div class="btn-row" style="margin-top:10px">',
              '    <button class="btn tonal" id="pin-set">应用静态钉点</button>',
              (data.staticPin ? '<button class="btn out" id="pin-clear">清除钉点</button>' : ''),
              '  </div>',
              '</div>'
            ].join('');

            shadow.getElementById('rt-list').onclick = function (e) {
              var btn = e.target.closest('button[data-act]');
              if (!btn) return;
              var act = btn.getAttribute('data-act');
              var id = btn.getAttribute('data-id');
              var found = store.get().routes.find(function (r) { return r.summary.id === id; });
              if (!found) return;
              if (act === 'use') {
                passthrough.disable();
                geoShim.stopNativeWatchForPassthrough();
                store.updateMeta(function (d) { d.activeRouteId = id; d.staticPin = null; return d; });
                playback.loadRoute(found, false);
                showToast('已加载路线：' + found.summary.name);
                renderSheetBody();
              } else if (act === 'copy') {
                var text = RouteSerializer.exportToJson(found);
                copyTextSafe(text).then(function (ok) {
                  showToast(ok ? '已复制 CopyRoute JSON 到剪贴板' : '复制失败，请手动导出');
                });
              } else if (act === 'del') {
                store.updateRoutes(function (routesArr) {
                  return routesArr.filter(function (r) { return r.summary.id !== id; });
                });
                if (store.get().activeRouteId === id) {
                  store.updateMeta(function (d) { d.activeRouteId = ''; return d; });
                }
                if (snap.routeId === id) playback.loadRoute(null, false);
                renderSheetBody();
              }
            };

            shadow.getElementById('rt-import-btn').onclick = function () {
              var nameVal = shadow.getElementById('rt-name').value.trim();
              var rawVal = shadow.getElementById('rt-text').value;
              try {
                var parsed = RouteSerializer.parseRouteText(rawVal, nameVal || '导入路线');
                passthrough.disable();
                geoShim.stopNativeWatchForPassthrough();
                store.updateRoutes(function (routesArr) {
                  routesArr.unshift(parsed.detail);
                  return routesArr;
                });
                store.updateMeta(function (d) {
                  d.activeRouteId = parsed.detail.summary.id;
                  d.staticPin = null;
                  return d;
                });
                playback.loadRoute(parsed.detail, false);
                showToast('已导入 ' + parsed.format + '（' + parsed.detail.summary.pointCount + ' 点）');
                renderSheetBody();
              } catch (err) {
                showToast(err && err.message ? err.message : '导入失败');
              }
            };

            shadow.getElementById('rt-file').onchange = function (e) {
              var file = e.target.files && e.target.files[0];
              if (!file) return;
              var reader = new FileReader();
              reader.onload = function () {
                shadow.getElementById('rt-text').value = String(reader.result || '');
                if (!shadow.getElementById('rt-name').value.trim()) {
                  shadow.getElementById('rt-name').value = file.name.replace(/\.[^.]+$/, '');
                }
              };
              reader.readAsText(file);
            };

            shadow.getElementById('rt-loc-once').onclick = function () {
              geoShim.requestSingleNativeFix(function (c) {
                shadow.getElementById('pin-inp').value = c.latitude.toFixed(6) + ', ' + c.longitude.toFixed(6);
                showToast('已读取真实位置坐标');
              }, function () {
                showToast('定位读取失败，请确认 Safari 已允许定位权限');
              });
            };

            shadow.getElementById('pin-set').onclick = function () {
              var txt = shadow.getElementById('pin-inp').value;
              var nums = txt.match(/[-+]?\d+(?:\.\d+)?/g);
              if (!nums || nums.length < 2) { showToast('请输入有效的纬度与经度'); return; }
              var lat = parseFloat(nums[0]);
              var lon = parseFloat(nums[1]);
              if (Math.abs(lat) > 90 && Math.abs(lon) <= 90) { var tmp = lat; lat = lon; lon = tmp; }
              store.update(function (d) {
                d.staticPin = { lat: lat, lon: lon, coordSystem: cfg.coordSystem };
                return d;
              });
              passthrough.disable();
              geoShim.stopNativeWatchForPassthrough();
              playback.setStaticPin(lat, lon, cfg.coordSystem);
              showToast('已应用静态钉点');
              renderSheetBody();
            };

            var pinClr = shadow.getElementById('pin-clear');
            if (pinClr) {
              pinClr.onclick = function () {
                store.update(function (d) { d.staticPin = null; return d; });
                playback.clearStaticPin();
                renderSheetBody();
              };
            }
          } else if (activeTab === 'filter') {
            var rf = data.runFilter || { enabled: true, excludedIds: [], minKeepPerZone: 2 };
            var exSet = Object.create(null);
            (rf.excludedIds || []).forEach(function (id) { exSet[id] = true; });
            var underMin = NeuRunFilterCatalog.underMinimumZones(rf.excludedIds, 2);

            sheetBody.innerHTML = [
              '<div class="card">',
              '  <label class="row-sw" id="rf-en-row"><span style="font-size:13.5px;font-weight:500">启用 NEU 打卡点位过滤</span><span class="sw ' + (rf.enabled ? 'on' : '') + '"></span></label>',
              '  <label class="row-sw" id="rf-mk-row"><span style="font-size:13.5px;font-weight:500">每区至少保留 2 点保护</span><span class="sw ' + (rf.minKeepPerZone >= 2 ? 'on' : '') + '"></span></label>',
              '  <div class="chip-row" style="margin-top:8px">',
              '    <span class="badge ' + (tel.activeOnPage ? 'ok' : '') + '">' + (tel.activeOnPage ? '乐跑页面已匹配' : '等待进入乐跑页面') + '</span>',
              '    <span class="badge" id="rf-ex-count">已排除 ' + (rf.excludedIds || []).length + ' 点</span>',
              (tel.cutCount > 0 ? '<span class="badge ok">已拦截 ' + tel.cutCount + ' 次</span>' : ''),
              (tel.blockedCount > 0 ? '<span class="badge err">保护跳过 ' + tel.blockedCount + ' 次</span>' : ''),
              '  </div>',
              '</div>',
              '<div class="warn-box" id="rf-under-warn" style="' + (underMin.length ? '' : 'display:none') + '">' + (underMin.length ? ('以下跑区剩余可用点位不足 2 个：' + underMin.map(function (z) { return z.zoneName; }).join('、') + '。建议每区至少保留 2 点。') : '') + '</div>',
              NeuRunFilterCatalog.zones.map(function (z) {
                var rem = NeuRunFilterCatalog.remainingInZone(z, rf.excludedIds);
                return [
                  '<div class="card">',
                  '  <div class="card-hd"><span class="card-ttl">' + z.zoneName + '</span><span class="badge ' + (rem < 2 ? 'err' : '') + '" data-zone-rem="' + z.zoneId + '">剩 ' + rem + '/' + z.checkpoints.length + '</span></div>',
                  '  <div class="chip-row">' + z.checkpoints.map(function (cp) {
                    var isEx = !!exSet[cp.id];
                    return '<button class="chip ' + (isEx ? 'warn' : '') + '" data-cp="' + cp.id + '" data-lbl="' + cp.positionLabel + '">' + (isEx ? '已排除 · ' : '') + cp.positionLabel + '</button>';
                  }).join('') + '</div>',
                  '</div>'
                ].join('');
              }).join(''),
              '<div class="btn-row">',
              '  <button class="btn out" id="rf-clear">清空已选点位</button>',
              '  <button class="btn tonal" id="rf-reload">刷新当前页面</button>',
              '</div>'
            ].join('');

            function syncFilterInPlace(excludedIds) {
              var set = Object.create(null);
              excludedIds.forEach(function (x) { set[x] = true; });
              var exCountEl = shadow.getElementById('rf-ex-count');
              if (exCountEl) exCountEl.textContent = '已排除 ' + excludedIds.length + ' 点';
              var warnEl = shadow.getElementById('rf-under-warn');
              var uList = NeuRunFilterCatalog.underMinimumZones(excludedIds, 2);
              if (warnEl) {
                if (uList.length) {
                  warnEl.style.display = '';
                  warnEl.textContent = '以下跑区剩余可用点位不足 2 个：' + uList.map(function (z) { return z.zoneName; }).join('、') + '。建议每区至少保留 2 点。';
                } else {
                  warnEl.style.display = 'none';
                }
              }
              NeuRunFilterCatalog.zones.forEach(function (z) {
                var rem = NeuRunFilterCatalog.remainingInZone(z, excludedIds);
                var badge = sheetBody.querySelector('[data-zone-rem="' + z.zoneId + '"]');
                if (badge) {
                  badge.textContent = '剩 ' + rem + '/' + z.checkpoints.length;
                  badge.className = 'badge' + (rem < 2 ? ' err' : '');
                }
              });
              Array.prototype.forEach.call(sheetBody.querySelectorAll('button[data-cp]'), function (btn) {
                var id = parseInt(btn.getAttribute('data-cp'), 10);
                var isEx = !!set[id];
                btn.classList.toggle('warn', isEx);
                btn.textContent = (isEx ? '已排除 · ' : '') + (btn.getAttribute('data-lbl') || '');
              });
            }

            shadow.getElementById('rf-en-row').onclick = function (e) {
              var sw = e.currentTarget.querySelector('.sw');
              var next = !store.get().runFilter.enabled;
              if (sw) sw.classList.toggle('on', next);
              store.updateMeta(function (d) { d.runFilter.enabled = next; return d; });
            };
            shadow.getElementById('rf-mk-row').onclick = function (e) {
              var sw = e.currentTarget.querySelector('.sw');
              var next = store.get().runFilter.minKeepPerZone >= 2 ? 0 : 2;
              if (sw) sw.classList.toggle('on', next >= 2);
              store.updateMeta(function (d) { d.runFilter.minKeepPerZone = next; return d; });
            };
            Array.prototype.forEach.call(sheetBody.querySelectorAll('button[data-cp]'), function (btn) {
              btn.onclick = function () {
                var id = parseInt(btn.getAttribute('data-cp'), 10);
                var nextIds = [];
                store.updateMeta(function (d) {
                  var arr = d.runFilter.excludedIds || [];
                  var idx = arr.indexOf(id);
                  if (idx >= 0) arr.splice(idx, 1);
                  else arr.push(id);
                  d.runFilter.excludedIds = NeuRunFilterCatalog.sanitizeIds(arr);
                  nextIds = d.runFilter.excludedIds;
                  return d;
                });
                syncFilterInPlace(nextIds);
              };
            });
            shadow.getElementById('rf-clear').onclick = function () {
              store.updateMeta(function (d) { d.runFilter.excludedIds = []; return d; });
              syncFilterInPlace([]);
            };
            shadow.getElementById('rf-reload').onclick = function () {
              window.location.reload();
            };
          } else if (activeTab === 'settings') {
            sheetBody.innerHTML = [
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">iOS Safari 快捷入口</span></div>',
              '  <div class="btn-row">',
              '    <a class="btn tonal" href="' + NEU_PORTAL_URL + '" style="text-decoration:none">打开智慧东大</a>',
              '    <button class="btn out" id="set-reset-hud">重置悬浮岛位置</button>',
              '  </div>',
              '</div>',
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">传感器与防检测仿真</span></div>',
              '  <label class="row-sw" id="set-sen-row"><span style="font-size:13.5px;font-weight:500">合成步态与方向传感器事件</span><span class="sw ' + (cfg.sensorSynthesis !== false ? 'on' : '') + '"></span></label>',
              '  <div style="margin-top:8px"><span class="sub" id="set-fluc-lbl">速度微波动（当前 ±' + Math.round((cfg.speedFluctuation || 0) * 100) + '%）</span>',
              '  <input type="range" id="set-fluc" min="0" max="0.25" step="0.01" value="' + (cfg.speedFluctuation || 0.08) + '" /></div>',
              '  <div><span class="sub" id="set-jit-lbl">GPS 微扰动（当前 ' + Number(cfg.jitterMeters || 0).toFixed(1) + ' m）</span>',
              '  <input type="range" id="set-jit" min="0" max="5.0" step="0.2" value="' + (cfg.jitterMeters || 1.2) + '" /></div>',
              '</div>',
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">iPhone Safari 使用提示</span></div>',
              '  <div class="sub">1. Safari 切到后台或锁屏后会挂起脚本计时器，运行期间请保持 Safari 在前台亮屏并开启「Safari 前台保持亮屏」开关（Wake Lock 状态：' + (wakeLock.isSupported() ? (wakeLock.isActive() ? '已激活' : '就绪') : '需 iOS 16.4+') + '）。<br/>2. 已适配 iOS/macOS Safari（Userscripts / Stay / Tampermonkey），路线与配置跨域名自动同步。</div>',
              '</div>',
              '<div class="card">',
              '  <div class="card-hd"><span class="card-ttl">地图与运行诊断</span></div>',
              '  <div class="sub mono" id="set-diag" style="white-space:pre-wrap;word-break:break-word"></div>',
              '</div>'
            ].join('');

            var diagEl = shadow.getElementById('set-diag');
            if (diagEl) {
              var hasAmap = false;
              var canvasCount = 0;
              try { hasAmap = !!(PAGE_WIN && PAGE_WIN.AMap) || (typeof window !== 'undefined' && !!window.AMap); } catch (e) {}
              try {
                if (typeof document !== 'undefined' && document.querySelectorAll) {
                  canvasCount = document.querySelectorAll('canvas').length;
                }
              } catch (e) {}
              var diagLine = 'AMap=' + (hasAmap ? '已加载' : '未加载') + ' · Canvas=' + canvasCount + ' · 错误=' + runtimeErrors.length;
              if (runtimeErrors.length) diagLine += '\n' + runtimeErrors.join(' | ');
              diagEl.textContent = diagLine;
            }

            shadow.getElementById('set-sen-row').onclick = function (e) {
              var sw = e.currentTarget.querySelector('.sw');
              var next = !(store.get().config.sensorSynthesis !== false);
              if (sw) sw.classList.toggle('on', next);
              store.updateMeta(function (d) { d.config.sensorSynthesis = next; return d; });
            };
            shadow.getElementById('set-fluc').oninput = function (e) {
              var v = parseFloat(e.target.value);
              var lbl = shadow.getElementById('set-fluc-lbl');
              if (lbl) lbl.textContent = '速度微波动（当前 ±' + Math.round(v * 100) + '%）';
              store.updateMeta(function (d) { d.config.speedFluctuation = v; return d; }, { debounceMs: 220 });
            };
            shadow.getElementById('set-jit').oninput = function (e) {
              var v = parseFloat(e.target.value);
              var lbl = shadow.getElementById('set-jit-lbl');
              if (lbl) lbl.textContent = 'GPS 微扰动（当前 ' + v.toFixed(1) + ' m）';
              store.updateMeta(function (d) { d.config.jitterMeters = v; return d; }, { debounceMs: 220 });
            };
            shadow.getElementById('set-reset-hud').onclick = function () {
              hudWrap.style.transform = '';
              hudWrap.style.left = 'auto';
              hudWrap.style.top = 'auto';
              hudWrap.style.right = '14px';
              hudWrap.style.bottom = 'calc(78px + env(safe-area-inset-bottom,0px))';
              store.updateMeta(function (d) { d.hudPos = { x: null, y: null, minimized: false }; return d; });
              showToast('已重置悬浮岛位置');
            };
          }
        }

        uiHooks.onTick = function (eff, snap, ptState, tel) {
          renderPill(eff, snap, ptState, tel);
          if (isExpanded && activeTab === 'control') {
            var coordsEl = shadow.getElementById('ctrl-coords');
            if (coordsEl) {
              coordsEl.textContent = eff.active
                ? (Number(eff.latitude).toFixed(6) + ', ' + Number(eff.longitude).toFixed(6) + ' · ' + Number(eff.speed).toFixed(1) + ' m/s')
                : '当前未激活定位输出，请在「路线」导入或选点';
            }
            var seekEl = shadow.getElementById('ctrl-seek');
            if (seekEl && document.activeElement !== seekEl) {
              seekEl.value = Math.round(snap.progress * 1000);
            }
            var realAlertEl = shadow.getElementById('ctrl-real-alert');
            if (realAlertEl && ptState && ptState.isUsingRealLocation) {
              realAlertEl.textContent = realAlertText(ptState);
            }
            var bridgeEl = shadow.getElementById('ctrl-bridge-badge');
            if (bridgeEl) {
              dispatchBridge('ping', {});
              var bl = bridgeLabelText();
              bridgeEl.textContent = bl.text;
              bridgeEl.className = 'badge ' + (bl.ok ? 'ok' : '');
            }
          }
        };

        renderPill(computeEffectiveLocation(), playback.getSnapshot(), passthrough.getState());
      };

      if (typeof document !== 'undefined') {
        if (document.body) {
          mountUi();
        } else {
          document.addEventListener('DOMContentLoaded', mountUi, { once: true });
        }
      }
    }
  }

  // ==================== 12. CommonJS Exports for Automated Testing ====================
  if (IS_NODE) {
    module.exports = {
      CoordTransform: CoordTransform,
      GeoMath: GeoMath,
      RouteSerializer: RouteSerializer,
      PlaybackEngine: PlaybackEngine,
      RealLocationPassthrough: RealLocationPassthrough,
      NeuRunFilterCatalog: NeuRunFilterCatalog,
      createRunFilterEngine: createRunFilterEngine,
      createGeoShim: createGeoShim,
      installMainWorldCore: installMainWorldCore
    };
  }
})(typeof globalThis !== 'undefined' ? globalThis : this);
