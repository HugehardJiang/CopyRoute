package com.copyroute.app.browser

import com.copyroute.app.model.CoordinateSystem

/**
 * Generates the built-in local HTML diagnostic page served at `copyroute://diagnostics`.
 * Styled with BUUGOO M3 tokens (`#FAF9F5` canvas, `#F2F0E8` tonal cards, `#DBE8D0` primary container,
 * `#141413` ink, `#5B7A4A` olive accent) with zero emojis or exclamation marks.
 */
object BrowserTestPage {

    fun buildHtml(coordSystem: CoordinateSystem = CoordinateSystem.WGS84): String {
        return """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0" />
  <title>CopyRoute 浏览器自检</title>
  <style>
    :root {
      --canvas: #FAF9F5;
      --surface-container-lowest: #FFFFFF;
      --card: #F2F0E8;
      --surface-container: #EBE8DE;
      --surface-container-high: #E3E0D4;
      --primary-container: #DBE8D0;
      --on-primary-container: #1A3012;
      --ink: #141413;
      --secondary: #5E5D59;
      --muted: #87867F;
      --divider: rgba(20, 20, 19, 0.08);
      --outline-variant: rgba(20, 20, 19, 0.14);
      --accent: #5B7A4A;
      --danger: #B53333;
      --danger-tint: rgba(181, 51, 51, 0.09);
    }
    * { box-sizing: border-box; }
    body {
      margin: 0;
      padding: 16px;
      background: var(--canvas);
      color: var(--ink);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "PingFang SC", sans-serif;
      line-height: 1.5;
    }
    .eyebrow {
      font-size: 11px;
      font-weight: 600;
      letter-spacing: 1.4px;
      color: var(--muted);
      text-transform: uppercase;
      margin-bottom: 4px;
    }
    h1 {
      font-size: 20px;
      font-weight: 500;
      letter-spacing: -0.02em;
      margin: 0 0 6px 0;
      color: var(--ink);
    }
    .subtitle {
      font-size: 13px;
      color: var(--secondary);
      margin: 0 0 16px 0;
    }
    .card {
      background: var(--card);
      border: 0;
      border-radius: 20px;
      padding: 16px;
      margin-bottom: 12px;
    }
    .card-header {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 10px;
    }
    .card-title {
      font-size: 15px;
      font-weight: 500;
      letter-spacing: -0.015em;
      color: var(--ink);
    }
    .pill {
      display: inline-block;
      padding: 3px 10px;
      border-radius: 999px;
      font-size: 11px;
      font-weight: 500;
      background: var(--surface-container);
      color: var(--secondary);
    }
    .pill.ok {
      background: var(--primary-container);
      color: var(--on-primary-container);
    }
    .pill.err {
      background: var(--danger-tint);
      color: var(--danger);
    }
    .mono {
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 12px;
      color: var(--ink);
      background: var(--surface-container-lowest);
      border: 1px solid var(--outline-variant);
      border-radius: 12px;
      padding: 10px 12px;
      white-space: pre-wrap;
      word-break: break-all;
    }
    .actions {
      display: flex;
      gap: 8px;
      margin-top: 10px;
      flex-wrap: wrap;
    }
    button {
      border: none;
      border-radius: 999px;
      padding: 8px 16px;
      font-size: 13px;
      font-weight: 500;
      cursor: pointer;
    }
    .btn-primary {
      background: var(--ink);
      color: var(--canvas);
    }
    .btn-secondary {
      background: var(--primary-container);
      color: var(--on-primary-container);
      border: 0;
    }
    .quick-links {
      display: flex;
      flex-direction: column;
      gap: 8px;
    }
    .quick-link {
      display: flex;
      justify-content: space-between;
      align-items: center;
      padding: 10px 12px;
      background: var(--surface-container-lowest);
      border: 1px solid var(--divider);
      border-radius: 12px;
      text-decoration: none;
      color: var(--ink);
    }
    .quick-link-name {
      font-size: 14px;
      font-weight: 500;
      color: var(--ink);
    }
    .quick-link-url {
      font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
      font-size: 12px;
      color: var(--accent);
    }
    iframe {
      width: 100%;
      height: 76px;
      border: 1px solid var(--outline-variant);
      border-radius: 12px;
      background: var(--surface-container-lowest);
      margin-top: 8px;
    }
  </style>
</head>
<body>
  <div class="eyebrow">BROWSER DIAGNOSTICS</div>
  <h1>CopyRoute 内置浏览器自检</h1>
  <p class="subtitle">当前站点输出坐标系：${coordSystem.name}。以下检测均在本机离线运行，用于确认网页端定位、权限、传感器与同源框架隔离状态。</p>

  <div class="card">
    <div class="card-header">
      <div class="card-title">快捷测试站点</div>
      <span class="pill">地图验证</span>
    </div>
    <div class="quick-links">
      <a class="quick-link" href="https://pass.neu.edu.cn/">
        <span class="quick-link-name">智慧东大</span>
        <span class="quick-link-url">pass.neu.edu.cn</span>
      </a>
      <a class="quick-link" href="https://m.amap.com">
        <span class="quick-link-name">高德地图</span>
        <span class="quick-link-url">m.amap.com</span>
      </a>
      <a class="quick-link" href="https://map.baidu.com">
        <span class="quick-link-name">百度地图</span>
        <span class="quick-link-url">map.baidu.com</span>
      </a>
      <a class="quick-link" href="https://www.openstreetmap.org">
        <span class="quick-link-name">OpenStreetMap</span>
        <span class="quick-link-url">openstreetmap.org</span>
      </a>
    </div>
  </div>

  <div class="card">
    <div class="card-header">
      <div class="card-title">单次定位 (getCurrentPosition)</div>
      <span id="once-status" class="pill">检测中</span>
    </div>
    <div id="once-out" class="mono">等待返回...</div>
    <div class="actions">
      <button class="btn-primary" onclick="runOnce()">重新获取</button>
    </div>
  </div>

  <div class="card">
    <div class="card-header">
      <div class="card-title">连续定位监听 (watchPosition)</div>
      <span id="watch-status" class="pill">待启动</span>
    </div>
    <div id="watch-out" class="mono">尚未收到推送</div>
    <div class="actions">
      <button class="btn-primary" onclick="startWatch()">开启监听</button>
      <button class="btn-secondary" onclick="stopWatch()">停止监听</button>
    </div>
  </div>

  <div class="card">
    <div class="card-header">
      <div class="card-title">定位权限状态 (permissions.query)</div>
      <span id="perm-status" class="pill">检测中</span>
    </div>
    <div id="perm-out" class="mono">等待查询...</div>
  </div>

  <div class="card">
    <div class="card-header">
      <div class="card-title">运动与方向传感器 (DeviceMotion / Orientation)</div>
      <span id="sensor-status" class="pill">监听中</span>
    </div>
    <div id="sensor-out" class="mono">等待合成传感器帧...</div>
  </div>

  <div class="card">
    <div class="card-header">
      <div class="card-title">同源 Iframe 定位隔离验证</div>
      <span id="iframe-status" class="pill">检测中</span>
    </div>
    <div id="iframe-out" class="mono">等待子框架上报...</div>
    <iframe id="diag-frame" title="同源子框架检测"></iframe>
  </div>

  <div class="card">
    <div class="card-header">
      <div class="card-title">浏览器环境指纹 (UA / WebDriver)</div>
      <span id="env-status" class="pill">检测中</span>
    </div>
    <div id="env-out" class="mono">检查中...</div>
  </div>

  <script>
    var watchId = null;
    var watchCount = 0;
    var onceResolved = false;
    var motionCount = 0;
    var orientCount = 0;
    var lastMotion = null;
    var lastOrient = null;

    function setPill(id, text, kind) {
      var el = document.getElementById(id);
      if (!el) return;
      el.textContent = text;
      el.className = 'pill' + (kind ? ' ' + kind : '');
    }

    function fmtNum(v, digits) {
      return typeof v === 'number' && !isNaN(v) ? v.toFixed(digits) : 'null';
    }

    function formatCoords(pos) {
      var c = pos.coords;
      return [
        'lat:      ' + fmtNum(c.latitude, 6),
        'lon:      ' + fmtNum(c.longitude, 6),
        'accuracy: ' + fmtNum(c.accuracy, 2) + ' m',
        'altitude: ' + fmtNum(c.altitude, 2) + ' m',
        'speed:    ' + fmtNum(c.speed, 2) + ' m/s',
        'heading:  ' + fmtNum(c.heading, 1) + ' deg',
        'time:     ' + new Date(pos.timestamp).toISOString()
      ].join('\n');
    }

    function runOnce() {
      setPill('once-status', '请求中', '');
      if (!navigator.geolocation) {
        setPill('once-status', '不支持', 'err');
        document.getElementById('once-out').textContent = 'navigator.geolocation 不可用';
        return;
      }
      navigator.geolocation.getCurrentPosition(
        function(pos) {
          onceResolved = true;
          setPill('once-status', '已注入', 'ok');
          document.getElementById('once-out').textContent = formatCoords(pos);
        },
        function(err) {
          onceResolved = false;
          setPill('once-status', '未激活 (已阻断真实定位)', 'err');
          document.getElementById('once-out').textContent =
            'code: ' + err.code + '\nmessage: ' + err.message + '\n说明：当前未激活虚拟位置，已严格拒绝回退到真实 GPS。';
        },
        { enableHighAccuracy: true, timeout: 5000, maximumAge: 0 }
      );
    }

    function startWatch() {
      stopWatch();
      watchCount = 0;
      setPill('watch-status', '监听中', '');
      watchId = navigator.geolocation.watchPosition(
        function(pos) {
          watchCount += 1;
          setPill('watch-status', '实时推送 #' + watchCount, 'ok');
          document.getElementById('watch-out').textContent =
            'ticks: ' + watchCount + '\n' + formatCoords(pos);
          if (!onceResolved) {
            onceResolved = true;
            setPill('once-status', '已注入', 'ok');
            document.getElementById('once-out').textContent = formatCoords(pos);
          }
        },
        function(err) {
          setPill('watch-status', '等待激活', 'err');
          document.getElementById('watch-out').textContent =
            'code: ' + err.code + '\nmessage: ' + err.message;
        },
        { enableHighAccuracy: true }
      );
    }

    function stopWatch() {
      if (watchId !== null) {
        navigator.geolocation.clearWatch(watchId);
        watchId = null;
        setPill('watch-status', '已停止', '');
      }
    }

    function checkPermission() {
      if (!navigator.permissions || !navigator.permissions.query) {
        setPill('perm-status', '接口缺失', 'err');
        document.getElementById('perm-out').textContent = 'navigator.permissions.query 不可用';
        return;
      }
      navigator.permissions.query({ name: 'geolocation' }).then(function(res) {
        setPill('perm-status', res.state, res.state === 'granted' ? 'ok' : 'err');
        document.getElementById('perm-out').textContent =
          'name: geolocation\nstate: ' + res.state;
      }).catch(function(e) {
        setPill('perm-status', '异常', 'err');
        document.getElementById('perm-out').textContent = String(e);
      });
    }

    function renderSensors() {
      var lines = [];
      if (lastMotion) {
        var g = lastMotion.accelerationIncludingGravity || {};
        var r = lastMotion.rotationRate || {};
        lines.push('DeviceMotion (#' + motionCount + '):');
        lines.push('  accelG: (' + fmtNum(g.x, 3) + ', ' + fmtNum(g.y, 3) + ', ' + fmtNum(g.z, 3) + ')');
        lines.push('  rotDeg: (' + fmtNum(r.alpha, 2) + ', ' + fmtNum(r.beta, 2) + ', ' + fmtNum(r.gamma, 2) + ')');
      } else {
        lines.push('DeviceMotion: 暂无数据');
      }
      if (lastOrient) {
        lines.push('DeviceOrientation (#' + orientCount + '):');
        lines.push('  alpha: ' + fmtNum(lastOrient.alpha, 2) + '  beta: ' + fmtNum(lastOrient.beta, 2) + '  gamma: ' + fmtNum(lastOrient.gamma, 2));
      } else {
        lines.push('DeviceOrientation: 暂无数据');
      }
      document.getElementById('sensor-out').textContent = lines.join('\n');
    }

    window.addEventListener('devicemotion', function(e) {
      motionCount += 1;
      lastMotion = e;
      setPill('sensor-status', '已接收合成数据', 'ok');
      renderSensors();
    });

    window.addEventListener('deviceorientation', function(e) {
      orientCount += 1;
      lastOrient = e;
      setPill('sensor-status', '已接收合成数据', 'ok');
      renderSensors();
    });

    function checkEnv() {
      var ua = navigator.userAgent || '';
      var hasWv = /;\s*wv\b/i.test(ua) || /\bVersion\/\d/i.test(ua);
      var wd = navigator.webdriver;
      var nativeToStr = String(navigator.geolocation.getCurrentPosition);
      var maskedOk = nativeToStr.indexOf('[native code]') !== -1;
      var ok = !hasWv && wd === false && maskedOk;
      setPill('env-status', ok ? '隐身正常' : '存在特征提示', ok ? 'ok' : 'err');
      document.getElementById('env-out').textContent = [
        'webdriver:       ' + String(wd),
        'wvTokenDetected: ' + String(hasWv),
        'toStringMasked:  ' + String(maskedOk),
        'userAgent:       ' + ua
      ].join('\n');
    }

    function runIframeCheck() {
      var frame = document.getElementById('diag-frame');
      window.addEventListener('message', function(evt) {
        if (!evt.data || evt.data.source !== 'copyroute-diag-frame') return;
        var d = evt.data;
        setPill('iframe-status', d.ok ? '同源已同步' : '未激活/阻断', d.ok ? 'ok' : 'err');
        document.getElementById('iframe-out').textContent = d.summary;
      });
      frame.srcdoc = '<!DOCTYPE html><html><body style="margin:8px;font:12px monospace;color:#141413;background:#FFFFFF;">' +
        '<div id="msg">iframe 检测中...</div>' +
        '<script>' +
        'navigator.geolocation.getCurrentPosition(function(p){' +
        '  var txt = "iframe lat=" + p.coords.latitude.toFixed(6) + ", lon=" + p.coords.longitude.toFixed(6) + ", webdriver=" + navigator.webdriver;' +
        '  document.getElementById("msg").textContent = txt;' +
        '  parent.postMessage({ source: "copyroute-diag-frame", ok: true, summary: txt }, "*");' +
        '}, function(err){' +
        '  var txt = "iframe code=" + err.code + " (" + err.message + "), webdriver=" + navigator.webdriver;' +
        '  document.getElementById("msg").textContent = txt;' +
        '  parent.postMessage({ source: "copyroute-diag-frame", ok: false, summary: txt }, "*");' +
        '});' +
        '<\/script></body></html>';
    }

    runOnce();
    startWatch();
    checkPermission();
    checkEnv();
    runIframeCheck();
  </script>
</body>
</html>
        """.trimIndent()
    }
}
