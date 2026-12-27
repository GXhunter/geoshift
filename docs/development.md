# 构建与验证

需要 JDK 17+、Android SDK（platform 37、build-tools 37.0.0）。构建工具链：Gradle 9.8.2、AGP 9.4.1（内置 Kotlin 2.4.21）、Compose BOM 2026.09.00、libxposed api / service 102、kotlinx-serialization。

本地工作区布局（仓库只是其中的 `source/`）：

```
geoshift/
  source/      本仓库
  releases/    构建产物 Geoshift-<版本>.apk、GeoProbe.apk
  android/     sdk/（Android SDK）、avd/（测试模拟器 portaltest）
  signing/     签名私钥（仅 root 可读，不入库）
```

```
./build-release.sh              # 产出 ../releases/Geoshift-<版本>.apk（仅 64 位 ARM，约 30 MB，其中高德地图 SDK 约 13 MB），用 ../signing 中的私钥签名（可用 PORTAL_KEYS 指定）
EMULATOR=1 ./build-release.sh   # 额外打包 x86_64 原生库，产出 -emulator.apk，仅用于模拟器测试
```

SDK 默认取 `../android/sdk`（可用 ANDROID_HOME 覆盖）。

`./gradlew assembleRelease` 生成同时支持 ARM64 和 x86_64 的未签名 APK。使用 `./gradlew assembleRelease -PsplitApks` 可分别生成两个架构的未签名 APK。默认发布脚本只签名 ARM64 版本。

## 开发记录

检查与优化记录统一存放在 [docs/](README.md)。3.0 的分层与配置通道设计见 [3.0 重写设计](rewrite-3.0.md)。

## 目录

```
app/src/main/java/app/geoshift/
  core/        纯 Kotlin：坐标、噪声、模拟定位点、卫星天空、NMEA、路线回放、摇杆自动锁定（JoystickLock）、配置模型（JVM 可测）
  xposed/      模块入口 Module、Hook DSL、反射登记、配置读取、诊断；system/（system_server）、
               Processes.kt（电话服务 / 蓝牙）
  data/        Store（SQLite 记录库、JSON 设置与 StateFlow）、Geoshift（全部业务操作与校验）、ConsistencyCheck（制式与 Wi-Fi 一致性检查）、
               AutoCapturePolicy（自动采集策略与容量裁剪）、FrameworkBridge、Backup（导入导出，兼容 2.x/3.x）、
               net/（高德官方 SDK、OSM 搜索与地址、道路路线、出口 IP）、DeviceScanner
  service/     SimulationService（模拟时钟 / 测试提供器）、JoystickService（悬浮摇杆 / 方向锁定 / 路线暂停联动）、
               AutoCaptureService（后台环境自动采集）
  map/         MapSource
  ui/          GeoshiftApp（导航与标签栏）、AppViewModel、map/ mock/ history/ settings/ setup/、theme/、components/
app/src/test/  定位、无线信号、存储和界面逻辑单元测试
tests/run-checks.sh   运行单元测试
tests/probe/          探针应用 GeoProbe：以普通应用身份读取全部定位线索，logcat 标签 GEOPROBE
```

单元测试（无需真机或网络）：`bash tests/run-checks.sh`。系统侧效果需在装有 Xposed 框架的设备或模拟器上用 GeoProbe 验证。

Android 静态检查：`./gradlew lintRelease`。请与发布构建串行执行，避免共享编译目录发生冲突。
