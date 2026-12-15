# 第三方组件与源码对应关系

ReiboLink 自有代码采用 [GPL-3.0-only](LICENSE)。第三方项目保留各自的许可证、版权和声明。安装包的「设置 → 开源组件」可查看随包文本，安装包解压后见 `assets/licenses/`。平台名称和图标仅用于识别链接来源。

## 下载引擎与原生运行环境

| 组件 | 对应源码和构建文件 | 随包声明 |
| --- | --- | --- |
| youtubedl-android 0.18.1 | [源码标签](https://github.com/yausername/youtubedl-android/tree/0.18.1) · [library](https://github.com/yausername/youtubedl-android/tree/0.18.1/library) · [common](https://github.com/yausername/youtubedl-android/tree/0.18.1/common) · [ffmpeg](https://github.com/yausername/youtubedl-android/tree/0.18.1/ffmpeg) | [GPL v3](app/src/main/assets/licenses/GPL-3.0.txt) |
| yt-dlp 2026.12.06 | [源码](https://github.com/yt-dlp/yt-dlp/tree/2026.12.06) · [上游发行版](https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.06) | [Unlicense](app/src/main/assets/licenses/Unlicense.txt) · [上游声明](app/src/main/assets/licenses/yt-dlp.txt) |
| yt-dlp EJS 0.9.0 | [源码与构建脚本](https://github.com/yt-dlp/ejs/tree/0.9.0) · [Meriyah](https://github.com/meriyah/meriyah) · [Astring](https://github.com/davidbonnet/astring) | [Unlicense](app/src/main/assets/licenses/Unlicense.txt) · 解析器和生成器声明见 yt-dlp 上游声明 |
| FFmpeg、ffprobe 7.1.1 | [FFmpeg n7.1.1](https://github.com/FFmpeg/FFmpeg/tree/n7.1.1) · [Android 构建方法](https://github.com/yausername/youtubedl-android/blob/0.18.1/BUILD_FFMPEG.md) | [FFmpeg 许可说明](app/src/main/assets/licenses/FFmpeg.txt) · [GPL v3](app/src/main/assets/licenses/GPL-3.0.txt) |
| Python 3.12.11 | [CPython](https://github.com/python/cpython/tree/v3.12.11) · [Android 构建方法](https://github.com/yausername/youtubedl-android/blob/0.18.1/BUILD_PYTHON.md) | [Python 声明](app/src/main/assets/licenses/Python.txt) |
| QuickJS 2025-04-26 | [上游源码](https://bellard.org/quickjs/quickjs-2025-04-26.tar.xz) · [Android 集成变更](https://github.com/yausername/youtubedl-android/pull/338) | [MIT](app/src/main/assets/licenses/QuickJS.txt) |

### 内置核心

仓库内的 [ytdlp](app/src/main/res/raw/ytdlp) 为未经修改的 [官方 Python zipimport 发行文件](https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.06/yt-dlp)，包含 `yt_dlp` 与 `yt_dlp_ejs`。文件 SHA-256 为 `72dc239eb5d7706361f166198753981d5353ef2d44672d0a5034a57ce595b26d`。上游的第三方声明也涵盖其他发行形式，其中列出的组件不一定全部出现在 Android 包中。手动更新引擎后，设备上使用的版本可能与仓库不同。

### Android 原生库

原生二进制由 Maven Central 的 `io.github.junkfood02.youtubedl-android` 模块提供，项目未改动其内容。对应的封装和预编译文件见上表的 library 与 ffmpeg 模块。其 Python 和 FFmpeg 环境包含多种编解码、加密、压缩与系统兼容库。完整文件名、架构和哈希见 [原生库清单](docs/native-libraries.md)。

构建配方及各库上游源码可从 [Termux Packages](https://github.com/termux/termux-packages/tree/master/packages) 查询，例如 [FFmpeg](https://github.com/termux/termux-packages/tree/master/packages/ffmpeg)、[Python](https://github.com/termux/termux-packages/tree/master/packages/python)、[x264](https://code.videolan.org/videolan/x264)、[x265](https://bitbucket.org/multicoreware/x265_git)、[libvpx](https://chromium.googlesource.com/webm/libvpx/)、[Opus](https://github.com/xiph/opus)、[OpenSSL](https://github.com/openssl/openssl) 和 [SQLite](https://sqlite.org/src/)。Termux 当前配方会变动，不能作为上游预编译包全部传递依赖的精确版本锁。项目按版本固定 Android 封装，未自行重编这些库。

## JVM 与 Android 依赖

[应用构建文件](app/build.gradle) 固定直接依赖，[解析后的依赖清单](docs/dependencies.txt) 列出本次发布的运行时和单元测试组件。以下库主要采用 [Apache 2.0](app/src/main/assets/licenses/Apache-2.0.txt)。

- [OkHttp 4.12.0](https://github.com/square/okhttp/tree/parent-4.12.0) 与 [Okio 3.6.0](https://github.com/square/okio/tree/3.6.0)。
- [Kotlin 2.2.10](https://github.com/JetBrains/kotlin/tree/v2.2.10)、[JetBrains Annotations](https://github.com/JetBrains/java-annotations) 及 [AndroidX](https://android.googlesource.com/platform/frameworks/support/)。
- [Jackson Databind](https://github.com/FasterXML/jackson-databind)、[Jackson Core](https://github.com/FasterXML/jackson-core)、[Jackson Annotations](https://github.com/FasterXML/jackson-annotations) 均为 2.11.1。
- [Apache Commons IO 2.5](https://github.com/apache/commons-io) 及 [Commons Compress 1.12](https://github.com/apache/commons-compress)。

构建工具包括 [Gradle](https://github.com/gradle/gradle) 与 [Android Gradle Plugin](https://android.googlesource.com/platform/tools/base/)。仅测试使用 [JUnit 4.13.2](https://github.com/junit-team/junit4/tree/r4.13.2)、[Hamcrest 1.3](https://github.com/hamcrest/JavaHamcrest) 和 [JSON-java 20240303](https://github.com/stleary/JSON-java/tree/20240303)。

## 调研资料

[README 的参考项目](README.md#解析规则参考) 列出抖音、小红书和媒体域名适配过程中参考过的仓库。实现细节和分类来源见 [链接适配文档](docs/link-parsing.md)。
