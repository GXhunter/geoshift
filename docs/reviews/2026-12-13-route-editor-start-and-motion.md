# 路线编辑：自动起点、拖动让位与一键开始

- 日期：2026-12-13
- 代码版本：`b687d1c` 之后的工作区改动
- 范围：收藏位置设为路线终点、路线节点拖动、路线编辑底部操作
- 验证方式：源码检查、Kotlin 编译、JVM 单元测试（重跑）、Release 构建、签名与清单校验

## 问题与目标

1. 未设置模拟位置时，从收藏位置创建路线会被「请先设置模拟位置」挡住。
2. 节点长按拖动时只有被拖行在动，其他节点不让位，缺少插入反馈。
3. 路线编辑只能保存，之后还要离开编辑去开始模拟；保存按钮带勾选图标，底部按钮宽度也不均。

## 实现

- **自动真实起点**：`GeoshiftApp` 的收藏回调在 `runtime.positionSet == false` 时调用 `deviceLocation()`（GPS / 融合 / 网络，最多约 15 秒），成功后 `setLocation(real)` 只设置模拟点、不启动模拟，再用该点作为路线起点；获取失败由 `vm.run` 显示原始错误。真实位置与收藏点不足 1 米时提示，不进入空路线。
- **拖动让位动画**：`RouteEditorCard` 拖动状态拆成 `dragFrom` / `dragTo` / `dragOffset`。拖动时实时计算目标 index；非拖动行根据 `dragFrom`、`dragTo` 和行高计算 `±step` 位移，用 `animateFloatAsState` + `spring` 让位，松手后 `snap` 归零并提交一次重排。拖动行仍按手指偏移并限制在首尾槽位内。
- **一键开始**：`RouteEditorCard` 底部在「保存路线」右侧新增同高同风格的「开始」按钮；保存按钮去掉勾选图标，两个按钮各占一半宽度。撤销/清空改为图标按钮，保证 360dp 窄屏下保存/开始文字不被裁切。`MapScreen` 的 `onStart` 先校验两点、道路规划状态，再自动命名并保存/更新路线，随后在同一个 IO 操作里 `startRoute(id)`，成功后退出编辑并留在地图。
- **自动命名**：新路线使用 `路线 MM-dd HH:mm`；编辑已有路线沿用原名称。沿道路规划中或规划失败时「开始」不可点，提示改「手选」。

## 涉及文件

- `app/src/main/java/app/geoshift/ui/GeoshiftApp.kt`
- `app/src/main/java/app/geoshift/ui/map/MapCards.kt`
- `app/src/main/java/app/geoshift/ui/map/MapScreen.kt`
- `README.md`、`docs/README.md`
- `docs/reviews/2026-12-13-favorite-route-destination.md`、`docs/reviews/2026-12-13-route-node-drag.md`（同步行为变化）

## 验证

环境：aarch64 Android + proot，`ANDROID_HOME=/root/android-sdk`，Gradle 9.8.2（`/opt/gradle-9.8.2/bin/gradle --no-daemon`），build-tools 35.0.0。

1. **单元测试**（`--rerun-tasks` 前先清空 `test-results`，两次模块任务均真实执行）：
   - `:app:testDebugUnitTest`：23 个测试类，165 个用例，0 失败 / 0 错误 / 0 跳过。
   - `:motion:testDebugUnitTest`：1 个测试类，7 个用例，0 失败 / 0 错误 / 0 跳过。
   - 合计 172 个用例全部通过（`BUILD SUCCESSFUL`）。
2. **Release 构建**：`:app:assembleRelease` 通过（含 `minifyReleaseWithR8`、`lintVitalRelease`）。未签名产物 `app/build/outputs/apk/release/app-release-unsigned.apk` 含 `AndroidManifest.xml`、`resources.arsc`、`classes.dex`。
   - `aapt2 dump badging`：`package: name='app.geoshift' versionCode='103' versionName='3.9.1'`，`minSdkVersion:'26'`，`targetSdkVersion:'35'`，`compileSdkVersion='37'`。
3. **签名**：`zipalign -p -f 4` 对齐后用 `apksigner sign`（build-tools 35.0.0，`--ks /root/workspace/signing/geoshift-release.jks`，alias `geoshift`，口令经 `env:PW` 传入）。
4. **校验**：
   - `apksigner verify --verbose --print-certs` → `Verifies`；v2 true、v3 true（v1/v3.1/v4 未启用，v4 `.idsig` 单独提供并以 `--v4-signature-file` 校验通过）。
   - 签名者 `CN=Geoshift Mod, OU=Personal, O=Geoshift, L=Beijing, ST=Beijing, C=CN`，RSA 4096，证书 SHA-256 `a7452dd5e307967149266c81ec706be07104618901c35fa24e27edcc721183ef`。
   - `zipalign -c -p 4` 通过；签名后 `aapt2 dump badging` 仍为 `app.geoshift` / `103` / `3.9.1` / minSdk 26 / targetSdk 35。

## 产物

- 路径：`/root/workspace/releases/Geoshift-3.9.1-route-editor-start.apk`
- 大小：29,951,098 字节（28.6 MiB）
- SHA-256：`ceb96b3ffa2bf13d38897b6291b4ce50291cfd4985f3ad676495ba4b062a86a6`
- 同名 `.idsig`（v4 签名文件，238.6 KiB）随 APK 一同生成，仅用于增量安装；普通安装只依赖 APK 内的 v2/v3 签名。
- `releases/` 位于仓库工作区之外（`/root/workspace/releases`），是本机发布产物目录，**不入库**；仓库 `.gitignore` 已忽略 `*.apk` 与 `*.idsig`，本次改动未提交 git。

## 遗留风险

- 获取真实位置最多等待约 15 秒，室内可能较慢；模拟正在运行时 `deviceLocation()` 会拒绝，需要先停止模拟。等待期间用户另设位置或离开收藏页时，回调会按最新状态/当前 Tab 放弃，不会强行覆盖或切页。
- 拖动让位动画只做视觉偏移，不自动滚动列表；节点很多时仍需分多次拖动。松手时被拖行最多瞬跳半行落到目标槽位，属于列表拖动常规表现。
- 「开始」会先保存路线再启动；若保存成功但 `startRoute` 失败，会提示「路线已保存，但开始模拟失败」，编辑卡不退出。
- 底部四个按钮中撤销/清空改为图标按钮以给保存/开始留宽度；若后续要恢复文字，需要重新评估 360dp 布局。
- 未在真机验证自动真实定位、拖动动画和一键开始的视觉效果。
