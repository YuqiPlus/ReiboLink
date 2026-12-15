# 构建与发布 ReiboLink

## 工具链

使用 JDK 25、Android SDK Platform 37.0、Build Tools 36.0.0 和仓库内的 Gradle Wrapper。设置 `JAVA_HOME` 与 `ANDROID_HOME`。Gradle 9.6.0 和 Android Gradle Plugin 9.3.0 已固定版本。最低 API 29，目标 API 36。

仓库保留了从上游发布页取得的 yt-dlp 文件，因此普通构建无需提前安装 Python、Node.js 或 FFmpeg。Android 运行时由依赖提供。替换内置核心前，核实上游发布文件和许可证，更新 [第三方说明](../THIRD_PARTY.md)、两个构建脚本中的 SHA-256 和随包声明。

## 本地开发

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintRelease
./gradlew :app:assembleDebugAndroidTest
```

Windows 使用 `gradlew.bat`。调试包的应用 ID 是 `dev.linkcatch.app`。联网测试方法见 [测试说明](testing.md)。

## 发布包

正式包的应用 ID 是 `io.github.yuqiplus.reibolink`。源码命名空间保留 `dev.linkcatch.app`。系统相册中的目录名保留 LinkCatch，以便与早期保存的内容放在一起。

### Windows 本地签名

使用 PowerShell 7。仅为新应用首次创建签名时运行第一条命令。维护现有发行版时，必须继续使用原密钥。

```powershell
.\scripts\release.ps1 -InitializeKey
.\scripts\release.ps1
```

- 默认密钥目录为 `$HOME\.android\ReiboLink`。用 `-KeyDirectory` 可指定另一个仓库外目录。脚本拒绝覆盖现有密钥。
- `ReiboLink.p12` 包含私钥。`ReiboLink.secret.xml` 使用 Windows DPAPI 保护密码，依赖生成时的计算机和用户账户。请在原账户下把密码另存至可信的密码管理器，并独立加密备份密钥。仅复制 XML 到另一台机器不能恢复密码。切勿将两者上传至仓库、Release 或问题报告。
- 脚本检查内置 yt-dlp，运行单元测试，分别构建、签名、验证 ARM64 和通用包，生成 `dist/v版本号/SHA256SUMS.txt`。已缓存依赖时可用 `-Offline`。
- 维护自己的分支时请使用独立的应用 ID、签名和项目链接，同时检查脚本中的应用 ID 校验。

### 其他系统

```bash
./gradlew :app:assembleRelease -PphoneOnly=true
# 将 app/build/outputs/apk/release/app-release-unsigned.apk 复制到独立输出目录
./gradlew :app:assembleRelease
```

第二次构建会覆盖同一路径。用 Android SDK Build Tools 的 `apksigner sign` 分别签名，用 `apksigner verify --verbose --print-certs` 验签，最后用 `zipalign -c -P 16 4` 检查对齐。私钥和口令仅保留在本地。

## 发布核对

1. 更新 `app/build.gradle` 中递增的版本号和版本名，检查 README 中的下载地址、依赖和说明。
2. 运行单元测试、Lint，验证包名、架构、签名证书和安装启动，按需复测有权访问的公开链接。
3. 为对应提交建立 `v版本号` 标签。向 GitHub Release 附加两个签名 APK 和本次的 SHA256SUMS.txt，保留同一标签下的源码与第三方组件说明。不要将安装包提交到 Git 历史。
4. 发布后检查公开页面、附件大小和 SHA-256。后续版本须保持签名一致。
