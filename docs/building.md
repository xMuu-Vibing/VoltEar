# 构建与发布指南

本文档说明 VoltEar 的本地环境要求、构建测试命令、技术栈、模块结构以及 CI / 发布流程。

## 环境要求

- JDK 17 或更高版本
- Android SDK（构建 Android 目标时需要；项目使用 `compileSdk 37` / `minorApiLevel 2`、`minSdk 24`、`targetSdk 36`）
- 可用的网络连接（用于首次下载 Gradle 与依赖）

项目内置 Gradle 9.6.0 Wrapper（`./gradlew`）与版本目录（`gradle/libs.versions.toml`），无需全局安装 Gradle。

## 构建与测试

运行共享模块跨平台单元测试：

```bash
./gradlew :shared:testAndroidHostTest
```

编译 Web/Wasm 目标或生成生产发行产物：

```bash
./gradlew :shared:compileKotlinWasmJs
./gradlew :shared:wasmJsBrowserDistribution
```

构建 Android Debug APK：

```bash
./gradlew :app:assembleDebug
```

构建 Android Release APK（含 R8 压缩混淆与 `lintVitalRelease`）：

```bash
./gradlew :app:assembleRelease
```

输出产物路径：

- Android APK：`app/build/outputs/apk/`
- Web/Wasm 发行包：`shared/build/dist/wasmJs/productionExecutable/`

仓库没有提交签名密钥，Release 签名应通过本地安全配置（环境变量 `ANDROID_KEYSTORE_FILE`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`）或 CI Secrets 注入。

## 技术栈

- Kotlin 2.5.0（Compose Multiplatform 多平台架构：`:shared` + `:app` + Web/Wasm）
- Compose Multiplatform 1.13.0
- Miuix KMP 0.9.5-rc06（`miuix-ui`、`miuix-icons-symbol`）
- `kotlinx-coroutines` 1.10.2、`kotlinx-datetime` 0.7.1
- AndroidX Core KTX 1.13.1、Activity Compose 1.13.0、Lifecycle Runtime KTX 2.8.7
- Android Gradle Plugin 9.5.3、Gradle Wrapper 9.6.0
- Android `compileSdk` 37（`minorApiLevel` 2）、`minSdk` 24、`targetSdk` 36
- Java/Kotlin JVM target 11

## 项目结构

- `gradle/libs.versions.toml` 版本目录，统一管理应用版本号、SDK 与依赖版本
- `gradle/wrapper/`、`gradlew`、`gradlew.bat` Gradle 9.6.0 Wrapper
- `shared/src/commonMain` 跨平台协议解析、会话状态机、快照模型、平台抽象、内嵌第三方许可正文与 Miuix 界面
- `shared/src/androidMain` Android USB-MIDI 传输与平台服务（快照持久化、分享导出、返回键处理）
- `shared/src/wasmJsMain` Web MIDI 传输、Web 平台服务（`localStorage`、文件下载）与 `index.html` 入口
- `shared/src/commonTest` 协议、会话状态机、快照模型与 UI 状态的跨平台单元测试
- `app/src/main/java/dev/bot/ineffa/voltear/CmpActivity.kt` Android 唯一启动入口（挂载 `VoltEarApp`）
- `app/src/main/res` Android 资源、主题、文件共享路径和 USB MIDI 设备过滤器
- `app/build.gradle.kts` / `shared/build.gradle.kts` 构建配置（含由 `libs.versions.toml` 自动生成 `AppInfo.kt` 的 `generateAppInfo` 任务）
- `.github/workflows` CI、Snapshot 与 Release 工作流

## CI 与发布

- **CI（`.github/workflows/ci.yml`）**：分为 `android` 与 `wasm` 两个并行任务，不读取签名 Secrets；新推送会自动取消同一 PR 的旧运行。
  - `android`：单次 `./gradlew --no-daemon :shared:testAndroidHostTest :app:assembleRelease`（覆盖单测、R8 与 `lintVitalRelease`）。
  - `wasm`：Pull Request 阶段仅验证 `./gradlew --no-daemon :shared:compileKotlinWasmJs`，推送 `main` 时构建完整的 `./gradlew --no-daemon :shared:wasmJsBrowserDistribution`。
- **Snapshot（`.github/workflows/snapshot.yml`）**：推送 `main` 时构建签名快照 APK 并上传为 Artifact（保留 14 天）。
- **Release（`.github/workflows/release.yml`）**：推送 `v*` tag 时先校验 tag 与 `gradle/libs.versions.toml` 中的 `app-version-name` 一致，再并行构建签名 APK（`VoltEar_<version>.apk`）与 Web/Wasm 静态包（`VoltEar_web_<version>.tar.gz`，排除 `*.map` 并为 `shared.js` 附加 `?v=<version>`），最后统一发布到 GitHub Release；含 `-` 的 tag 自动标记为 prerelease。
- **GitHub Pages（`.github/workflows/pages.yml`）**：在 `main` 推送、Release 变更、`Release` 工作流成功完成或手动触发时，将最新正式（非 prerelease）Release 的 Web 包部署到站点根路径 `/`，同时将最新 `main` 构建部署到 `/snapshot/`（标题标记为 `VoltEar (Snapshot)`，并附加 `?v=<short_sha>` 防缓存）。在尚无正式 Web 产物前，根目录会自动跳转至 `/snapshot/`。启用前需将仓库设为公开，并在 GitHub 仓库 `Settings → Pages → Source` 中选择 **GitHub Actions**。

推荐配置以下 GitHub Actions Secrets：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

签名文件只在 Runner 临时目录中解码，构建结束后删除。

## 相关文档

- [协议同步与更新流程](protocol-sync.md)
