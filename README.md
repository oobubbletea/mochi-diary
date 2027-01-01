# 日记

## [下载 Android 版 · 1.0.1（63）↗](https://github.com/oobubbletea/mochi-diary/releases/download/v1.0.1/Diary.apk?build=63)

[打开应用介绍页](https://oobubbletea.github.io/mochi-diary/)　·　[版本说明](https://github.com/oobubbletea/mochi-diary/releases/tag/v1.0.1)　·　[使用指南](docs/features.md)

Android 8.0 及以上　/　ARM 手机　/　198 MiB　/　免费

**GitHub 版未内置高德 API Key。** 写日记、在本地查地点、使用已下载的离线地图都不用填。需要在线功能时，去[高德开放平台](https://lbs.amap.com/)申请自己的 Key，填入「我的 → 设置 → 高德地图」。[查看设置方法](https://oobubbletea.github.io/mochi-diary/#amap)

<details>
<summary>高德地图怎么配？查看申请入口、包名和签名指纹</summary>

在[控制台](https://console.amap.com/dev/key/app)创建应用，按需要选择一项或两项。

- **看在线地图**　申请 [Android 平台 Key](https://lbs.amap.com/api/android-sdk/guide/create-project/get-key)。用上方安装包时，包名填 `com.localdiary.android`，签名证书 SHA-1 填 `FC:07:50:FF:DA:AB:5F:02:52:6F:E3:AA:03:41:73:66:D2:95:00:2B`。自行编译请用自己的签名证书指纹。
- **搜店铺、学校，识别坐标对应的地点**　申请 [Web 服务 Key](https://lbs.amap.com/api/webservice/create-project-and-key)。

填好后，点右上角的对勾保存。请勿把 Key 写进公开代码或反馈截图。

</details>

已有旧版？先[导出完整备份](docs/backup.md)，再直接覆盖安装。请保留原应用。

## 今天，想记点什么？

一本住着团子的日记。早上随手写了一句「今天去看海」，下午记了一杯草莓茶。到了凌晨，才慢慢写完那场日落。翻回星期天，三条记录都在。

<p align="center">
  <a href="docs/showcase/page1.jpg"><img src="docs/showcase/page1.jpg" width="32%" alt="心情日历"></a>
  <a href="docs/showcase/page4.jpg"><img src="docs/showcase/page4.jpg" width="32%" alt="碎碎念插进日记，接着写"></a>
  <a href="docs/showcase/page6.jpg"><img src="docs/showcase/page6.jpg" width="32%" alt="记一杯喜欢的茶"></a>
</p>

## 1.0.1　打开日记，团子也醒了

选中「疲惫」，团子打了个哈欠。写下「平静」，头顶的叶子轻轻晃一下。翻回这篇日记，它会再动一次。

<p align="center">
  <img src="docs/showcase/diary-faces.gif" width="64%" alt="八种日记心情的短动画，旁边的小图是缩小后的样子">
</p>

**像翻一页书。** 日期和写字的团子在页首。轻点正文，收起工具栏，再点一下就能继续编辑。

**一张有心情的便笺。** 打开碎碎念，分享卡片上的团子会抱起星星、躲进礼盒，或者在叶子里晃一晃。

### 碎碎念也能记对话了

> 去海边吗？<br>
> 我五分钟就到。

就这两句，也值得记下来。点碎碎念底部的**对话**，手动写几句，或从聊天截图里识别。可以用常用群聊，也可以只写「店员」，不必建人物、补正文。

截图漏了一句？点相邻的气泡，用加号在上方或下方补一句。想调换顺序，长按气泡拖动就好。关联朋友后，也能从人物页的「对话」里找到这段聊天。

时间轴先露出两句，轻点就能展开。分享成网页时，对话默认留在本机，勾选「附上对话」才会放进去。

### 在同一个地方，写了七次

宿舍里定位偏了几米，地图依然可以显示「1 个地点 · 7 条记录」。点开标记，七天的故事都在。需要分开时，点「整理同一地点」。

想把一篇日记留在相册？在分享预览里点下载图标，存当前页或全部图片，已经遮挡的内容会保持遮挡。

[查看 1.0.1 更新说明](docs/update-101.md)　·　[看看碎碎念的六种心情](docs/showcase/note-faces.gif)

## 1.0.0　从记录到分享

<p align="center">
  <a href="docs/site/01.jpg"><img src="docs/site/01.jpg" width="32%" alt="托盘里看大图，插入到光标处"></a>
  <a href="docs/site/02.jpg"><img src="docs/site/02.jpg" width="32%" alt="在吃喝总结里点开十二月，看看喝过哪几杯"></a>
  <a href="docs/site/03.jpg"><img src="docs/site/03.jpg" width="32%" alt="分享时只勾选想寄出的两句"></a>
</p>

- **边翻边选。** 照片和视频一起选。点开大图，左右滑着勾选。写到哪里，就从托盘放一张，也能一键插入剩下的。
- **从一年翻到一天。** 点吃喝总结里的月份，看那个月喝过的每一杯。找到某天，点箭头回到日历。
- **只发想发的几句。** 分享时按句或按段选。专题里每篇都能单独挑。朋友用浏览器就能读，[拆一封示例信](https://oobubbletea.github.io/mochi-diary/site/letter.html)。
- **记住常聊的那几个人。** 保存群名、成员和群里的称呼。下次选好群就能写。路上偶遇的店员，只写「店员」也可以。
- **这几天，慢慢好起来。** 身体不舒服可以先记「持续中」，每天补一笔症状。写日记时可以引用这段健康记录。

[查看完整更新与安装说明](docs/update-100.md)

## 十二月是什么颜色？

7 号是冰咖啡的焦糖色，25 号是海湾上空的粉橙色。团子从每天的照片里挑一种颜色，蘸一笔，画在日期下面。轻点相纸上的日期，就能读到那一天。

<p align="center">
  <img src="docs/showcase/photo-month.png" width="30%" alt="照片月历和手绘色块">
  <img src="docs/showcase/photo-coffee.png" width="30%" alt="12 月 7 日的冰咖啡">
  <img src="docs/showcase/photo-sunset.png" width="30%" alt="12 月 25 日的晚霞">
</p>

## 给小夏捏个头像

她养了一只橘猫，就让猫趴在她头上。给她挑一副困困的表情，脑袋里却在想面包。填上你平时叫她的小名，就能翻到一起去过的地方、喝过的茶和当时说过的话。

<p align="center">
  <img src="docs/showcase/page7.jpg" width="32%" alt="给人物挑表情、动作和配饰">
  <img src="docs/showcase/page8.jpg" width="32%" alt="在人物页翻看共同记录">
  <img src="docs/showcase/page9.jpg" width="32%" alt="两只团子贴在一起合照">
</p>

[那天的我们](docs/showcase/our-day.png)　·　[双人杯套](docs/showcase/cup-sleeve.png)　·　[饮品集章册](docs/showcase/drink-stamps.png)　·　[城市邮戳](docs/showcase/city-stamps.png)

## 再晚也给你留盏灯

<p align="center">
  <img src="docs/showcase/typing.gif" width="19%" alt="打字">
  <img src="docs/showcase/photos.gif" width="19%" alt="抱照片">
  <img src="docs/showcase/tea.gif" width="19%" alt="喝茶">
  <img src="docs/showcase/rain.gif" width="19%" alt="窗外下雨了">
  <img src="docs/showcase/lamp.gif" width="19%" alt="凌晨开灯补记">
</p>

一次选好多照片，团子会被挡住。等一等，它会从旁边探头看你。过了零点还在补昨天的日记，它就把枕边的小灯打开。

<details>
<summary>翻看节日团子和 24 枚小成就</summary>

<img src="docs/showcase/holidays.jpg" width="100%" alt="团子的节日装扮">
<img src="docs/showcase/medals.png" width="76%" alt="从第一颗字到好多普通的日子，24 枚小成就">

</details>

## 到了年底，再翻一次

哪天写了最多碎碎念？哪几个月常常开心？在年度总结里，点开年份，还能把生肖扉页存成无字壁纸。

<p align="center">
  <img src="docs/showcase/page10.jpg" width="32%" alt="年度心情">
  <img src="docs/showcase/page11.jpg" width="32%" alt="一天一格的碎碎念热力图">
  <img src="docs/showcase/page12.jpg" width="32%" alt="2027 年扉页，团子和小羊在云上睡觉">
</p>

[看完整的十二张扉页](docs/showcase/years.jpg)　·　[随便翻翻](docs/showcase/page2.jpg)　·　[照片背面](docs/update-056/04.jpg)

## 记录与备份

日记和附件保存在本机。换手机前，请在「我的 → 备份与恢复」导出完整备份 ZIP。可以把 PDF 留作纪念，恢复记录请用 ZIP。分享网页前，先检查一遍摘录、照片、日期和地点。

[使用指南](docs/features.md)　·　[备份与换机](docs/backup.md)　·　[反馈问题](https://github.com/oobubbletea/mochi-diary/issues)

---

展示使用虚构记录、应用内插画与动画。[示例照片来源](docs/features.md#拾色示例照片)

[本地构建与测试](docs/development.md)　·　[代码结构](docs/architecture.md)　·　[第三方资源](app/src/main/assets/licenses/)
