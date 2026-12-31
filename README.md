# ReiboLink · 拾链

在 Android 上从分享文案保存图片和视频。将作品分享给「拾链」，或粘贴包含链接的整段文字。解析、选择和音视频合并都在设备上完成，无需自建服务器。

[**下载 Android 手机版**](https://github.com/YuqiPlus/ReiboLink/releases/download/v0.1.6/ReiboLink-0.1.6-arm64.apk) · [全部版本与校验文件](https://github.com/YuqiPlus/ReiboLink/releases) · [链接适配文档](docs/link-parsing.md) · [反馈问题](https://github.com/YuqiPlus/ReiboLink/issues)

<p align="center">
  <img src="screenshots/home.png" alt="拾链首页和分享链接输入框" width="280">
  &nbsp;
  <img src="screenshots/youtube-quality.png" alt="YouTube 清晰度列表，默认选中 2160p" width="280">
</p>

## 安装

支持 **Android 10 及以上**，需要 64 位系统。安装包由本项目独立签名。

| v0.1.6 | 适用设备 |
| --- | --- |
| [ARM64 手机版](https://github.com/YuqiPlus/ReiboLink/releases/download/v0.1.6/ReiboLink-0.1.6-arm64.apk) | 大多数安卓手机和平板 |
| [通用版](https://github.com/YuqiPlus/ReiboLink/releases/download/v0.1.6/ReiboLink-0.1.6-universal.apk) | ARM64 手机和 x86_64 模拟器 |

两个版本功能相同，任选其一。可用 [SHA256SUMS.txt](https://github.com/YuqiPlus/ReiboLink/releases/download/v0.1.6/SHA256SUMS.txt) 校验文件。公开版包名为 `io.github.yuqiplus.reibolink`。早期调试版 `dev.linkcatch.app` 可以保留，两个版本的本地历史与设置相互独立。

<details>
<summary>查看签名证书指纹和校验方法</summary>

签名证书 SHA-256 为 `9df51d93189017f9a444d801856c056768094c29336a70b461b104674fd108b0`。它用于核对签名人，与每个 APK 文件的 SHA-256 不同。

```powershell
Get-FileHash .\ReiboLink-0.1.6-arm64.apk -Algorithm SHA256
apksigner verify --print-certs .\ReiboLink-0.1.6-arm64.apk
```

</details>

## 使用

1. 从原应用的系统分享菜单选择「拾链」，或在拾链首页点「粘贴」。支持一次处理最多 10 条不同链接。
2. 点「解析并下载」。图集可放大预览、勾选或全选。B 站默认勾选链接指定的分 P。YouTube 有多档画质时默认选中已检查的最高可用档，只有一档时直接保存。
3. 在「最近下载」查看结果。默认情况下，图片存入 `Pictures/LinkCatch`，视频存入 `Movies/LinkCatch`，可在相册中查看。每个分 P 独立保存。

设置中可开启「收到分享后自动解析」，需要选择的内容仍会等待确认。Android 13 及以上可允许通知，方便从后台查看进度或返回选择页。

### 更改保存位置（源码版）

打开「设置 → 保存位置」，点图片或视频旁的「更改」分别选择文件夹。也可以点「图片和视频使用同一文件夹」，一次设置两种文件的保存位置。请在系统文件选择器中确认授权。如果某个目录无法选择，可以在其中新建子文件夹再选择。

开启「按平台创建子文件夹」后，图片和视频会分别存入对应目录下的「抖音」「小红书」「YouTube」等子文件夹。点「恢复默认」会还原两个相册目录并关闭按平台分类。更改只影响新下载的文件，不会移动已有文件。

自定义文件夹中的内容可能不会在系统相册中显示。拾链会保留所选目录的读写授权。切换目录后，旧目录仍有下载记录时会保留读取权限，以便查看和分享。若目录已移动或授权失效，请重新选择保存位置。

## 支持的平台

| 平台 | 常见链接与功能 |
| --- | --- |
| 抖音 | 短链、视频、图文、移动分享页和含作品编号的搜索页。支持图片多选和视频备用线路 |
| 小红书 | 短链、单篇笔记、视频和图集。请保留分享文案中的完整链接参数 |
| Instagram | 单图、轮播、Reels 和嵌入帖。轮播可混选图片和视频 |
| YouTube | 普通视频、短链、Shorts、已结束的直播回放、嵌入页。可选清晰度，按需合并音画 |
| 哔哩哔哩 | BV、av、短链、播放器和多分 P。可改选分集或一次保存多集 |
| TikTok | 视频、图文、短链、移动分享页和播放器 |
| X / Twitter | 含视频的公开帖子，可保留链接指定的视频序号 |
| Vimeo | 作品页、播放器及频道、专辑、展示页中的单条视频 |

查看 [八个平台的解析规则与示例](docs/link-parsing.md) 和 [测试记录](docs/testing.md)。识别出链接后，实际可下载的格式和清晰度取决于平台返回的媒体、地区和网络。部分设备的相册播放器无法解码 VP9 或 AV1。

**使用范围**　仅保存自己拥有或获授权使用的公开内容。拾链优先选择平台提供的无水印版本，保留已经嵌入画面的标记。暂不支持需要登录、付费、DRM、正在直播的内容或整份播放列表。动图或实况照片可能只保存静态图。

## 隐私与存储

- 点「粘贴」才会读取剪贴板。原生解析与下载引擎会直接访问内容平台和媒体服务器。预览图片也会消耗流量。
- 最近下载在本地保留最多 100 条成功记录，包含标题、平台、时间和文件信息。清空记录不会删除已下载的文件。
- 下载和合并需要临时空间。首次运行 yt-dlp 时会解压运行环境。设置中的手动更新会访问 GitHub 并核对上游文件 SHA-256，更新范围仅限 yt-dlp。

## 从源码构建

项目使用 Kotlin 与 Android 原生界面。安装 JDK 25、Android SDK Platform 37.0 和 Build Tools 36.0.0，设置 `JAVA_HOME`、`ANDROID_HOME`。首次构建需访问 Google Maven 和 Maven Central。

```bash
git clone https://github.com/YuqiPlus/ReiboLink.git
cd ReiboLink
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。Windows 可运行 `.\build.ps1 -PhoneOnly` 构建 ARM64，或运行 `.\build.ps1` 构建通用调试包和测试包。发布构建与签名见 [构建说明](docs/release.md)。

## 开源依赖与致谢

### 应用与下载引擎

| 项目 | 使用方式 |
| --- | --- |
| [youtubedl-android](https://github.com/yausername/youtubedl-android/tree/0.18.1) | 0.18.1 的 library、common、ffmpeg 模块，负责 Android 上的引擎调用与原生运行环境 |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.06) · [EJS](https://github.com/yt-dlp/ejs/tree/0.9.0) | 内置官方 yt-dlp 2026.12.06 发行文件和其中的 EJS 0.9.0，用于媒体提取与选流 |
| [Meriyah](https://github.com/meriyah/meriyah) · [Astring](https://github.com/davidbonnet/astring) | EJS 使用的 JavaScript 解析器和代码生成器 |
| [FFmpeg](https://github.com/FFmpeg/FFmpeg/tree/n7.1.1) · [Termux Packages](https://github.com/termux/termux-packages) | Android 封装中的 FFmpeg 7.1.1、ffprobe 和相关原生库，用于合并与探测 |
| [CPython](https://github.com/python/cpython/tree/v3.12.11) · [QuickJS](https://github.com/bellard/quickjs) | Android 封装中的 Python 3.12.11 与 QuickJS 2025-04-26 运行环境 |
| [OkHttp](https://github.com/square/okhttp/tree/parent-4.12.0) · [Okio](https://github.com/square/okio/tree/3.6.0) | HTTP 请求、媒体流与文件读写，分别使用 4.12.0 和 3.6.0 |
| [Kotlin](https://github.com/JetBrains/kotlin) · [JetBrains Annotations](https://github.com/JetBrains/java-annotations) · [AndroidX](https://github.com/androidx/androidx) | Kotlin 标准库、注解和 Android 兼容组件 |
| [Guava](https://github.com/google/guava) | AndroidX 间接引入的 ListenableFuture 接口 |
| [Jackson Databind](https://github.com/FasterXML/jackson-databind) · [Core](https://github.com/FasterXML/jackson-core) · [Annotations](https://github.com/FasterXML/jackson-annotations) | 下载引擎封装间接引入的 JSON 依赖 |
| [Apache Commons IO](https://github.com/apache/commons-io) · [Commons Compress](https://github.com/apache/commons-compress) | 下载引擎封装间接引入的文件与压缩包处理库 |

### 构建与测试

使用 [Gradle 9.6.0](https://github.com/gradle/gradle) 和 [Android Gradle Plugin 9.3.0](https://android.googlesource.com/platform/tools/base/) 构建。单元测试使用 [JUnit 4](https://github.com/junit-team/junit4)、[Hamcrest](https://github.com/hamcrest/JavaHamcrest) 和 [JSON-java](https://github.com/stleary/JSON-java)。真机或模拟器测试使用 Android Instrumentation。

### 解析规则参考

- 抖音分享页参考 [Douyin Video Parser](https://github.com/ldsoy/douyin-video-parser)。
- 小红书笔记结构与字段参考 [XHS-Downloader](https://github.com/JoeanAmier/XHS-Downloader)、[HIKARI_BOT_NEO](https://github.com/higashitaniyume/HIKARI_BOT_NEO/blob/main/docs/xiaohongshu-parser-principles.md) 和 [media-parser](https://github.com/ucmao/media-parser/blob/main/docs/parsers/xiaohongshu.md)。
- 媒体域名参考 [domain-list-community](https://github.com/v2fly/domain-list-community) 和 [IG-Downloader](https://github.com/weichin77/IG-Downloader)。应用使用本地规则，不加载远程域名配置。

这些资料用于调研，分享页解析由项目内 Kotlin 代码实现。另见 [第三方源码与许可说明](THIRD_PARTY.md)、[Gradle 依赖版本](docs/dependencies.txt)、[原生库清单](docs/native-libraries.md) 和 [随包许可文本](app/src/main/assets/licenses)。

## 参与项目

欢迎通过 [Issues](https://github.com/YuqiPlus/ReiboLink/issues) 报告失效链接或提交 Pull Request。请提供应用版本、Android 版本、平台、复现步骤和错误提示。公开反馈前请移除私有链接、签名参数、Cookie 和个人信息。新增链接形式时，请补充正常输入和应拒绝输入的测试。

## 许可

© 2026 YuqiPlus。项目自有代码以 [GNU GPL v3.0](LICENSE)（`GPL-3.0-only`）发布。各第三方组件遵循各自的许可证。平台名称和标识归各自权利人所有，本项目与这些平台无隶属关系。
