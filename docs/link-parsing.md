# 拾链分享链接解析与下载实现

适用版本 **ReiboLink 0.1.6** · 面向维护链接适配、排查下载失败的开发者

点击下表中的平台名，查看对应的链接规则和下载流程。每节示例的右栏给出单独调用 `ShareLinks.parse(输入).single().url` 的预期结果。示例使用虚构的作品编号、短码和签名，适合本地解析测试。联网下载时，请换成有权保存、公开可访问的真实作品。

| 平台 | 如何定位作品 | 如何取得媒体 |
| --- | --- | --- |
| [抖音](#抖音) | 路径或页面参数中的作品 ID | 读取分享页状态，先查图片，再查视频 |
| [小红书](#小红书) | 笔记 ID，保留访问参数 | 读取笔记数据，按资源键或候选流取文件 |
| [Instagram](#instagram) | 直接取作品码，分享码先跳转 | 轮播按选择下载，单视频交给 yt-dlp |
| [YouTube](#youtube) | 从路径、查询串或旧版片段提取视频 ID | yt-dlp 检查最高画质，多档时单选，FFmpeg 按需合并音画 |
| [哔哩哔哩](#哔哩哔哩) | BV 或 av 号加分集，`cid` 需查表 | 优先取音画合一的 MP4，失败后尝试 yt-dlp |
| [TikTok](#tiktok) | 作品 ID，短链先跳转 | 读取公开页面中的图片列表或视频源，视频可回退到 yt-dlp |
| [X](#x) | 帖子 ID 和可选的视频序号 | 使用 yt-dlp 的 Twitter 提取器 |
| [Vimeo](#vimeo) | 视频 ID，保留访问哈希 | 使用 yt-dlp，HLS 交给 FFmpeg |

还可以直接查看 [输入与分发](#输入与分发) · [图集和分集选择](#图集和分集选择) · [去重与相册](#去重与相册) · [故障排查](#故障排查) · [新增链接形式](#新增链接形式)。

## 输入与分发

**首页识别全程在本机完成。** 拾链先把不同写法转换为统一的作品地址。若只有短码，例如 `b23.tv/AbC123`，此时仍保留短链。开始下载后才会请求平台，取得最终作品 ID 和媒体地址。首页显示的链接数可能多于最后的下载记录数，一条图集记录也可能对应多张照片。

```text
点击「粘贴」或接收系统分享 → SharedText.read → 输入框
输入框文本 → ShareLinks.parse
  ├─ 抖音、小红书 → ChinaLinks.normalize
  └─ 其余六个平台 → mediaLink → 各平台规则

提交 → DownloadService → DownloadRun.save
  1. 展开短链、核对作品和分集、再次去重
  2. 读取公开页面或接口，遇到图集、轮播或多分 P 时等待确认
  3. 下载所选媒体，或调用 yt-dlp 处理视频
  4. 暂存文件 → Album.publish → Library.add
```

1. **收集文本。** [MainActivity](../app/src/main/java/dev/linkcatch/app/MainActivity.kt) 接收 `ACTION_SEND` 和 `ACTION_SEND_MULTIPLE`。点击「粘贴」时才读取剪贴板。[SharedText.read](../app/src/main/java/dev/linkcatch/app/SharedText.kt) 合并 `EXTRA_TEXT` 和 `ClipData` 中的文本、HTTP(S) 地址。纯文本中找不到网址时，再提取 HTML 中带引号的 `a href` 和 `iframe src`。不会打开其他应用提供的 `content://` 文件。
2. **切分网址。** [ShareLinks.parse](../app/src/main/java/dev/linkcatch/app/ShareLinks.kt) 最多处理 32,768 个字符，去掉常见不可见字符，修复 `https\://`、`https:\/\/`、`&amp;` 和 `\u0026` 等转义。支持省略协议的域名、`//` 开头的播放器地址，以及整体百分号编码的 HTTP(S) 网址。整体编码只解一层。普通网址保留查询串中的 `%2B`、`%3D` 等编码。
3. **限定入口。** OkHttp `HttpUrl` 负责解析。跳过带用户名、密码或非默认端口的地址。`Site.forHost` 按域名初选平台，各平台继续校验具体主机和路径。输出统一为 HTTPS。不会把任意网站查询串中嵌套的链接当成另一个分享地址。
4. **提交任务。** 首页按输入顺序合并能确定的重复作品，剩余有效链接超过 10 条就提示分批提交。混合文案里有有效链接时，只提交有效项。[DownloadService](../app/src/main/java/dev/linkcatch/app/DownloadService.kt) 对按行拼接的地址重新解析，依次调用 [DownloadRun.save](../app/src/main/java/dev/linkcatch/app/DownloadRun.kt)。因此规范化后的地址再次解析必须保持一致。

### 两种媒体处理方式

[RemoteMedia](../app/src/main/java/dev/linkcatch/app/extract/RemoteMedia.kt) 保存媒体地址、标题、是否为视频、请求头、缩略图地址和同一项的备用地址。**列表的含义决定下载方式。** 抖音、小红书和 TikTok 图集按选择逐项保存。B 站单集和 TikTok 视频的多条播放地址是同一视频的候选源，取首个成功的文件即可。Instagram 帖子有独立的图文处理逻辑。

[YtEngine](../app/src/main/java/dev/linkcatch/app/extract/yt/YtEngine.kt) 通过 youtubedl-android 调用本地 yt-dlp。`videoRequest` 禁用整份播放列表，过滤正在直播的内容，必要时合并音画。一般优先 MP4 视频与 M4A 音频，YouTube 按用户选择的分辨率下载。`completedFiles` 读取 `after_move` 写入的 `complete.txt`，只接收本次任务目录内非空、扩展名合规的视频文件。依赖版本和上游源码见 [第三方组件](../THIRD_PARTY.md)。

**无水印的实现范围。** 应用优先选择平台提供的播放源或图片资源，按平台规则排除某些带标记的版本。没有对视频逐帧修补、裁剪或抹除标识。来源文件里已有的作者标记、字幕和平台角标会保留。

### 媒体域名和备用地址

[MediaHosts](../app/src/main/java/dev/linkcatch/app/extract/MediaHosts.kt) 统一处理原生媒体提取、预览和下载。分享入口仍由各平台的链接解析器校验。下列域名只用于作品页返回的媒体，不能作为新分享入口。

| 平台 | 部分媒体域名 | 失败时的处理 |
|---|---|---|
| 抖音 | `douyinvod.com`、`zjcdn.com`、`douyincdn.com`、`idouyinvod.com`、`bytevcloudvod.com` | 逐项保留图片和视频的候选地址，视频支持备用播放线路 |
| 小红书 | `xhscdn.com`、`xhscdn.net`、`xhsrcdn.com`、`rednotecdn.com` | 原始视频地址失败后尝试符合条件的主备流 |
| 哔哩哔哩 | `bilivideo.com`、`bilivideo.cn`、`bilivideo.net`、`acgvideo.com`、`upos-hz-mirrorakam.akamaized.net` | 按当前分集依次检查主备地址 |
| TikTok | `tiktokcdn.com`、`tiktokcdn-us.com`、`tiktokcdn-eu.com`、`tiktokrow-cdn.com` | 图片和视频均可使用多个来源 |
| Instagram | `cdninstagram.com`、`fbcdn.net`、`igcdn.com`、`fbsbx.com` | 解析时过滤不支持的候选，再按宽度选取 |

域名归属参考社区维护的 [字节跳动](https://github.com/v2fly/domain-list-community/blob/master/data/bytedance)、[抖音](https://github.com/v2fly/domain-list-community/blob/master/data/douyin)、[小红书](https://github.com/v2fly/domain-list-community/blob/master/data/xiaohongshu)、[哔哩哔哩 CDN](https://github.com/v2fly/domain-list-community/blob/master/data/bilibili-cdn)、[TikTok](https://github.com/v2fly/domain-list-community/blob/master/data/tiktok)、[Instagram](https://github.com/v2fly/domain-list-community/blob/master/data/instagram) 分类及 [Instagram 媒体下载项目](https://github.com/weichin77/IG-Downloader)。应用只使用本地规则，以上列表不作为远程配置加载。

每次请求及重定向前，按所属平台校验 HTTPS、端口 443、无用户凭据、完整主机名或带点边界的子域。共享 CDN 只允许指定主机或平台专属子域。每个候选最多请求 7 次，禁止从 HTTPS 跳回 HTTP。部分国内平台原始地址中的标准 HTTP 会先升级到 HTTPS。YouTube、X、Vimeo 的视频和其他平台交给 yt-dlp 的任务由引擎管理媒体请求。

抖音、小红书和 TikTok 图片的同一项可按顺序尝试最多 6 个去重地址，抖音及小红书视频也遵循这一上限。响应失败、文件不完整或文件类型错误时清除残片再切换，首个成功文件只保存一次。取消或检测到存储不足时停止重试。测试见 [MediaHostsTest](../app/src/test/java/dev/linkcatch/app/extract/MediaHostsTest.kt)。

## 图集和分集选择

多图笔记、Instagram 轮播、多分 P 视频和 YouTube 清晰度共用 [PickRequest](../app/src/main/java/dev/linkcatch/app/Selection.kt) 和 [SelectionDialog](../app/src/main/java/dev/linkcatch/app/SelectionDialog.kt)。前三类支持多选，清晰度只能单选。只有一个选项就直接保存。设置中的「收到分享后自动解析」只代替提交操作，有多个选项时仍需用户确认。

| 阶段 | 行为 |
| --- | --- |
| 构建选项 | 每个 `PickItem` 带类型和从 1 开始的原始序号。图集默认空选。分集使用实际 P 号、标题、时长，预选链接指向的一集 |
| 等待确认 | 服务工作线程在 `awaitChoice` 等待。主线程通过 `TransferState.pick` 打开选择页。勾选集合放在请求对象中，界面重建时可继续选择。点击通知能返回应用 |
| 浏览 | 图片可看大图、前后切换。视频只预览封面。点击圆圈或分集行可改变勾选，支持全选和取消全选。没有勾选项时禁用下载按钮 |
| 提交 | 界面传回从 0 开始的列表下标，`confirm` 检查范围、去重并升序排列。即使先勾第 3 张再勾第 1 张，也会先存第 1 张 |
| 取消 | 单链接取消后不写入相册。多链接任务中「跳过此条」结束当前选择，继续下一条。取消整个任务也会唤醒等待中的工作线程 |

[PreviewLoader](../app/src/main/java/dev/linkcatch/app/PreviewLoader.kt) 在后台加载预览，优先使用平台提供的小图。平台没有小图或加载失败时，可能读取原图来生成缩略图，所以浏览预览也会消耗流量。单次响应限制为 8 MiB，解码时按需采样，位图缓存上限为 12 MiB。确认或取消后关闭预览请求并清理缓存。预览加载失败时仍可按序号选择。下载记录仅包含实际发布到相册的媒体。

## 抖音

| 输入 | 本地解析结果 |
| --- | --- |
| `https\://v.douyin.com/AbC123/` | `https://v.douyin.com/AbC123/` |
| `m.douyin.com/share/slides/7123456789123456789` | `https://www.iesdouyin.com/share/note/7123456789123456789/` |
| `www.douyin.com/search/彩虹?modal_id=7123456789123456789` | `https://www.iesdouyin.com/share/video/7123456789123456789/?modal_id=7123456789123456789` |

**定位作品。** [ChinaLinks.douyin](../app/src/main/java/dev/linkcatch/app/extract/china/ChinaLinks.kt) 优先读路径中的 10 至 22 位数字 ID。`note`、`slides` 映射到 `/share/note/`，`video`、`shipin`、`lvdetail`、`vsdetail` 映射到 `/share/video/`。这些路径可带 `/share/` 前缀。没有路径 ID 时，读取 `modal_id`、`aweme_id`、`item_id`，在 `/user/` 下还会读取 `vid`。去重后须只剩一个有效值。

**请求页面。** 抖音和小红书共用 [ChinaExtractor.extract](../app/src/main/java/dev/linkcatch/app/extract/china/ChinaExtractor.kt)。每次提取创建临时访客会话，手动处理跳转，最多请求 7 次，包含重载。每一跳重新验证平台，已确定作品 ID 后禁止切换。单页上限 4 MiB。抖音请求发出前若没有匹配的访客 Cookie，且返回页面有 `_ROUTER_DATA` 和 `itemId` 却缺少 `videoInfoRes`，最多再加载两次。解析器只读取内嵌数据，不执行网页脚本。

**选择文件。** [parseDouyin](../app/src/main/java/dev/linkcatch/app/extract/china/SharePages.kt) 在 `_ROUTER_DATA.loaderData.*.videoInfoRes.item_list` 里查找 `aweme_id` 与目标完全相同的项。即使地址是 `/share/video/`，也可能取到图集。

- 先看 `images`，为空时再看 `image_post_info.images`。每张按原顺序读取 `display_image.url_list` 或图片自身的 `url_list`，防止误存图集配乐。
- 没有图片时，将 `video.bit_rate` 按码率降序排列，再检查 `video` 自身。保留 `play_addr.url_list` 中通过校验的地址，遇到 `/aweme/v1/playwm/` 时改用 `/aweme/v1/play/`。对只包含已知参数的公开播放入口，保留作品的 `video_id`、画质等参数，追加另一条 `line` 线路和另一播放主机。签名 CDN 地址按原顺序使用。

## 小红书

| 输入 | 本地解析结果 |
| --- | --- |
| `http://xhslink.com/o/Example123` | `https://xhslink.com/o/Example123` |
| `www.xiaohongshu.com/explore/6123456789abcdef01234567?xsec_token=A%2BB%3D#top` | `https://www.xiaohongshu.com/explore/6123456789abcdef01234567?xsec_token=A%2BB%3D` |
| `www.rednote.com/en/user/profile/demo/6123456789abcdef01234567` | `https://www.xiaohongshu.com/discovery/item/6123456789abcdef01234567` |

**定位笔记。** [ChinaLinks.redNote](../app/src/main/java/dev/linkcatch/app/extract/china/ChinaLinks.kt) 保留 `xhslink.com` 和 `xhslink.cn` 的短码。长链支持 `explore`、`discovery/item`、`search_result`、`user/profile/用户/笔记`，允许 `en` 或 `zh` 前缀。取末段 16 至 32 位字母数字作为笔记 ID。原路径以 `/explore/` 开头时保留该路径，其余统一转到 `/discovery/item/`。重写路径时保留原查询串、重复参数和顺序，避免丢失 `xsec_token` 或改变签名编码。

**读取状态。** [parseRedNote](../app/src/main/java/dev/linkcatch/app/extract/china/SharePages.kt) 从 `__INITIAL_STATE__` 依次尝试 `noteData.data.noteData`、`note.noteDetailMap[id].note`，最后尝试 ID 匹配的 `noteData.data`。若笔记提供了非空 `noteId`，就要与目标一致。`type=video` 或存在视频对象且无图片时走视频分支。

- **图片。** 按 `imageList` 顺序，优先用有效的 `fileId`，否则从详情或预览图路径提取资源键。用 `ci.xiaohongshu.com/{key}?imageView2/format/jpg` 请求 JPG。无法取得有效资源键时，仅允许回退到不含 `!h5_` 的合规预览图。所得 JPG 可能经过平台转换。
- **视频。** 优先从 `video.consumer` 或 `mediaV2.consumer` 取 `originVideoKey` 或 `origin_video_key`，拼到 `sns-video-bd.xhscdn.com`。同时读取 `mediaV2.stream` 与 `media.stream`，按 H.264、H.265、AV1 顺序选择，同一编码内按高度降序。排除 `streamType` 为 259、309 或描述含 `MINI_APP` 的流，再依次检查 `masterUrl` 和 `backupUrls`。

## Instagram

| 输入 | 本地解析结果 |
| --- | --- |
| `m.instagram.com/demo/reels/A_b-c/embed/?igsh=demo` | `https://www.instagram.com/reel/A_b-c/` |
| `instagr.am/p/A_b-c/embed/captioned/` | `https://www.instagram.com/p/A_b-c/` |
| `instagram.com/share/reel/Share_123?igsh=demo` | `https://www.instagram.com/share/reel/Share_123/` |

**分享码和作品码分开处理。** [instagramLink](../app/src/main/java/dev/linkcatch/app/extract/yt/SocialLinks.kt) 支持 `p`、`tv`、`reel`、`reels`，移除作者前缀和播放器后缀，`reels` 统一为 `reel`。`/share/码` 或 `/share/类型/码` 仍需要 [YtEngine.download](../app/src/main/java/dev/linkcatch/app/extract/yt/YtEngine.kt) 请求跳转，最终地址须是可识别的 Instagram 作品页。登录页、Stories、音频页不支持。

**保存轮播。** 只有 `/p/` 会先读取最多 8 MiB 的页面。[InstagramPost.parse](../app/src/main/java/dev/linkcatch/app/extract/yt/InstagramPost.kt) 按 `code` 或 `shortcode` 精确匹配，读取 `carousel_media` 或 `edge_sidecar_to_children.edges`。轮播需完整解析 1 至 20 项，优先取宽度最大的媒体候选，并限制媒体主机为 Instagram 或 Facebook 指定的 CDN 子域。

当结果有多项时，`InstagramPost.choose` 让用户选择图片、视频或混合轮播中的项目，按原位置映射回媒体地址。视频尽量提供静态封面。单张图片直接保存。页面明确包含轮播但无法完整解析时停止，避免漏掉某项后下错序号。页面无法读取、未找到媒体或只有一个视频时，以及 Reels、TV 链接，走 yt-dlp 的单视频路径。该路径过滤带 `playlist_index` 的条目，并在保存前检查成品数量。

## YouTube

| 输入 | 本地解析结果 |
| --- | --- |
| `youtu.be/xYz_12345-6?si=demo` | `https://www.youtube.com/watch?v=xYz_12345-6` |
| `music.youtube.com/watch?list=PL123&amp;v=xYz_12345-6&t=45` | `https://www.youtube.com/watch?v=xYz_12345-6` |
| `//www.youtube-nocookie.com/embed/xYz_12345-6?start=12` | `https://www.youtube.com/watch?v=xYz_12345-6` |
| `youtube.com/attribution_link?u=%2Fwatch%3Fv%3DxYz_12345-6` | `https://www.youtube.com/watch?v=xYz_12345-6` |

[YouTubeLinks.normalize](../app/src/main/java/dev/linkcatch/app/extract/yt/YouTubeLinks.kt) 在本地提取 11 位视频 ID，字符范围为字母、数字、下划线和连字符。`youtu.be` 路径已包含 ID，可直接生成标准观看页，无需请求短链服务器。

- `watch` 和 `movie` 读取唯一的 `v` 值。`shorts`、`live`、`embed`、`v`、`e`、`watch` 也可从下一段路径取 ID。`youtube-nocookie.com` 只接受 `/embed/ID`。
- 旧移动页 `#/watch?v=…`、`#!watch?v=…` 在清除片段之前处理。`attribution_link` 的 `u`、`redirect` 的 `q` 或 `url` 只拆一层，再检查目标是否仍是允许的 YouTube 视频地址。
- 规范地址只保留 `v`。播放列表上下文、分享跟踪和起播时间都会丢弃，下载整条视频。拒绝只有列表的链接、`embed/videoseries` 和存在多个不同 `v` 的地址。`/live/ID` 可指向回放，正在直播的内容由引擎过滤。

### 清晰度选择

1. [qualityRequest](../app/src/main/java/dev/linkcatch/app/extract/yt/YouTubeQuality.kt) 用 `--dump-single-json --check-formats -f "bv*+ba/b"` 获取格式和通过检查的最高档。排序为 `res,fps,proto:https,vcodec:h264,acodec:aac`，分辨率和帧率优先。高分辨率只有 VP9 或 AV1 时也能入选。
2. `YouTubeQualities.parse` 核对视频 ID、直播状态和音视频信息。将通过检查的最高档置顶，过滤缩略图、受保护格式和缺少音轨来源的候选，按短边像素数去重并降序排列。横屏 1920 × 1080 和竖屏 1080 × 1920 都标为 1080p。
3. 多档时预选第一项，点击确认后只下载一个版本。其他档位在用户选择后检查，避免逐个发起网络请求。最高档指本次能访问的最高分辨率，原片和平台返回的格式都会影响结果。
4. `videoRequest` 用 `--load-info-json` 复用本次解析结果。所有备选格式都限定所选宽高，优先匹配适合封装的音轨，必要时交给 FFmpeg 合并。输出可为 WebM 或 MP4。档位失效时提示重新解析或另选，临时格式文件随任务目录清理。

## 哔哩哔哩

| 输入 | 本地解析结果 |
| --- | --- |
| `b23.tv/Example123?p=2&share_source=copy` | `https://b23.tv/Example123?p=2` |
| `m.bilibili.com/video/AV123/index_4.html` | `https://www.bilibili.com/video/av123?p=4` |
| `www.bilibili.com/festival/summer?bvid=BV1234567890&page=2` | `https://www.bilibili.com/video/BV1234567890?p=2` |
| `//player.bilibili.com/player.html?bvid=BV1234567890&cid=20&p=1` | `https://www.bilibili.com/video/BV1234567890?cid=20` |

**保留分集。** [BiliLinks.normalize](../app/src/main/java/dev/linkcatch/app/extract/yt/VideoLinks.kt) 识别 `b23.tv`、`bili2233.cn`、视频页、活动页和播放器。播放器优先读 `bvid`，缺少时将 `aid` 拼成 av 号。只调整 BV 或 av 前缀的大小写。分集按 `cid`、`p`、`page`、旧版 `index_N.html` 的顺序选择，要求正整数。选中的参数出现不同值时拒绝。短链展开最多访问 4 个不同的短链地址，跳转目标未带分集时沿用上一跳的分集。

**为什么要查 `cid`？** `p` 表示第几集，`cid` 是该集的内容编号。以上表最后一行为例，假设接口返回下列测试数据。

```json
{
  "pages": [
    { "page": 1, "cid": 10 },
    { "page": 2, "cid": 20 }
  ]
}
```

1. [BiliExtractor.resolve](../app/src/main/java/dev/linkcatch/app/extract/china/BiliExtractor.kt) 用 `bvid` 或 `aid` 请求 `api.bilibili.com/x/web-interface/view`，从 `data.pages` 中找到唯一匹配 `cid=20` 的项。
2. 将目标改成 `https://www.bilibili.com/video/BV1234567890?p=2`。若无法唯一匹配 `cid`，直接报错，防止误下第 1 集。
3. `parts` 复用作品信息，检查分集总数、连续 P 号和唯一的 CID。缺少完整列表时提示重试。单集直接保存，多集显示选择页。这个示例预选 P2，未指定时预选 P1。用户可以自行改选、增选或全选。
4. 确认后按 P 号依次处理。每集单独调用 `candidates`，根据 `p` 查找 `cid`，请求 `/x/player/playurl`，使用 `qn=64`、`fnval=0`、`fnver=0`、`platform=html5`。仅选单段 MP4，排除预览、付费和 DRM 标记。已知分集长度时，若返回时长短了超过 2 秒，也放弃该候选。
5. 依次尝试 `durl[0].url` 和备用地址，仅接收本平台的媒体域名。分集已确定但没有可用候选，或候选下载均失败时，再把带所选 `p` 的视频页交给 yt-dlp。每集独立发布、去重、记入历史。某一集网络失败时保留之前的成果，继续处理其余分集。

## TikTok

| 输入 | 本地解析结果 |
| --- | --- |
| `vt.tiktok.com/ZExample/?_t=demo` | `https://vt.tiktok.com/ZExample/` |
| `www.tiktok.com/player/v1/7123456789123456789?autoplay=1` | `https://www.tiktok.com/@/video/7123456789123456789/` |
| `m.tiktok.com/@demo/photo/7123456789123456789?lang=en` | `https://www.tiktok.com/@demo/photo/7123456789123456789/` |

**统一地址。** [tikTokLink](../app/src/main/java/dev/linkcatch/app/extract/yt/SocialLinks.kt) 保留 `vt.tiktok.com`、`vm.tiktok.com` 和 `/t/` 短链。支持作者作品页、`/video/`、`/photo/`、`/share/video/`、`/share/photo/`、`/embed/`、`/embed/v2/`、`/player/v1/`、`/v/ID.html`、`/trending?shareId=ID` 以及 `tiktokv.com` 的分享链接。ID 为 10 至 22 位数字。没有作者时用 `/@/`，保留末尾斜杠，部分页面缺少它时只返回空壳。

**读取作品。** [TikTokPage.extract](../app/src/main/java/dev/linkcatch/app/extract/yt/TikTokPage.kt) 最多发起 5 次页面请求，逐跳校验地址，已知 ID 后不允许换作品。页面与原生媒体下载共用本次任务的临时 Cookie。读取 `__UNIVERSAL_DATA_FOR_REHYDRATION__` 中 `__DEFAULT_SCOPE__` 下的 `webapp.video-detail`，检查 `itemInfo.itemStruct.id`、私密和内容限制标志。

- **图文。** 保留原始 `photo` 类型，请求相同 ID 的 `/video/` 页面获取完整数据。即使输入是视频链接，只要返回 `imagePost` 也按图集处理。按 `imagePost.images` 顺序为每项选择 `imageURL.urlList` 中首个合规地址。已识别图文但缺图时抛出 `TikTokPhotoException`，不改存背景音乐或视频预览。
- **视频。** 在 `video.bitrateInfo` 中优先取未标记 `HasWatermark` 的 H.264 版本，按码率降序，再补充 `playAddr`，不选 `downloadAddr`。合规候选去重后最多尝试 5 个。只有已经确认作品页，且未判定为图文时，普通解析错误或视频候选下载失败才可回退到 yt-dlp。引擎各候选格式都过滤标有 `watermarked` 的版本。

## X

| 输入 | 本地解析结果 |
| --- | --- |
| `mobile.twitter.com/demo/statuses/12345/video/2?s=46` | `https://x.com/demo/status/12345/video/2` |
| `twitter.com/i/videos/tweet/12345` | `https://x.com/i/web/status/12345` |
| `x.com/i/cards/tfw/v1/12345` | `https://x.com/i/web/status/12345` |

[xPost](../app/src/main/java/dev/linkcatch/app/extract/yt/VideoLinks.kt) 接受 `x.com`、`twitter.com` 及其 `www`、`m`、`mobile` 子域。兼容 `status`、`statuses`、`i/web/status`、`i/videos` 和卡片地址。保留真实用户名，缺少用户名或只有 `i` 时改用 `i/web`。去掉查询参数，保留正整数 `/video/N`。

[YtEngine.kt 中的 videoRequest](../app/src/main/java/dev/linkcatch/app/extract/yt/YtEngine.kt) 传入 `twitter:api=syndication`，优先下载已经包含音画的 HTTPS MP4，找不到再按通用格式选择。这里只支持含视频的帖子。`/photo/1`、纯图片下载和通用 `t.co` 短链未接入。

## Vimeo

| 输入 | 本地解析结果 |
| --- | --- |
| `vimeo.com/channels/demo/12345678?share=copy` | `https://player.vimeo.com/video/12345678` |
| `vimeo.com/showcase/123/video/12345678?h=abc123&utm_source=demo` | `https://player.vimeo.com/video/12345678?h=abc123` |
| `www.vimeo.com/12345678/abcdef1234?share=copy` | `https://vimeo.com/12345678/abcdef1234` |

[vimeoVideo](../app/src/main/java/dev/linkcatch/app/extract/yt/VideoLinks.kt) 从数字视频页、`video`、`videos`、`channels`、`groups`、`album`、`showcase` 或播放器路径取视频 ID。旧版 `moogaloop.swf` 和 `play_redirect_hls` 从 `clip_id` 取值。合集网址中必须出现单个视频 ID，不能仅凭专辑号下载。

普通视频改写为 `player.vimeo.com/video/ID`。原网址带路径哈希时保留 `vimeo.com/ID/哈希`，查询参数 `h` 也会保留。去除 `clip_id`、`share` 和 `utm_` 开头的跟踪参数。yt-dlp 遇到 HLS 时使用 `m3u8:ffmpeg`。链接携带哈希仍可能遇到访问限制或 DRM。

## 去重与相册

**去重使用平台和作品标识的组合。** [ShareLinks.identity](../app/src/main/java/dev/linkcatch/app/ShareLinks.kt) 决定哪些输入可合并，`prefer` 决定保留哪个地址。保留下来的地址仍需带下载所需的参数。

| 平台 | 判断相同作品的依据 | 需要保留的差异 |
| --- | --- | --- |
| 抖音、小红书 | 解析出的作品或笔记 ID | 抖音优先图文路径，小红书优先含非空 `xsec_token` 的地址 |
| Instagram、TikTok | Instagram 作品码或 TikTok 数字 ID | TikTok 优先图文地址，也会用带作者名的链接补全无作者视频链接 |
| YouTube | 只含 `v` 的规范网址 | 播放列表和起播时间不区分作品 |
| 哔哩哔哩 | 同一视频路径和分集 | 未指定分集与 `p=1` 合并，其他集分开。当前不会主动互换 BV 号和 av 号来去重 |
| X | `status` 后的帖子 ID 和可选视频序号 | 不同用户名可合并，`/video/2` 与 `/video/3` 分开 |
| Vimeo | 视频 ID | 同一 ID 优先保留带路径哈希或 `h` 参数的地址 |

**短链会再比一次。** 提交前，未知目标的短链按规范化网址比较，仍占用 10 条额度。联网后，`DownloadRun.save` 收到最终地址再计算标识。只有 `Album.publish` 成功后才加入本批 `saved` 集合。后续遇到相同标识就抛出 `AlreadySaved`，服务将其计为跳过。重新提交另一批时集合重建。

例如，一批中有一条 B 站短链、一条 TikTok 短链和两条对应的播放器链接。首页可以显示 4 条。若两条短链展开后分别匹配相同分集及相同 TikTok 作品 ID，最终只会生成 2 条记录，另 2 条显示为跳过。

**保存到手机相册。** [Album.publish](../app/src/main/java/dev/linkcatch/app/Album.kt) 先检查文件头，防止把 HTTP 200 返回的错误网页存进相册。图片写入 `Pictures/LinkCatch`，视频写入 `Movies/LinkCatch`。同一作品全部文件先以 `IS_PENDING=1` 写入 MediaStore，写完再逐个改为 `0`。异常时尝试删除本次已创建的条目，任务结束后清理缓存。历史只保留最近 100 条成功记录，记录中不保存原始分享文案、签名网址和访客 Cookie。

## 故障排查

| 现象 | 优先检查 | 对应代码 |
| --- | --- | --- |
| 粘贴后没有识别 | 先单独粘贴网址，检查主机、作品路径和 ID。主页、登录页、整份播放列表通常缺少作品 ID | `SharedText.read`、`ShareLinks.parse`、各平台规范化函数 |
| 短链可识别，下载时提示跳转失败 | 检查跳转是否进入登录页、其他主机、另一作品或循环。用同一作品的完整网页链接对照 | `ChinaExtractor.extract`、`BiliLinks.resolve`、`TikTokPage.extract`、`YtEngine.download` |
| 小红书长链打不开 | 比对原文中的 `xsec_token`，检查 `%2B` 等编码是否被改写，确认分享链接仍然有效 | `ChinaLinks.redNote`、`parseRedNote` |
| B 站分集不对 | 检查短链各跳的 `cid`、`p`、`page`，再核对 `pages[].cid` 和 `pages[].page` | `BiliExtractor.resolve` |
| 识别成功但缺图 | 检查页面是否返回完整图片数组、媒体主机是否通过校验，以及选择的下标是否对应原始项目 | `SharePages.kt`、`TikTokPage.kt`、`InstagramPost.kt`、`Selection.kt` |
| 视频能打开但引擎报错 | 检查公开访问、网络、直播和 DRM 状态。设置里的更新只替换 yt-dlp 核心，Kotlin 规则的变更需要重新打包 | `videoError`、`YtEngine.update` |
| 已下载但相册中没有文件 | 查文件头、可用空间、整组写入结果及 `IS_PENDING` 状态。缓存与相册副本可能同时占用空间 | `DownloadRun.download`、`identify`、`Album.publish` |

## 新增链接形式

1. **先确定最终作品。** 用同一条作品的已支持链接作对照，记录新增形式的主机、路径、必要参数以及预期的规范地址。测试数据用虚构 ID 和签名。区分仅改变外观的跟踪参数与能改变作品、分集或访问结果的参数。
2. **修改最小范围。** 新根域名需要同步检查 `Site` 和平台主机列表。已有域名的新路径通常只需修改对应平台的规范化函数。新增媒体域名只改 `MediaHosts` 对应平台，并增加跳转与拒绝相似域名的测试。不要放宽为接受任意域名。
3. **检查重复解析。** 用 `parse(原始文案)` 取得规范地址，再次调用 `parse(规范地址)`，两次结果应相同。测试同一作品的不同写法能否合并、不同分集能否保留，以及伪造域名、错误 ID、非法端口是否遭到拒绝。
4. **分层复验。** 在项目根目录运行下面的命令。单元测试覆盖文本处理、地址转换、模拟跳转、页面数据和文件类型。若改动涉及真实跳转、媒体源或相册，还需用 [设备验证步骤](testing.md#在测试设备复验) 检查公开样例。

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

| 需要验证的内容 | 测试入口 |
| --- | --- |
| 批量输入、中文文案、二次解析和去重 | [ShareLinksTest](../app/src/test/java/dev/linkcatch/app/ShareLinksTest.kt) |
| 选择顺序、空选、取消及分集预选 | [SelectionTest](../app/src/test/java/dev/linkcatch/app/SelectionTest.kt) |
| 抖音和小红书的地址、跳转和页面字段 | [ChinaLinksTest](../app/src/test/java/dev/linkcatch/app/extract/china/ChinaLinksTest.kt) · [ChinaExtractorTest](../app/src/test/java/dev/linkcatch/app/extract/china/ChinaExtractorTest.kt) |
| Instagram 与 TikTok 的地址、视频和图文 | [SocialLinksTest](../app/src/test/java/dev/linkcatch/app/extract/yt/SocialLinksTest.kt) · [TikTokPageTest](../app/src/test/java/dev/linkcatch/app/extract/yt/TikTokPageTest.kt) · [YtEngineTest](../app/src/test/java/dev/linkcatch/app/extract/yt/YtEngineTest.kt) |
| YouTube 地址与包装链接 | [YouTubeLinksTest](../app/src/test/java/dev/linkcatch/app/extract/yt/YouTubeLinksTest.kt) |
| YouTube 清晰度与选流 | [YouTubeQualityTest](../app/src/test/java/dev/linkcatch/app/extract/yt/YouTubeQualityTest.kt) |
| B 站分集、X 视频序号和 Vimeo 哈希 | [VideoLinksTest](../app/src/test/java/dev/linkcatch/app/extract/yt/VideoLinksTest.kt) · [BiliExtractorTest](../app/src/test/java/dev/linkcatch/app/extract/china/BiliExtractorTest.kt) |
| 文件头、系统分享、媒体解码和相册发布 | [FileTypeTest](../app/src/test/java/dev/linkcatch/app/FileTypeTest.kt) · [SmokeRunner](../app/src/androidTest/java/dev/linkcatch/app/SmokeRunner.kt) |
