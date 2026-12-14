# 收藏位置设为路线模拟终点

- 日期：2026-12-13
- 代码版本：`b0ccbe9` 之后的本地改动
- 范围：`收藏 → 位置`详情菜单、地图路线草稿与自动取景
- 验证方式：源码检查、Kotlin 编译、JVM 单元测试、Release 构建与签名校验

## 问题与目标

收藏的位置只能直接设为模拟位置或在地图上查看，不能快速把「当前模拟位置 → 收藏位置」变成一条可编辑的路线。本次在「位置」记录详情中增加入口：以当前模拟位置为起点、收藏位置为终点新建路线草稿，进入现有路线编辑卡片，并让地图同时显示两个端点。

## 实现

- `HistoryScreen`：新增 `onRouteEndOnMap` 回调，只在「位置」分支的「设为模拟位置并在地图查看」之后显示「设为路线模拟终点并在地图查看」。点击先关闭详情菜单，再把收藏坐标交给上层。环境与路线分支不显示该入口。
- `GeoshiftApp`：保存一次性的 `RouteEndRequest`（起点为点击时的 `runtime.position`，终点为收藏位置），清空旧的路线编辑与环境聚焦请求，然后切到地图标签。地图移动由 `MapScreen` 负责，上层不直接设置相机中心。
- `MapScreen`：新增 `RouteEndRequest` 参数与消费回调；抽出 `beginRouteDraft` 统一开始新的路线编辑，现有「编辑已保存路线」也复用它。
  - 进入草稿前清空 `draft`、`undoStack`、`editingRouteId`、`editingRouteName`、`selected`、`selectedEnvId`、`batch`、`pendingDelete`、`envDetail`、`pendingEnvApply`、`preset`、`query`、`results`、`searching`、`saveDialog`、`routeDialog`、`mapMenu`、`tappedNodeAction`、`searchFocused`，推进 `addressRequest` / `searchGeneration`，清空 `keyHintGeneration` 与 `roadPath` / `roadError` / `roadBusy`，避免上一条路线或上一次搜索的状态残留。
  - 新草稿只放入起点和终点，沿用当前 `settings.roadProfile`；沿道路规划仍由原有的 `LaunchedEffect(waypoints, profile, editing)` 调用 `vm.engine.router` 完成，没有新增路线服务。
  - 边界：`runtime.positionSet` 为 false 时先获取当前真实位置并设为起点，再按真实位置判断距离；获取失败才提示，不进入空路线编辑。两端距离小于 1 米时提示「收藏位置与当前模拟位置/真实位置相同」。
- `core/MapFit`：新增视口感知的纯函数。中心点由 `Geo.interpolate(a, b, 0.5)` 计算，可跨 180° 经线；东西、南北跨度分别在中心纬度、中心经度上用 `Geo.distance` 测量；按 `156543.03392 * cos(centerLat)` 的 zoom 0 米/像素比例，结合可用宽高求两个方向的缩放并取较小值。两点重合返回 18.0，结果限制在 3.0–18.0。
- `MapScreen` 用根地图容器的 `onSizeChanged` 实测尺寸，减去顶部搜索栏实测高度和底部卡片高度（至少按 280dp 预留）得到实际可见带；宽高都以 dp 交给 `MapFit`，不再使用固定 `screenHeightDp - 360` 的魔数，竖屏、横屏和小屏按各自布局计算。

## 涉及文件

- `app/src/main/java/app/geoshift/core/MapFit.kt`（新增）
- `app/src/main/java/app/geoshift/ui/map/MapScreen.kt`
- `app/src/main/java/app/geoshift/ui/history/HistoryScreen.kt`
- `app/src/main/java/app/geoshift/ui/GeoshiftApp.kt`
- `app/src/test/java/app/geoshift/core/MapFitTest.kt`（新增）
- `README.md`
- `docs/README.md`

## 验证

环境：aarch64 Android + proot，`ANDROID_HOME=/root/android-sdk`，使用 `/opt/gradle-9.8.2/bin/gradle`（不使用 wrapper）。

单元测试：

```bash
export ANDROID_HOME=/root/android-sdk
/opt/gradle-9.8.2/bin/gradle --no-daemon :app:testDebugUnitTest :motion:testDebugUnitTest --rerun
```

结果：`BUILD SUCCESSFUL`。按 `build/test-results/testDebugUnitTest` 的 XML 统计，`:app` 共 23 个测试类、165 个测试，0 失败、0 错误、0 跳过；其中 `MapFitTest` 8 个，覆盖两点重合、水平/垂直两点、视口变小、远近缩放夹取、跨日期变更线、高纬度 Mercator 拉伸与 padding。`:motion` 1 个测试类 `CadenceModelTest`、7 个测试，全部通过。

Release 构建：

```bash
/opt/gradle-9.8.2/bin/gradle --no-daemon assembleRelease
```

结果：`BUILD SUCCESSFUL`，产物 `app/build/outputs/apk/release/app-release-unsigned.apk`（29,903,607 字节）。构建过程中仅有 AMap aar 的 R8 资源压缩告警（`Running optimized resource shrinking with final R class ids is not supported…`），来源于第三方 SDK 的 `R` 字段，属既有告警，不影响打包；`lintVitalRelease` 通过。

产物校验：

- `python zipfile` 确认包含 `AndroidManifest.xml`、`resources.arsc`、`classes.dex`（单 dex，共 330 个条目）。
- `aapt2 dump badging`（build-tools 35.0.0）：`package: name='app.geoshift' versionCode='103' versionName='3.9.1'`，`minSdkVersion='26'`，`targetSdkVersion='35'`，`compileSdkVersion='37'`。

签名（build-tools 35.0.0，避免使用本机无法执行的 x86 版 37.0.0 工具）：

```bash
TMP=$(mktemp -d)
cp app/build/outputs/apk/release/app-release-unsigned.apk "$TMP/u.apk"
/root/android-sdk/build-tools/35.0.0/zipalign -p -f 4 "$TMP/u.apk" "$TMP/a.apk"
export PW=$(cat /root/workspace/signing/password.txt)
/root/android-sdk/build-tools/35.0.0/apksigner sign \
  --ks /root/workspace/signing/geoshift-release.jks --ks-key-alias geoshift \
  --ks-pass env:PW --key-pass env:PW \
  --out /root/workspace/releases/Geoshift-3.9.1-route-destination.apk "$TMP/a.apk"
```

- 签名产物：`/root/workspace/releases/Geoshift-3.9.1-route-destination.apk`
- 大小：29,942,906 字节（`ls -lh` 显示 28.6M）
- SHA-256：`da12c433ae64931e1692a15596fced329c21eef903cca7f2783809b029119609`
- `zipalign -c -p -v 4` → `Verification successful`
- `apksigner verify --verbose --print-certs` → `Verifies`；v2/v3 方案为 `true`，v1（JAR）为 `false`（minSdk 26 可接受）；签名证书 `CN=Geoshift Mod, OU=Personal, O=Geoshift, L=Beijing, ST=Beijing, C=CN`，RSA 4096 位，证书 SHA-256 `a7452dd5e307967149266c81ec706be07104618901c35fa24e27edcc721183ef`
- 对签名后的 APK 再次执行 `aapt2 dump badging`：`app.geoshift` / `103` / `3.9.1`，与未签名产物一致

包名、`versionCode` 103、`versionName` 3.9.1 与签名配置均未改动。

## 遗留风险

- 签名的 Release APK 未在真机/模拟器上安装验证；释放包的 R8 缩简与资源压缩可能暴露仅在 Debug 下未触发的问题，建议首次安装后过一遍「收藏 → 设为路线模拟终点」主路径。
- 尚未在真机或模拟器上做视觉验收；地图可见区域按根容器实测尺寸减去顶部栏实测高度和底部卡片（至少 280dp）估算，小屏、横屏或系统手势区域较大时，自动取景的实际留白仍可能有差异。
- 道路规划仍依赖现有路线服务与网络；规划失败时保持原有「道路规划失败，可改用手选」的处理，不会退回自建服务。
- 收藏位置与模拟位置距离在 1 米附近时，是否进入编辑取决于点击时的实际距离，可能与用户肉眼判断略有出入。
