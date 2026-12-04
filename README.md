# CopyRoute

原生 Android 路线录制、轨迹编辑与内置浏览器定位沙盒应用（Kotlin + Jetpack Compose + Room + osmdroid + AndroidX WebKit）。全应用零 Google Play Services（GMS）依赖，原生兼容 Android 8.0+ 与鸿蒙卓易通环境。

## 核心特性

- **地图实地录制与手绘编辑**：基于系统原生 `LocationManager` 与 `osmdroid` 地图引擎，支持多图源切换、实地轨迹录制、十字准星 / 点按逐点手绘航点、拖拽微调、闭合环路与静态钉点。
- **路线库与多格式导入导出**：使用 Room 持久化存储路线，支持 GPX、JSON、GeoJSON 文件导入导出，以及纯文本坐标串的一键剪贴板识别导入与复制导出。
- **内置浏览器定位沙盒与防检测**：
  - 自动按站点配置转换并注入 `WGS-84` / `GCJ-02` / `BD-09` 坐标，支持逐点回放、五种循环模式、实时速度调节、速度微扰动与屏幕旋转/加速度传感器数据合成。
  - 支持「临时切回真实位置」：采用双向等速平滑追踪过渡，切回或恢复模拟位置时按当前配置速度持续推进并动态追踪移动目标，配合桥接步长保护与卡死自动兜底，防止网页地图状态卡死。
  - 底部悬浮控制岛支持单容器弹簧形变、拖拽停靠、真实位置红色警示与核心参数快捷调节。
- **原生打卡点位过滤**：参考 [BigRibosomal/NEU_RunFilter](https://github.com/BigRibosomal/NEU_RunFilter) 思路原生重构，以无头脚本钩子与原生管理面板结合的方式，支持按区域过滤抓拍点位、每区最少保留两点防呆保护与实时拦截计数。
- **BUUGOO Material Design 3 视觉语言**：采用暖纸色调表面层级（`#FAF9F5` / `#F2F0E8` / `#EBE8DE` / `#DBE8D0`）、无边框渐隐顶栏、全胶囊控件、20dp 卡片与 28dp 抽屉弹窗，内置屏幕常亮保护与内置浏览器自检诊断页。

## iOS Safari 油猴脚本版（免签名 / 适配 iPhone）

若在 iPhone 上使用 Safari 浏览器访问网页（如智慧东大 / WebVPN），可直接使用单文件油猴脚本 [userscript/CopyRoute.user.js](userscript/CopyRoute.user.js)，免越狱、免 7 天自签续期：

- **一键直链安装 / 更新**：[`CopyRoute.user.js`](https://raw.githubusercontent.com/HugehardJiang/CopyRoute/main/userscript/CopyRoute.user.js)
- **功能同步**：完整移植定位回放引擎（五种循环、速度微波动、微扰动）、`WGS-84` / `GCJ-02` / `BD-09` 自动转换、双向等速切回真实位置、NEU 打卡点位过滤、GPX / JSON / GeoJSON / 纯文本路线导入导出（与安卓端互通）、`Screen Wake Lock` 前台亮屏保护以及隔离样式的 Shadow DOM BUUGOO M3 悬浮面板。
- **iPhone 安装步骤**：
  1. 在 App Store 安装免费扩展 **Userscripts**（或 **Stay** / **Tampermonkey**）。
  2. 打开系统「设置 -> Safari 浏览器 -> 扩展」，启用对应扩展并授予网站访问权限。
  3. 下载或导入上述 `CopyRoute.user.js` 后，在 Safari 打开目标网页即可看到右下角控制岛；可直接粘贴安卓端 CopyRoute 导出的路线文本或 GPX/JSON 文件开始回放。
- **运行注意**：受限于 iOS Safari 后台策略，切到后台或锁屏会暂停脚本计时器，使用期间请保持 Safari 处于前台，并开启控制面板内的「Safari 前台保持亮屏（Wake Lock）」。

## 技术栈

- **语言与框架**：Kotlin 2.x、Jetpack Compose（Material 3）、Coroutines / Flow
- **数据与地图**：Room、Kotlinx Serialization、`osmdroid`
- **构建配置**：`compileSdk = 34`、`targetSdk = 34`、`minSdk = 26`、JDK 17

## 从源码构建

### 环境要求

- JDK 17
- Android SDK（Build-Tools 34.0.0、Platform 34）

### 编译与测试

```bash
# 运行全部 Release 单元测试
./gradlew testReleaseUnitTest

# 构建 Debug APK
./gradlew assembleDebug

# 构建 Release APK（若配置了 keystore.properties 则自动启用 R8 优化与正式签名）
./gradlew assembleRelease
```

Windows PowerShell 环境可通过 `.\gradlew.bat` 执行上述命令。如需自行配置正式签名，可在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略，切勿提交到仓库）：

```properties
storeFile=path/to/your.keystore
storePassword=your_store_password
keyAlias=your_key_alias
keyPassword=your_key_password
```

## 免责声明

本项目仅供个人学习、移动开发调试与定位沙盒研究使用，请严格遵守所在地区法律法规及目标服务的使用规范。使用本软件所产生的任何后果由使用者自行承担。

## 开源协议

基于 [MIT License](LICENSE) 开源。
