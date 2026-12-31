# 代码结构与数据流

[回到日记](../README.md) · [构建与回归测试](development.md) · [备份与换机](backup.md)

单个 Android 应用模块，界面由 Jetpack Compose 绘制。入口在 [MainActivity.kt](../app/src/main/kotlin/com/localdiary/android/MainActivity.kt)。从这里往下读，可以看到应用服务的生命周期、页面切换和编辑结果如何落盘。

## 一条记录从哪里来

1. `DiaryApplication` 按需初始化 Room 数据库 `diary.db`、草稿与媒体服务。数据库打开后，桌面小组件开始观察记录变化。
2. `DiaryApp` 管理当前页面、选中的日期、编辑对象与保存回调。[JournalScreens.kt](../app/src/main/kotlin/com/localdiary/android/JournalScreens.kt) 中的编辑界面负责收集输入。未提交内容由 [DiaryDraft.kt](../app/src/main/kotlin/com/localdiary/android/DiaryDraft.kt) 和 [DraftBox.kt](../app/src/main/kotlin/com/localdiary/android/DraftBox.kt) 管理。
3. 保存回调把编辑状态转换为持久化对象。涉及多项数据库变更时使用 `withTransaction`。附件文件和数据库有各自的生命周期，文件写入不会随 Room 事务自动回滚。
4. [CalendarRecords.kt](../app/src/main/kotlin/com/localdiary/android/CalendarRecords.kt) 把不同实体投影成 `CalendarRecord`。[CalendarScreen.kt](../app/src/main/kotlin/com/localdiary/android/CalendarScreen.kt) 显示归属日和时间轴。列表、搜索、人物和统计从同一批记录派生出不同视图。

## 三种入口，两类记录

| 界面 | 持久化表示 | 日期依据 |
| --- | --- | --- |
| 日记 | `DiaryEntry`，表 `diary_entries` | `epochDay` 决定归属日，`createdAt` 保留写作时间 |
| 碎碎念 | `Thought`，表 `thoughts` | `thoughtTime` 根据时间戳和记录时区计算 |
| 吃喝 | 同为 `Thought`，通过 `isFood` 和 `FoodDetails` 区分 | 同碎碎念 |

凌晨补写是两种日期不能合并的原因。周一凌晨为周日写的日记仍归周日，时间轴可用 `nextDay` 标记实际写在次日。修改换日规则时，分别测默认日期、手动指定日期、跨年和已有记录重新打开。

[数据库定义](../app/src/main/kotlin/com/localdiary/android/data/DiaryDatabase.kt)还注册了历史版本、人物、就医、纪念日、收藏及删除项等实体。当前 Room 版本为 26。[已导出的 schema](../app/schemas/com.localdiary.android.data.DiaryDatabase/) 由 KSP 生成。改变表结构时，同时检查数据库迁移、旧备份兼容和恢复后的界面。

## 正文与附件怎样交错

[DiaryPhotoLayout.kt](../app/src/main/kotlin/com/localdiary/android/DiaryPhotoLayout.kt) 用 `runs` 保存各段文本，`photos` 保存有序附件引用。每两个相邻附件之间也保留一个文本段，即使它为空。持久化时拼接文本，各段结尾的累计长度就是附件偏移。

```text
runs       ["出发", "", "到海边了"]
photos     [A, B]
body       "出发到海边了"
offsets    [2, 2]
```

两张照片可以在同一个偏移。只要给中间的空段写入「等车」，第二个偏移就变为 4。代码用 Kotlin 字符串的 UTF-16 长度，包含表情字符时要沿用相同的计数方式。配音通过相邻引用之间的专用标记关联到照片。

- [DiaryQuote.kt](../app/src/main/kotlin/com/localdiary/android/DiaryQuote.kt) 在正文中用 `diary-moment` 和 `diary-gallery` 界定引用和相册。多个相邻引用需要各自保留附件边界。
- [DiaryConversation.kt](../app/src/main/kotlin/com/localdiary/android/DiaryConversation.kt) 用 `diary-chat` 包围聊天对象、场景和消息。消息使用 Markdown 引用，多行续写单独处理。
- [data/LocalPhotos.kt](../app/src/main/kotlin/com/localdiary/android/data/LocalPhotos.kt) 负责读写媒体。检查引用时还要覆盖历史版本、草稿、收藏和最近删除。只看当前正文容易漏掉仍在使用的附件。

### 聊天截图识别

[ChatScreenshot.kt](../app/src/main/kotlin/com/localdiary/android/ChatScreenshot.kt) 先通过 [ScreenshotBubbles.kt](../app/src/main/kotlin/com/localdiary/android/ScreenshotBubbles.kt) 找到气泡，再调用 [PaddleChatOcr.kt](../app/src/main/kotlin/com/localdiary/android/PaddleChatOcr.kt) 使用本地 ONNX 模型。无结果或遇到已处理的推理、原生库错误时，转入 ML Kit 中文识别。两条路径最终都生成可编辑的 `ChatLine`。调试时分别核对气泡边界、左右归属、文字和续行，特别留意深色背景、被截断的消息和引用。

## 从记录派生的页面

| 场景 | 阅读顺序 | 需要保持的行为 |
| --- | --- | --- |
| 人物与排行 | [PeopleScreen.kt](../app/src/main/kotlin/com/localdiary/android/PeopleScreen.kt) → [PersonMatches.kt](../app/src/main/kotlin/com/localdiary/android/PersonMatches.kt) → [RecordSummaries.kt](../app/src/main/kotlin/com/localdiary/android/RecordSummaries.kt) | 姓名和别名归到同一人，同一位置优先匹配长名，歧义单列。一条记录对同一人只计一次 |
| 心情与热力图 | [YearSummary.kt](../app/src/main/kotlin/com/localdiary/android/YearSummary.kt)、[ThoughtHeatmap.kt](../app/src/main/kotlin/com/localdiary/android/ThoughtHeatmap.kt) | 心情先按日期去重，再平分当天权重。热力图统计每天的碎碎念条数 |
| 随便翻翻 | [RevisitScreen.kt](../app/src/main/kotlin/com/localdiary/android/RevisitScreen.kt)、[MemoryDay.kt](../app/src/main/kotlin/com/localdiary/android/MemoryDay.kt) | 先筛记录，再按日期抽取，避免记录多的日子天然更容易被抽中 |
| 地图 | [DiaryMap.kt](../app/src/main/kotlin/com/localdiary/android/DiaryMap.kt)、[MapClusters.kt](../app/src/main/kotlin/com/localdiary/android/MapClusters.kt) | 随视野变动重新聚合标记，保留单条记录的跳转目标 |
| 健康数据 | [CalendarHealthConnect.kt](../app/src/main/kotlin/com/localdiary/android/CalendarHealthConnect.kt) → [DailyHealth.kt](../app/src/main/kotlin/com/localdiary/android/DailyHealth.kt) | Android 14 起按授权读取。睡眠按醒来日归属，重叠区间避免重复计时，清醒优先。只有粗略时段时才用整段估算 |

地图显示与地点检索可以分别排查。[OfflineMaps.kt](../app/src/main/kotlin/com/localdiary/android/OfflineMaps.kt) 和 [AmapBasemap.kt](../app/src/main/kotlin/com/localdiary/android/AmapBasemap.kt) 负责离线与在线地图，[AmapSearch.kt](../app/src/main/kotlin/com/localdiary/android/AmapSearch.kt) 负责高德地点检索与地址解析。底图能显示并不能证明地点检索已配置好。

## 备份如何合并

[归档入口](../app/src/main/kotlin/com/localdiary/android/JournalArchive.kt) 在 ZIP 中写入 `journal.json`。备份格式 `localdiary` 的版本为 1，与 Room 表结构的版本独立。完整归档还涉及 [DraftArchive.kt](../app/src/main/kotlin/com/localdiary/android/DraftArchive.kt)、[PersonalArchive.kt](../app/src/main/kotlin/com/localdiary/android/PersonalArchive.kt) 和 [KeepsakeArchive.kt](../app/src/main/kotlin/com/localdiary/android/KeepsakeArchive.kt)。

1. [BackupHealth.kt](../app/src/main/kotlin/com/localdiary/android/BackupHealth.kt) 遍历 ZIP 条目，检查重复路径、大小和 CRC。即使某条记录在合并时会跳过，检查文件也会读取其字节。
2. [RestorePlan.kt](../app/src/main/kotlin/com/localdiary/android/RestorePlan.kt) 比较标识与内容版本，分出可新增、相同和存在冲突的项目。预览保留本机与备份两侧的版本。
3. 应用选择前再次校验两个版本。若内容已变化，需要重新预览。允许保留两份的项目使用可复现的副本标识，并在 `links` 中记录重映射，重复导入时能识别已有副本。

修改归档逻辑时至少覆盖同一包恢复两次、预览后本机改动、附件改名、缺失草稿附件和同名冲突保留两份。

## 团子与展示素材

[KeyboardCompanion.kt](../app/src/main/kotlin/com/localdiary/android/KeyboardCompanion.kt) 和 [AlbumSelectionCompanion.kt](../app/src/main/kotlin/com/localdiary/android/AlbumSelectionCompanion.kt) 将输入、选图和停顿映射到动作。[MochiMotion.kt](../app/src/main/kotlin/com/localdiary/android/MochiMotion.kt) 负责动画，[MochiAvatar.kt](../app/src/main/kotlin/com/localdiary/android/MochiAvatar.kt) 负责可组合的人物造型。年度扉页见 [YearFront.kt](../app/src/main/kotlin/com/localdiary/android/YearFront.kt) 和 [ZodiacGallery.kt](../app/src/main/kotlin/com/localdiary/android/ZodiacGallery.kt)。

README 使用独立的测试渲染场景，复用这些组件和绘制逻辑。生成过程见[开发指南](development.md)。
