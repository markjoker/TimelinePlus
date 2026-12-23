# Timeline Plus

**中文** | [English](README.en.md)

一个 LSPosed / Vector 模块（libxposed API 101），让 Google 地图时间轴在受地区限制的环境里也能开启和正常记录：

- **开启时间轴**：在 Google Play 服务、Google 服务框架和 Google 地图里把运营商报告为美国，GMS 才允许开启位置记录和时间轴。
- **修正地图偏移**：在中国大陆把地图里的定位和时间轴地点转换成国内底图使用的 GCJ-02 坐标，港澳台不转换。
- **显示时间轴入口**（可选）：服务器隐藏「您的时间轴」入口时，强制在地图头像菜单里显示。
- **GPS 打点和轨迹记录**（可选）：模块应用自己在前台服务里分轮请求 GPS，记录移动轨迹；时间轴也会收到这些卫星定位，路线记录更完整，效果相当于后台常开 GPSLogger。这部分不依赖 Xposed。

## 免责声明

伪装运营商信息很可能违反 Google 服务条款，账号可能因此有风险。本项目仅供个人学习使用，**不提供任何担保**，风险自负。

## 安装

1. 从 [Releases](../../releases) 下载 `TimelinePlus-<版本>-release.apk` 并安装。
2. 在 LSPosed / Vector 里启用 **Timeline Plus**，作用域勾选：
   - `com.google.android.gms`（Google Play 服务）
   - `com.google.android.gsf`（Google 服务框架）
   - `com.google.android.apps.maps`（Google 地图）
3. 重启手机，或强行停止这三个应用。hook 在进程启动时安装。
4. 打开地图 → 头像 → 「您的时间轴」。

框架需要支持 libxposed API 101（例如 LSPosed 2.x、Vector 2.x）。

## 设置页

从 LSPosed / Vector 的「模块设置」进入，也可以点桌面图标。底部导航分四个 Tab：

| Tab | 内容 |
| :--- | :--- |
| 轨迹 | 顶部两个子页：「时间轴」是高德地图加可拖动的当天时间轴面板，「移动图」是每日移动图（见下文「轨迹页」） |
| 状态 | 模块是否生效、GPS 打点的运行状态、最近一次定位、本次运行统计、运行环境，只显示不修改 |
| 设置 | 强制显示时间轴入口、GPS 打点总开关和各项参数、轨迹记录（记录距离、导出、导入），以及清除数据 |
| 更多 | 时间轴入口签名、显示桌面图标、关于 |

桌面图标在第一次从 LSPosed 打开模块后出现，可以在「更多」里隐藏。图标在 manifest 里默认禁用、运行时再打开，这样隐藏时 Android 10+ 的启动器不会换成一个打开「应用信息」的替代图标。

设置保存在框架的 Remote Preferences 里，设置页写入，hook 进程只读。地图相关的设置在地图启动时读取，改完要强行停止地图；GPS 打点的设置即时生效。

## 运营商伪装

在三个 Google 应用的所有进程里，以下读取返回伪装值，其他电话功能不受影响：

| 接口 | 返回 |
| :--- | :--- |
| `TelephonyManager.getSimCountryIso` / `getNetworkCountryIso`（含 `ForPhone` 版本） | `us` |
| `TelephonyManager.getSimOperator` / `getNetworkOperator`（含 `Numeric`、`ForPhone` 版本） | `310030` |
| `SubscriptionInfo.getCountryIso` | `US`（这个接口约定返回大写） |
| `SubscriptionInfo.getMcc` / `getMccString` | `310` |
| `SubscriptionInfo.getMnc` / `getMncString` | `30` / `030` |
| `SystemProperties.get` 读 `gsm.(sim.)operator.numeric`、`gsm.(sim.)operator.iso-country`（含双卡后缀） | `310030` / `us` |

## 强制显示时间轴入口（可选，默认关闭）

**问题**：在部分设备上（例如国行 ROM 的小米手机），Google Play 服务已经在本机记录时间轴，账号里时间轴也是「已开启」，但地图头像菜单里没有「您的时间轴」，在地图设置里点「时间轴」也会跳回首页。

**原因**：入口是否显示由服务器下发的 `ClientParameters` 里的一个布尔开关决定，中国大陆定位环境下服务器可能不下发它。

**做法**：打开「设置」的 **强制显示时间轴入口** 后，模块只在地图主进程里 hook 读取该配置对象的方法，返回时把开关设为 `true`。关闭时不安装任何 hook。它只改地图界面，不改定位和记录；本机时间轴本身是关闭的话，打开它也不会让 GMS 开始记录。改完需要强行停止地图再打开。

**签名**：开关和相关方法在地图里都是混淆名，几乎每次地图更新都会变。模块按下面的顺序找签名，命中即用：

1. 「更多」Tab 的「时间轴入口签名」框里填写的内容。
2. 内置签名表 `xposed/src/main/resources/timeline_signatures.json`。
3. 都不匹配时日志输出 `force timeline entry: no matching signature`，不做任何 hook。

设置页会加载手机上已安装的地图，用和 hook 相同的逻辑检查签名：内置签名已匹配时显示「无需填写」并收起输入框；不匹配时提示提取新签名。

**内置支持的 Google 地图版本**：

<!-- signatures:start -->
<!-- 由 scripts/signatures_doc.py 根据 timeline_signatures.json 生成，请勿手改 -->

| Google 地图版本 | 签名（可直接粘贴到设置页） |
| :--- | :--- |
| 26.50.01.1037654286 | `cexe\|I\|axwd.L,ndi.c` |
| 26.49.00.1032234246 | `cgfs\|J\|azbx.L,ncr.c` |
| 26.48.00.1027729593 | `cgdd\|J\|ayzf.L,nci.c` |
| 26.47.00.1022347503 | `cgcg\|J\|aywq.L,nbs.c` |
| 26.44.06.1006895251 | `cfrl\|J\|aylq.L,ngl.b` |
| 25.44.10.824313610 | `ccwd\|J\|axmz.getEnableFeatureParameters,mhm.b` |
<!-- signatures:end -->

匹配只看混淆名是否存在、类型是否对得上，不看版本号，所以不在表里的版本也可能可用。

**提取新版本的签名**：`scripts/extract-signature.sh` 从地图安装包里自动算出签名，不需要联网，需要 Android SDK 的 `build-tools`（`dexdump`、`aapt2`）。它按不随混淆变化的 proto 字段号 136 定位配置类、布尔字段和 getter。

```bash
# base.apk 或 APKMirror 下载的 .apkm 都可以
./scripts/extract-signature.sh ~/Downloads/com.google.android.apps.maps_xxx.apkm
```

输出两行，任意一行都能直接粘到设置页的签名框：

```
cgcg|J|aywq.L,nbs.c
[{"maps":"26.47.00","config":"cgcg","field":"J","getters":["aywq.L","nbs.c"]}]
```

想把新版本加进内置表时加 `--write`，脚本会更新 `timeline_signatures.json` 和两份 README 的版本表。手动改了 JSON 后运行 `python3 scripts/signatures_doc.py sync` 刷新版本表，单元测试 `SignatureDocsTest` 会检查两者是否一致。地图安装包可以用 `adb shell pm path com.google.android.apps.maps` 查路径后 `adb pull`，也可以放在仓库的 `maps_apks/` 目录（已加入 `.gitignore`）。

## GCJ-02 偏移修正

运营商伪装成美国后，地图不再给国内的定位加偏，而国内底图用的是 GCJ-02 坐标，小蓝点和时间轴里的地点会偏离几百米。模块只在地图进程里修正：

- `Location.getLatitude` / `getLongitude` 返回 GCJ-02 坐标。
- 时间轴的停留点、路程起终点（`PlaceCandidate$Point`）在构造时转换。
- GMS 和 GSF 不转换：它们上传和记录的必须是真实的 WGS-84 坐标。

偏移只在中国大陆生效。香港、澳门、台湾的谷歌地图用 WGS-84 底图，按行政边界排除。边界数据来自 OpenStreetMap，存放在 `xposed/src/main/resources/region_boundaries.txt`，更新方法：

```bash
python3 scripts/fetch_region_boundaries.py   # 从 Nominatim 下载并写入资源文件
git diff xposed/src/main/resources/region_boundaries.txt   # 提交前检查边界变动
```

几何简化到 0.00005 度（约 5 米）。数据许可见 `NOTICE`。

## GPS 打点（可选，默认关闭）

**问题**：时间轴在 Google Play 服务（GMS）里发的定位请求是低功耗的 `BALANCED`，GMS 不会为它打开 GPS；国内 Google 网络定位又不可用。所以不开地图导航时，时间轴很少拿到精确定位，通勤路线断断续续。

**做法**：模块应用在自己的前台服务（`RecorderService`，类型 `location`）里**分轮**请求 `GPS_PROVIDER`：开 GPS → 拿到精度达标的卫星定位、精度重试到期或单轮超时就关 GPS → 等一个间隔后开始下一轮，由 `AlarmManager` 唤醒。系统把 GPS 定位同时送给所有被动监听者，GMS 融合定位也在其中，再交给时间轴的客户端 `current_semantic_location`，所以时间轴也能拿到这些卫星定位。

- **只用 GPS**，不用融合定位、Wi-Fi 和基站定位。
- 记录期间有一条常驻通知，显示当前状态和本次记录的距离。
- 打开「GPS 打点」时申请精确定位权限（必需），随后建议允许通知和「始终允许」定位。「设置 → 后台运行」逐项显示定位权限、通知、闹钟和提醒、电池优化是否满足，点按可以去系统设置里修改。小米等手机还要手动允许「自启动」、省电策略选「无限制」。
- 被系统停掉后按 `START_STICKY` 重启；开机和应用升级后自动恢复（需要「始终允许」定位和自启动）。打开应用时如果服务没在运行，也会自动启动。
- 关闭时不请求定位。设置改动即时生效，不需要重启 Google Play 服务。设置存在应用自己的 SharedPreferences 里；从旧版本升级时，原来存在框架里的设置会在第一次打开设置页时自动搬过来。

**选项**（「设置」Tab）：

| 选项 | 默认值 | 说明 |
| :--- | :--- | :--- |
| 定位间隔 | 30 秒 | 每轮结束后等多久开始下一轮，15–3600 秒 |
| 保持 GPS 开启 | 关 | 两次定位之间不关 GPS，一直挂着请求；精度和超时不再使用 |
| 精度要求 | 40 米 | 拿到不差于这个精度的卫星定位就结束本轮；0 表示第一个卫星定位就结束 |
| 精度重试时间 | 15 秒 | 拿到第一个定位（含系统辅助位置）后，最多再等多久争取达标的卫星定位；0 表示辅助位置一到就结束 |
| 单轮超时 | 60 秒 | 从开 GPS 算起超时就放弃本轮；0 表示不限 |
| 只在移动时定位 | 开 | 系统的显著移动传感器连续两轮都没触发就暂停 GPS，触发后立即恢复（慢走、等灯时偶尔漏一轮不会中断）。静止时最省电；设备没有这个传感器时照常定位 |
| 静止时心跳间隔 | 0（关） | 静止期间每隔这么久仍定位一次 |
| 记录距离 | 10 米 | 离上一个轨迹点至少移动这么远才记新点，0–1000 米（见下文「轨迹记录」） |

另有「系统定位设置」跳转和「恢复默认设置」。

**系统辅助位置**：小米的定位层收到 GPS 请求后，会先把它的网络定位（国内 Wi-Fi 和基站数据）当作 gps 定位送出，精度约 ±30 米，这时卫星还没开始工作。GMS 照样会收到并交给时间轴，但不能据此结束本轮，否则卫星永远用不上。所以它只算「第一个定位」，之后最多再等「精度重试时间」争取卫星定位，等不到就以「系统辅助位置」结束本轮。实测户外首次卫星定位中位数 3 秒、90% 在 9 秒内；室内拿不到卫星时，每轮 GPS 约开 15 秒。

**轨迹记录**：精度达标的卫星定位（分轮时是结束本轮的那个，保持 GPS 开启时是每个卫星定位）按下面的规则存成轨迹点，参考 GPSLogger 的距离过滤和 OsmAnd 的最小位移：

- 精度差于 100 米或没有精度的不记；系统辅助位置不记。
- 离上一个轨迹点不到 5 秒的不记（保持 GPS 开启时每秒一个定位）。
- 移动距离不小于「记录距离」和本点精度中的较大值时记。户外精度 3–5 米时按设置值生效；室内精度 30 米时要走出 30 米才算移动，静止时的漂移不会记成路线。
- 没有移动，但离上一个点已超过 10 分钟时也记一个，用来标出停留了多久。默认设置下静止时会暂停 GPS，要持续标出停留需要打开「静止时心跳间隔」。

每个点存时间、WGS-84 坐标、精度、海拔、速度、方向和卫星数，由记录服务直接写进应用自己的数据库（`history.db`），**永久保留**。

**导出和导入**（「设置 → 轨迹记录」）：

- 导出为 GPX 1.1，可以选全部或日期范围，可以压缩成 zip。每天一个 `<trk>`；两点间隔超过 6 分钟（定位间隔很长时取间隔的 2.5 倍）另起一个 `<trkseg>`。坐标是原始 WGS-84；精度、速度、方向放在 `<extensions>` 里（命名空间 `https://github.com/markjoker/TimelinePlus/gpx/1`），其他软件会忽略。
- 导入 GPX 1.0 / 1.1，或装着 GPX 的 zip，能读本模块、GPSLogger、OsmAnd、Garmin 等导出的文件。只读 `<trkpt>`；没有时间或坐标无效的点跳过；已有相同时间（精确到毫秒）的点只保留一个，所以重复导入同一个文件不会多出数据。
- 文件通过系统文件选择器读写，应用不需要存储权限。

**每日移动图**：「轨迹 → 移动图」按 15 分钟一格画出当天移动了多少米（柱子）和累计距离（曲线），旁边显示当天的轨迹点数。按住或拖动查看某一格，左右箭头或快速左右滑动切换日期。

- 距离由轨迹点算出：相邻两点的直线距离计入后一个点所在的格子。两点间隔超过上面的断开阈值（坐地铁、进隧道）时不计，避免出现很长的假距离，代价是这段路程会少算；距离不超过两点精度的较大值时也不计（停留时的漂移）。和 Google 时间轴显示的距离可能不同。
- 升级前的版本按 15 分钟一格只存距离、不存坐标。某一天没有轨迹点时，图上显示这些旧数据。
- 「设置 → 其他 → 清除轨迹和移动历史」删除全部轨迹点和旧数据。确认框会说明要删除的点数，确认按钮倒数 3 秒后才能点。

**轨迹页**（「轨迹 → 时间轴」）：参考 Google 地图的时间轴，上面是地图，下面是可以上下拖动的面板。面板收起时只显示日期和当天汇总（移动距离、移动时长、停留几处），拉开后按时间列出停留和路程，点一项在地图上突出显示它，再点一次回到全天。点日期可以选任意一天。GPS 打点关着或没有定位权限时，地图上方会提示不会记录新轨迹。

- **停留**：从某个点开始，之后的点都在 100 米以内且持续至少 5 分钟。静止时 GPS 会暂停、中间没有点，这段空白前后两点离得近也算停留。两次停留之间只走了不到 200 米时合成一次。活动识别认出的走动（3 分钟以上、离开停留中心 25 米以上）单独列为路程，不并进停留。暂时没有地点名称：查地名要把坐标发给高德的逆地理编码服务。
- **路程**：停留之间的点按速度分类：步行（< 8 km/h）、跑步（8–12 km/h）、骑行（12–25 km/h）、乘车（≥ 25 km/h，或一段里较快的 15% 超过 32 km/h）。不到 3 分钟的小段（等红灯、堵车）并进相邻的长段。只看速度分不清快跑和慢骑、堵车和骑行，这是没有活动识别时的近似。
- **活动识别**（「设置 → 移动检测」，默认开）：手机上有可用的 Google Play 服务、给了「身体活动」权限时，记录期间向 Google Play 服务订阅活动识别（约半分钟一次，只存可能性最高的一种），一段路程里识别结果覆盖的时间过半时按结果分类，「用脚移动」再按速度分走和跑；识别成走路或骑车但 GPS 是车速的，仍算乘车。这样能分开快跑和慢骑、堵车和骑行。它分不清公交、地铁和开车，都算乘车。没有 Google Play 服务、没给权限或关掉时按上面的速度规则。移动中超过 3 分钟没有新结果时会重新订阅（熄屏静止后 Google Play 服务可能迟迟不恢复识别）。识别靠运动传感器，不开 GPS。
- **未记录的路程**：两点间隔超过断开阈值（地铁、隧道）时画一条灰色虚线，显示直线距离，不计入当天距离。
- **当前位置**：和 Google 地图一样画蓝点、精度圈和朝向扇形。地图页看得见时（应用在前台、在「时间轴」子页），另外每秒请求一次 GPS 让蓝点实时跟随，离开地图页、切到后台或锁屏立即撤掉；这些定位只画蓝点，不写进轨迹，也不影响记录服务的分轮。系统同样会把它们送给 Google Play 服务，看地图期间时间轴的路线点只会更密。室内搜不到卫星时用记录服务最近一次定位，超过 2 分钟变灰。朝向来自罗盘（旋转矢量传感器，已换算到真北）。
- **地图**：高德 3D 地图 SDK。轨迹点是 WGS-84，画到地图上之前在中国大陆范围内（港澳台除外）转换成 GCJ-02，规则和地图进程的偏移修正相同。第一次打开时先弹出隐私说明，同意后才初始化 SDK；不同意时时间轴和移动图照常可用，以后可以在地图位置点「显示地图」。加载底图需要联网，模块 app 因此申请了 `INTERNET` 等网络权限；轨迹点只在本机绘制，模块不会上传。
- 安装包只带 `arm64-v8a` 的地图原生库（带上 32 位会再多约 13 MB），其他 ABI 的设备上只有地图不可用。

**最小间隔为什么是 15 秒**：不是系统限制，系统允许每秒一次。时间轴在 GMS 里的客户端设置了 `minUpdateInterval=15s`，更密的定位它不会多收。

**时间轴里的路线为什么还是不够细**：GMS 在本机算路线时会删掉一部分点，存进时间轴数据库的点每分钟最多一个，相邻两点一般相距 200 米以上，弯道会被截直。这是时间轴本身的处理，要看精细轨迹请用本应用的「轨迹」页或导出 GPX。

**确认是否生效**：「状态」Tab 显示运行状态、最近一次定位、卫星数、各结果的轮数和 GPS 开启时长占比，统计只保存在内存里，记录服务重启后清零。记录服务的日志写到 logcat，每轮一行（不记录坐标），不需要 root：

```bash
adb logcat -s TimelinePlus
```

`adb shell dumpsys activity service com.google.android.gms/com.google.android.location.internal.GoogleLocationManagerService` 里，`current_semantic_location` 收到的定位（`delivered locations`）应在移动时持续增加。

## 构建

需要 JDK 17 和 Android SDK。

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)   # macOS
./gradlew :xposed:testDebugUnitTest :xposed:lintDebug :xposed:assembleDebug
```

**发布包签名**：第一次运行 `scripts/setup-release-signing.sh` 生成密钥和 `release-signing/release.env`（加 `--github 所有者/仓库` 会同时配置 GitHub Actions secrets）。之后：

```bash
source release-signing/release.env
./gradlew :xposed:assembleRelease   # 产物：xposed/build/outputs/apk/release/TimelinePlus-v<版本>-release.apk
```

`release-signing/` 已加入 `.gitignore`，请自行备份：密钥丢失后无法再给已发布的版本出升级包。

**版本号**：`versionName` 取 `gradle.properties` 里的 `timelineplus.version`，在 CI 上为 `v*` tag 构建时取 tag 名；`versionCode` 是提交数。推送 `v*` tag 后 CI 会构建签名包并发布 Release。

**高德地图 Key**：Key 在高德开放平台绑定了包名 `io.github.markjoker.timelineplus` 和签名证书的 SHA1（发布版和调试版各一个），不入库。本机写在 `local.properties`：

```properties
amap.apiKey=你的 Key
```

CI 读仓库 secret `AMAP_API_KEY`。没有 Key 时照常构建，只是轨迹页提示未配置 Key、不显示地图。

**依赖校验**：依赖版本锁定在 `xposed/gradle.lockfile`，校验和在 `gradle/verification-metadata.xml`。升级依赖后运行：

```bash
./gradlew :xposed:dependencies --write-locks
./gradlew --write-verification-metadata sha256 :xposed:assembleRelease :xposed:lintDebug :xposed:testDebugUnitTest
```

## 代码结构

Java 代码在 `xposed/src/main/java/io/github/markjoker/timelineplus/` 下按功能分包，单元测试在 `src/test` 下对应的包里。

| 包 | 内容 |
| :--- | :--- |
| 根包 | `MainHook`（入口，按包名和进程分发）、`ModuleSettings`（地图相关设置的键名，设置页和 hook 共用） |
| `telephony` | 运营商伪装：`CarrierSpoofHook`、`CarrierProfile` |
| `coord` | GCJ-02 偏移：`Gcj02Hook`、`Gcj02`、`ExcludedRegions`、`ShiftMemo` |
| `timelineentry` | 时间轴入口和签名匹配：`TimelineEntryHook`、`TimelineEntryTarget`、`SignatureTable`、`SignatureMatch`、`MapsInspector` |
| `recorder` | 轨迹记录（不依赖 Xposed）：`RecorderService`（前台服务和通知）、`Recorder`（分轮调度）、`RecorderControl`（启动服务、检查权限）、`RecorderBootReceiver`、`RecorderPrefs`、`GpsSettings`、`FixPolicy`、`MotionGate`、`DistanceMeter`、`TrackFilter`（轨迹点过滤）、`GpsTrackingPolicy`、`GpsStatusContract` |
| `history` | 移动历史：`HistoryDb`、`HistoryContract` |
| `track` | 轨迹（纯 Java）：`TrackPoint`、`TrackSegments`（分段和距离规则）、`DayTimeline`（停留和路程）、`GpxWriter`、`GpxReader`、`TrackFiles`（GPX / zip）、`Geo` |
| `ui` | 设置页：`MainActivity` 和四个 Tab 的 Fragment（`TrackFragment`、`OverviewFragment`、`GpsSettingsFragment`、`MoreFragment`）、高德地图 `TrackMap`、每日移动图 `DailyMovementChart`、`ModuleApp`、`GpsStatusClient`、`LauncherIcon` 等 |

## 故障排查

hook 的日志不进 logcat，由框架写入 `/data/adb/lspd/log/modules_*.log`（需要 root），也可以在 LSPosed 管理器的日志页查看。轨迹记录的日志在 logcat 里（`adb logcat -s TimelinePlus`）。

1. 确认模块已启用，作用域包含上面三个 Google 应用，并且启用后重启过。
2. 每个进程会输出 `package ready: ...` 和 `carrier spoof: N method(s) return 310030 / us`。没有这些日志说明模块没加载。
3. 地图主进程里，强制入口打开时输出 `force timeline entry: installed N getter hook(s) for ...`，关闭时输出 `force timeline entry: disabled, skip`；出现 `no matching signature` 时按上文提取签名。
4. 记录服务启动时在 logcat 输出 `recorder: ready (...)` 和 `recorder: started (...)`，之后每轮一行 `recorder: cycle N ...`。「状态」显示「记录服务没有运行」时，到「设置 → 后台运行」检查权限，小米手机还要允许自启动。

## 联系作者

有问题或建议，欢迎通过 Telegram 联系：[@Jax65535](https://t.me/Jax65535)。

## 许可证

[MIT](LICENSE)。第三方数据和图标的许可见 [NOTICE](NOTICE)。
