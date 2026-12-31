# 本地运行与测试

[回到日记](../README.md) · [代码结构与数据流](architecture.md) · [备份与换机](backup.md)

## 准备环境

用 Android Studio 打开包含 `gradlew.bat` 的项目根目录。构建配置见 [app/build.gradle](../app/build.gradle)。

| 项目 | 配置 |
| --- | --- |
| Gradle 运行环境 | JDK 21，使用仓库内的 Gradle Wrapper |
| Java 源码与目标级别 | 17 |
| Android SDK | Platform 36.1、Build Tools 36.1.0、Platform Tools |
| 应用 | `com.localdiary.android`，最低 API 26，目标 API 36 |
| 原生库 | `arm64-v8a` 和 `armeabi-v7a`，模拟器须支持对应 ABI 或 ARM 转译 |

以下示例使用 Windows PowerShell，假设 `adb` 在 PATH 中。首次构建需要下载依赖。多设备连接时先运行 `adb devices`，再用 `$env:ANDROID_SERIAL` 指定测试机序列号。

```powershell
.\gradlew.bat :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.localdiary.android/.MainActivity
```

安装时报签名冲突时，先确认是否选错设备或签名。保留有数据的旧安装，另用测试模拟器。正式换机先看[备份指南](backup.md)。

## 可选配置

项目可在没有高德密钥的情况下编译。离线地点索引随项目提供，位于 [assets](../app/src/main/assets/) 下。离线地图文件需按使用地区另外准备。

默认构建的 debug 和 release 版均不内置高德密钥。[local.properties](../local.properties.example) 只需保留本机 SDK 路径。安装后打开「我的 → 设置 → 高德地图」，按需分别填写两项。旧版在手机上手填过的 Web 服务 Key 会迁移。过去只随安装包提供的两项需要重新填写。

只有显式启用 `-PpersonalApk=true` 并构建 `:app:assemblePersonal` 时，才会将本机配置写入自用包。该 APK 中的密钥可被读取，请勿分发。仓库发布用 `:app:assembleRelease` 构建，签名后再检查发布附件。

| 配置 | 用途 | 单独验证 |
| --- | --- | --- |
| Android 平台 Key | 高德 Android 地图 SDK，登记应用包名和对应签名 | 切换到高德地图，确认底图加载 |
| Web 服务 Key | 地点搜索和地址解析 | 搜索具体商场或公园，核对当前位置的名称和层级 |

Android 平台 Key 需绑定安装包的签名证书和包名。可用 `apksigner verify --print-certs Diary.apk` 查看证书 SHA-1。自行构建时使用自己的签名。不要把个人密钥、签名文件、真实备份或私人截图提交到仓库。

健康数据读取路径要求 Android 14 或更新系统。授权后还需要来源应用实际写入相应数据。排查空值时依次检查系统版本、读取权限、来源和日期。手工填写的就医记录独立保存。

## 在独立模拟器上跑回归

**测试场景可能修改设备上的记录和偏好。请使用无私人数据的专用模拟器。** 调试包和测试包应来自同一次构建。

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

$runner = 'com.localdiary.android.test/com.localdiary.android.ArchiveChecks'
adb shell am instrument -w -e locationScenario newYear $runner
```

查看输出中的 `location=PASS newYear`，不能只看安装成功。将 `newYear` 换成下表的场景名可单独运行。分发入口见 [ArchiveChecks.kt](../app/src/androidTest/kotlin/com/localdiary/android/ArchiveChecks.kt)。

| 场景 | 适合改动后检查 |
| --- | --- |
| `newYear`、`annualDates` | 跨年界面、节日与纪念日 |
| `yearFriends`、`yearStats` | 生肖画册、壁纸与年度统计 |
| `saveSafety`、`reviewData` | 保存保护、回顾和草稿 |
| `restoreChoices` | 恢复预览和冲突处理 |
| `amapSettings` | 独立填写与清除、加密持久化、旧版 Web 密钥迁移与损坏恢复 |
| `littleJoy` | 日常小互动 |
| `showcase` | 随机抽取日期、人物关联和 README 展示素材 |

### 用独立包验证草稿、存储与分享

需要和已有安装共存时，使用 `-PdiaryCheck=true`。调试版包名会增加 `.daycheck`，数据库、草稿和附件分开存放。普通构建的包名保持原样。不要与自用构建参数混用。两种调试构建使用同一个输出目录，安装前先核对包名。下例的序列号要与 `adb devices` 中的专用模拟器一致。

```powershell
.\gradlew.bat --offline -PdiaryCheck=true :app:assembleDebug :app:assembleDebugAndroidTest
if ($LASTEXITCODE) { throw 'Build failed' }
$serial = 'emulator-5554'
$pkg = 'com.localdiary.android.daycheck'
foreach ($folder in @('debug','androidTest/debug')) {
    $dir = "app/build/outputs/apk/$folder"
    $meta = Get-Content -Raw "$dir/output-metadata.json" | ConvertFrom-Json
    $expected = if ($folder -eq 'debug') { $pkg } else { "$pkg.test" }
    if ($meta.applicationId -ne $expected) { throw 'Unexpected package' }
    adb -s $serial install -r -t (Join-Path $dir $meta.elements[0].outputFile)
    if ($LASTEXITCODE) { throw 'Install failed' }
}
$runner = "$pkg.test/com.localdiary.android.ArchiveChecks"
adb -s $serial shell am instrument -w -e locationScenario storageClaims $runner
```

| 场景 | 检查内容 |
| --- | --- |
| `storageClaims`、`storageUi` | 中断写入、共用附件、缓存确认、未插入录音默认保留 |
| `postcardPrivacy`、`historyMediaRestore` | 照片背面、回收站、历史版本和备份范围 |
| `storyChoices`、`storyChoicesUi`、`storySource`、`storyRestore` | 长专题勾选、遮字、变更后拦截旧预览及文件选择器重建 |
| `incomingShare`、`incomingShareUi`、`shareFailure` | 图文分享、草稿托盘、多窗口冲突、附件缺失和写入失败回滚 |
| `pickerState`、`photoBatches`、`transferUi` | 多次选图、跨进程恢复、重复导入和文件授权 |
| `calendarClock`、`newYear` | 跨日、时区与夏令时切换、小组件草稿日期 |
| `mapPlayback`、`mapClusters`、`mapLayout` | 跨城跳转、日期恢复、离线缩放、横屏和大字体下的地图操作 |
| `draftRepair`、`repairUi` | 草稿补图、录音格式、原文件重新出现、取消与撤销、画廊和托盘共用位置 |
| `cardReview`、`cardReviewUi`、`shareMask` | 长文摘录、对话及照片变更、分享预览和遮挡 |
| `bookPages`、`transfers` | PDF 跨页续读、照片配音、缺图占位及导出 |
| `originals`、`originalsUi` | 备份原件检查、历史和报告入口、共享附件、写入前保护 |
| `commentRecovery`、`commentSafety`、`letterJourney` | 原文变动、长评论恢复、信件跨日重新封存 |
| `topicSelection`、`topicSelectionUi`、`personSelectionUi`、`wishSelectionUi` | 专题、人物与小事批量关联、恢复不完整、删除冲突 |
| `revisit`、`linkRecovery` | 旧收藏和专题恢复、专题移除后重新关联、草稿中的对话与待建专题 |
| `backupDestination`、`backupSession`、`partialDrafts` | 目标文件保护、空间不足、回读、取消及部分备份重新核对 |
| `postcardRecovery`、`postcardPrivacy` | 照片背面重建、并发修改和分享前核对来源 |
| `writingWindow`、`tray`、`trayMiddle`、`compactTray` | 键盘上方的光标可见性、短窗口、批量排版和撤销 |
| `shelfJourney`、`mediaShelf` | 书影音搜索、同名作品、保留手填集数和返回进度 |
| `groupWindow`、`compactChat`、`conversationSession` | 多人对话在窄屏、大字和横屏下的发言人与输入焦点 |
| `recordSearch`、`searchRefinements` | 相对日期筛选跨过午夜时保留选中记录和未填完的专题名 |
| `drinkHistory` | 分店点单与品牌集章、冰量甜度组合搜索、店名截断与字号 |
| `handoffWrite` 紧接 `handoffRead` | 分两个进程检查记录保存后草稿的交接，中途不要运行其他用例 |

更多手工检查项见[使用前复查](diary-review-2026-12-21.md)。

## 重新生成 README 展示图

[ShowcaseCheck.kt](../app/src/androidTest/kotlin/com/localdiary/android/ShowcaseCheck.kt) 构造虚构记录，调用实际 Compose 页面并加上竖版标题和手机边框。[ShowcaseArt.kt](../app/src/androidTest/kotlin/com/localdiary/android/ShowcaseArt.kt) 复用应用绘制代码渲染节日、生肖与动作帧。

1. 使用已安装上述两个包的竖屏模拟器，保持解锁，关闭悬浮窗。头像和合照使用独立窗口，截图需要 API 29 以上，建议使用默认显示比例的 Pixel 9。不要在该模拟器上配置个人头像。
2. 准备 Node.js 和可由 `require('sharp')` 加载的 sharp。本次使用 sharp 0.35.5。若已配置依赖，跳过安装命令。
3. 在仓库根目录运行下列命令。确认出现 `location=PASS showcase` 后再执行最后一行，防止读到上次的缓存。

```powershell
npm install --no-save --package-lock=false sharp@0.35.5
adb shell am instrument -w -e locationScenario showcase com.localdiary.android.test/com.localdiary.android.ArchiveChecks
node tools/guide-motion.cjs --pull
```

[生成脚本](../tools/guide-motion.cjs) 用 `adb exec-out run-as` 读取调试应用缓存里的 `show-*` 文件。可以用环境变量 `ADB` 指定 adb 可执行文件。脚本直接读取 PNG 帧条，不需要在电脑上另存原始帧。若已有六个本地 PNG 帧条，也可以用 `node tools/guide-motion.cjs <目录>` 只编码动图。

| [展示目录](showcase/)下的产物 | 检查项 |
| --- | --- |
| `page1.jpg` 至 `page12.jpg` | 每张 1080 × 2340。重点看第 7、9 张是否捕捉到头像与合照窗口。第 2、6 张中团子的姿态可能随截图时刻略有变化 |
| `holidays.jpg`、`years.jpg` | 节日造型与十二张生肖扉页 |
| `typing.gif`、`lamp.gif`、`photos.gif`、`rice.gif`、`tea.gif`、`rain.gif` | 每段 288 × 256，循环 5 秒。源素材每段 60 帧，编码后静止帧可能合并，检查总时长即可 |

检查展示图里没有私人资料、系统弹窗或其他应用的内容，再提交。需要重新生成生肖插图时，在同一 Node 环境下运行 `node tools/year-covers.cjs` 和 `node tools/year-friends.cjs`，分别生成竖版插图和小图。仅更新 README 时无需重绘生肖原图。

## 发布前核对首页

- 对照上次发布后的用户可见变化，更新[仓库首页](../README.md)的功能介绍、入口名称和示例图，并同步[使用指南](features.md)。
- 保留首页顶部的最新版 APK 直达链接。用虚构记录检查配图，确认相对路径能打开，手工补充的截图不会由动图脚本生成。
- 发布后检查首页的「本次更新」与下载链接指向同一版本，附件为不含个人密钥的 `Diary.apk`。

## 资源与授权

字体、离线索引与文字识别模型的说明见 [assets/licenses](../app/src/main/assets/licenses/) 和 [OPPO Sans 授权说明](../app/src/main/res/raw/oppo_sans_4_license.txt)。
