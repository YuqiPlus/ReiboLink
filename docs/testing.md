# 测试与兼容性记录

## v0.1.6 首次公开发布

2026 年 12 月 15 日，两个正式 APK 通过签名和对齐检查。通用版在 Android API 37 的 x86_64 模拟器上完成安装、启动和首页链接输入测试。系统能查到文本分享接收入口。拒绝通知权限后，公开视频仍能保存到系统相册，读回为 720 × 1280、约 6.59 秒的 H.264 视频，含 AAC 音轨。未在实体手机上验证，也没有在正式包上重新跑完八个平台的全部样例。

## 在测试设备复验

运行根目录的 `.\build.ps1` 生成调试安装包和测试 APK。正式版与调试版的包名不同，下面的自动化测试仅使用调试版。

使用专门的测试设备并确认 adb 指向该设备。将示例中的占位符换成获授权的公开链接。

```powershell
adb install -r dist\LinkCatch-0.1.6-universal.apk
adb install -r -t app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb shell am instrument -w -e folders true dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e engine true -e links 'URL1,URL2' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e share true -e links 'URL1,URL2' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e share true -e aliases true -e links 'SHORT1,SHORT2,DIRECT1,DIRECT2' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e pick subset -e links 'GALLERY1,GALLERY2' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e pick parts -e part 2 -e links 'TWO_PART_VIDEO' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e pick quality -e auto true -e links 'YOUTUBE_VIDEO' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e pick quality -e quality 720 -e links 'YOUTUBE_VIDEO' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
adb shell am instrument -w -e pick cancel -e auto true -e links 'GALLERY1' dev.linkcatch.app.test/dev.linkcatch.app.SmokeRunner
```

`folders` 使用本地测试数据验证图片和视频的保存位置、写入和读回，并模拟写入中途取消。分别在默认设置、只更改图片目录、两种媒体共用目录并按平台分类时执行。使用空测试目录，运行后确认没有残留文件。开启分类时会保留「抖音」子文件夹。此测试不访问内容平台，也不写入下载记录。

普通测试检查引擎版本、媒体解码、存储长度及发布状态，默认清除本次测试创建的文件。`share` 测试用两条不同的短链构造分享文案，图集全选、分 P 确认默认项。`aliases` 额外提交对应作品页，检查展开后是否跳过重复作品。

`pick subset` 使用至少三张图的帖子，检查缩略图、全选与取消全选、大图切换及第 2、3 项的保存。`pick parts` 使用链接指向 P2 的两集视频，验证预选和两集分别发布。`pick cancel` 检查取消不新增记录。UI 测试会保留本次保存的文件和记录。

`pick quality` 使用有多个清晰度的 YouTube 视频，确认预选最高档并核对保存文件的实际分辨率。加上 `-e quality 720` 可验证改选 720p，测试视频需提供这一档。

## 公开发布前的测试结果

2026 年 12 月 12 日至 13 日在 Android API 37 的 x86_64 模拟器上使用公开样例验证。下表汇总各版测试结果。平台页面、访问权限和网络可能变化。

| 平台 | 下载和相册解码结果 |
| --- | --- |
| 抖音 | 图文短链的 7 张 WebP、公开视频 MP4 |
| 小红书 | 短链笔记的 4 张 JPEG、2160 × 2880 的视频笔记 MP4 |
| Instagram | 公开单图 JPEG、公开视频 MP4 |
| YouTube | 单条公开作品 MP4，另用同一条 4K 测试片验证默认 2160p 和手动 720p，相册读回分别为 3840 × 2160 和 1280 × 720，均有音轨 |
| 哔哩哔哩 | `bili2233.cn` 短链指向第 2 集，5.60 秒，720 × 960，含音轨。抽查 360p、480p 和 720p，均有左上角的作者与平台标记 |
| TikTok | `vt.tiktok.com` 短链，12.19 秒，720 × 1280，含音轨。抽查 8 帧，未见平台水印。另实测单图和五图帖子共 6 张 JPEG |
| X | 公开帖子，3.18 秒，1280 × 720，含音轨 |
| Vimeo | 公开作品，185.92 秒，1920 × 1080，含音轨。另一条受保护的样例无法下载 |

两条图文分享文案还通过了实际接收页面与前台服务测试，重复的 Markdown 链接被去重，下载历史生成 2 条，共 11 张图。测试链接、原图和账户信息均不随应用分发。此版本没有经过实体手机测试。

0.1.1 也测试了同时分享哔哩哔哩和 TikTok 短链。输入含转义的协议分隔符、中文标点和重复的 Markdown 链接。应用识别并保存了两条视频，文件 SHA-256 分别与单独下载时一致。

0.1.2 用上述两条视频的嵌入链接复测，保存文件的 SHA-256 分别与短链一致。哔哩哔哩播放器同时给出第 2 集的 `cid` 和 `p=1` 时正确保存第 2 集。把两个短链和两个嵌入链接同时分享给拾链，最终只有 2 条下载记录和 2 个视频。另复测了抖音和小红书图集、Instagram 嵌入帖、YouTube 隐私增强嵌入链接、旧版移动 Twitter 帖子和 Vimeo 播放器链接。其余地址形式主要通过本地测试验证。

0.1.3 在模拟器上实测两条图集分别有 7 张和 4 张，各勾选第 2、3 张，只保存了 4 张。另测了 TikTok 五图选两张、Instagram 三项轮播选两个视频、哔哩哔哩默认 P2 后改选两集，以及取消、跳过和自动解析。Instagram 样例的两段视频均无音轨。

## 0.1.5 媒体域名与备用线路

- 补充抖音 `zjcdn.com` 等视频和图片分发域名，同步扩展小红书、哔哩哔哩、TikTok 和 Instagram 的媒体地址支持。原生解析、预览和下载按平台使用同一套域名规则，每次跳转前重新检查目标。
- 抖音视频优先尝试作品页提供的地址，符合条件的播放入口可切换线路。抖音、小红书、TikTok 的图片和小红书视频也会保留可用的备用地址。每个选中项目只发布一份文件。
- 使用公开抖音视频在电脑上验证了主地址和两个备用入口，均得到 720 × 1280、约 6.59 秒的 H.264 / AAC 视频。实际命中 `douyinvod.com`，跳转到 `zjcdn.com` 的场景通过模拟响应验证。

- 0.1.5 通用包在 Android 模拟器实测 5 条链接，共 14 个文件。抖音视频、7 张抖音图片、4 张小红书图片、B 站 P2 和 TikTok 视频均通过相册读回和解码检查。

## 0.1.4 选择 YouTube 清晰度

[查看清晰度选择界面](../screenshots/youtube-quality.png)

- 普通视频和 Shorts 都会先检查最高可用画质。有多档时按分辨率从高到低列出，默认选中最高档。点其他档位可切换，再点底部下载按钮。只有一档时直接保存。
- 画质取决于本次能访问的视频流。所选档位失效时会提示重新解析，不会自动降档。最高档可能使用 VP9 或 AV1 编码，部分手机的相册播放器可能无法播放。

## 0.1.3 选择图片与分集

- **抖音、小红书、TikTok 和 Instagram** 多项作品会显示缩略图，默认空选。点图片可查看大图、前后切换和勾选，也可以点右上角的圆圈或「全选」。Instagram 轮播中的视频显示封面。点「下载所选」后按原帖顺序保存。
- **哔哩哔哩** 多分 P 视频会显示分集标题和时长。默认勾选链接指定的分集，未指定时勾选 P1。点分集行即可改选、增选，也可以全选。每集单独保存并写一条下载记录。
- **批量处理** 按链接顺序依次弹出选择页。点「跳过此条」可继续下一条。单条任务点「取消」不会保存任何所选内容。在后台等待选择时，可点通知返回应用。
- **自动解析** 设置中的「收到分享后自动解析」默认关闭。打开后收到系统分享即开始解析，多项作品仍需确认。预览会消耗流量，平台未提供缩略图时可能要读取原图生成预览，预览本身不写入相册。
