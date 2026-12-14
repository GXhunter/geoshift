# 路线节点长按拖动排序

- 日期：2026-12-13
- 代码版本：`cddee65` 之后的本地改动
- 范围：地图路线编辑卡片的节点列表
- 验证方式：源码检查、Kotlin 编译、JVM 单元测试、Release 构建、APK 签名与 manifest 校验

## 问题与目标

路线编辑展开「节点」后，只能通过删除再重新添加来调整经过顺序，途经点较多时操作成本高。本次在节点列表中加入长按拖动排序：按住任一节点的标签/坐标区域上下拖动，松开后按目标位置重排节点；坐标本身不变。

## 实现

- `RouteEditorCard`：
  - 节点列表顶部增加「长按点位拖动排序」提示，每个节点行增加拖动把手图标。
  - 长按标签/坐标区域后进入拖动，行随手指上下偏移并抬高显示；拖动位移限制在首尾槽位内，行不会拖出列表消失；拖动距离超过约半行高度时，松开后把该节点移动到对应位置。拖动过程中目标位置实时变化，其他节点用弹簧动画向上/向下让位，松手后落到新顺序。
  - 拖动只绑定在标签/坐标区域，右侧「+ 插入中点」「× 删除」按钮保持原有点击行为，不会误触发拖动。手势链将 `clickable` 放在拖动 `pointerInput` 外层，拖动消费后不会再触发行点按定位。
  - 节点列表使用「坐标 + 重复出现序号」的稳定 key，重复坐标不会碰撞；拖动把手图标仅作装饰，节点行提供「上移 / 下移」无障碍自定义动作。
- `MapScreen`：新增 `onMoveNode`，重排前调用 `pushUndo()` 记录一次撤销快照，然后从草稿中取出节点并插入目标位置。起点/终点标签、路线长度由列表顺序自动更新；沿道路模式会因 `waypoints` 变化重新规划。
- 拖动结束只提交一次顺序变更，避免拖动过程中反复写状态和撤销栈；让位动画只改视觉偏移，不提前改 `draft`。

## 涉及文件

- `app/src/main/java/app/geoshift/ui/map/MapCards.kt`
- `app/src/main/java/app/geoshift/ui/map/MapScreen.kt`
- `README.md`

## 验证

构建环境：aarch64 Android + proot，`ANDROID_HOME=/root/android-sdk`，Gradle 9.8.2（`/opt/gradle-9.8.2/bin/gradle --no-daemon`），build-tools 35.0.0。

### 单元测试

```
/opt/gradle-9.8.2/bin/gradle --no-daemon :app:testDebugUnitTest :motion:testDebugUnitTest --rerun
BUILD SUCCESSFUL in 23s
```

统计自 `build/test-results/testDebugUnitTest/*.xml`：

| 模块 | XML 数 | 用例 | 失败 | 错误 | 跳过 |
| --- | --- | --- | --- | --- | --- |
| app | 23 | 165 | 0 | 0 | 0 |
| motion | 1 | 7 | 0 | 0 | 0 |

### Release 构建

```
/opt/gradle-9.8.2/bin/gradle --no-daemon :app:assembleRelease
BUILD SUCCESSFUL in 3m 23s（48 tasks）
```

产物 `app/build/outputs/apk/release/app-release-unsigned.apk`（29,908,615 B）条目核验：含 `AndroidManifest.xml`、`resources.arsc`、`classes.dex`。

`aapt2 dump badging`：`package='app.geoshift' versionCode='103' versionName='3.9.1'`，`minSdkVersion='26'`，`targetSdkVersion='35'`，`compileSdkVersion='37'`。

构建期只有高德 SDK（`3dmap-location-search`）R8 资源收缩 `R$…is final` 告警，沿用既有状态，不阻塞构建。

### 签名与校验

1. `build-tools/35.0.0/zipalign -p -f 4`，`zipalign -c -p 4` 复核通过（`Verification successful`）。
2. `build-tools/35.0.0/apksigner sign`，keystore `signing/geoshift-release.jks`，alias `geoshift`，`--min-sdk-version 26`，关闭 v4 签名。
3. `apksigner verify --verbose --print-certs` → `Verifies`；v2 `true`、v3 `true`、v1 `false`、v4 `false`；1 个签名者。
4. 签名后 `aapt2 dump badging` 仍为 `app.geoshift` / `103` / `3.9.1`。

### APK

- 路径：`/root/workspace/releases/Geoshift-3.9.1-route-node-drag.apk`
- 大小：29,947,002 B（`ls -lh` 显示 28.6M）
- SHA-256：`a341c9c28a3b383491cc7ddadd2f4235d1e55c8266827b1704e2640262bb60df`
- 签名证书 DN：`CN=Geoshift Mod, OU=Personal, O=Geoshift, L=Beijing, ST=Beijing, C=CN`（RSA 4096）
- 证书 SHA-256：`a7452dd5e307967149266c81ec706be07104618901c35fa24e27edcc721183ef`

`/root/workspace/releases/` 为本地构建产物目录，不入库；仓库里只保留本文档记录。

## 遗留风险

- 节点列表最高 176dp，拖动到列表可视范围外时不会自动滚动；节点很多时需要分多次拖动，或先滚动列表再拖。拖动行本身被限制在首尾槽位内，不会拖出列表消失。
- 拖动只在展开的「节点」列表内生效；地图上的节点标记仍用于点按定位，不承担排序手势。拖动结束不会触发行点按定位。
- 一次拖动只记录一条撤销快照；撤销后恢复拖动前的节点顺序，不保留拖动过程中的中间位置。
- 未在真机验证长按手势与列表滚动的组合；首次使用建议在 3–5 个节点的路线上试拖。
