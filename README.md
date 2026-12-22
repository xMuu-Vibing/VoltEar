# VoltEar

VoltEar 是一款基于 Compose Multiplatform 的设备诊断与数据记录工具，面向通过 USB MIDI 连接的酷态科移动电源。它通过共享的 `:shared` 模块支持 Android（`:app`）与 Web/Wasm 两个目标平台，将协议数据解析并展示为设备信息、电池状态、异常记录与历史快照。

## 它能做什么

- 自动发现支持双向 MIDI 通信的设备，并建立连接
- 读取型号、产品信息、固件版本和硬件版本
- 展示电压、电流、SOC、SOH、循环次数和温度
- 读取电芯电压、电池编码、生产时间和设备时间
- 解析异常记录，便于定位设备状态和通信问题
- 保存连接快照，支持导出 JSON、Markdown 和文本摘要
- 记录带时间戳的协议收发日志，支持导出以便调试和问题复现
- 在 Android 端通过 USB MIDI 设备接入通知自动响应设备连接

VoltEar 通过 Android MIDI API 或浏览器 Web MIDI API 收发厂商 SysEx 数据。应用不会替代设备固件，但在连接与全量查询时会发送 `0x56` 指令校准设备内部 RTC 时间戳；其余操作主要用于监测、读取和记录。

## 使用条件

- Android 端需要设备支持 USB host，系统版本为 Android 7.0（API 24）或更高
- Web/Wasm 端需要使用支持 Web MIDI API 的桌面浏览器（如 Chromium 内核浏览器）
- 目标设备需要通过 USB 暴露双向 MIDI 接口
- 当前协议适配面向酷态科移动电源，设备识别会优先匹配 CH9347 相关接口

连接设备后打开 VoltEar，应用会自动扫描 MIDI 设备。进入设备页后可以查看实时数据、刷新查询、查看历史快照和导出记录。

## 技术栈

- Kotlin 2.5.0（Compose Multiplatform 多平台架构：`:shared` + `:app` + Web/Wasm）
- Compose Multiplatform 1.13.0
- Miuix KMP 0.9.5-rc06（`miuix-ui`、`miuix-icons-symbol`）
- `kotlinx-coroutines` 1.10.2、`kotlinx-datetime` 0.7.1
- AndroidX Core KTX 1.13.1、Activity Compose 1.13.0、Lifecycle Runtime KTX 2.8.7
- Android Gradle Plugin 9.5.3、Gradle Wrapper 9.6.0
- Android `compileSdk` 37（`minorApiLevel` 2），`minSdk` 24，`targetSdk` 36
- Java/Kotlin JVM target 11

## 构建与测试

项目使用 Gradle Kotlin DSL、版本目录（`gradle/libs.versions.toml`）以及内置 Gradle Wrapper（`./gradlew`）。需要 JDK 17 或更高版本、Android SDK（Android 构建）以及可用的网络连接来下载依赖。

运行共享模块单元测试：

```bash
./gradlew :shared:testAndroidHostTest
```

构建 Web/Wasm 发行产物：

```bash
./gradlew :shared:wasmJsBrowserDistribution
```

构建 Android Debug APK：

```bash
./gradlew :app:assembleDebug
```

构建 Android Release APK：

```bash
./gradlew :app:assembleRelease
```

Android APK 输出目录为 `app/build/outputs/apk/`，Web/Wasm 输出目录为 `shared/build/dist/wasmJs/productionExecutable/`。仓库没有提交签名密钥，Release 签名应通过本地安全配置或 CI Secrets 注入。

## 项目结构

- `gradle/libs.versions.toml` 版本目录，统一管理应用版本号、SDK 与依赖版本
- `gradle/wrapper/`、`gradlew`、`gradlew.bat` Gradle 9.6.0 Wrapper
- `shared/src/commonMain` 跨平台协议解析、会话状态机、快照模型、平台抽象与 Miuix 界面
- `shared/src/androidMain` Android USB-MIDI 传输与平台服务（快照持久化、分享导出、返回键处理）
- `shared/src/wasmJsMain` Web MIDI 传输、Web 平台服务（`localStorage`、文件下载）与 `index.html` 入口
- `shared/src/commonTest` 协议与快照模型的跨平台单元测试
- `app/src/main/java/dev/bot/ineffa/voltear/CmpActivity.kt` Android 唯一启动入口（挂载 `VoltEarApp`）
- `app/src/main/res` Android 资源、主题、文件共享路径和收紧后的 USB MIDI 设备过滤器
- `app/build.gradle.kts` / `shared/build.gradle.kts` 构建配置（含由 `libs.versions.toml` 自动生成 `AppInfo.kt` 的 `generateAppInfo` 任务）
- `.github/workflows` CI、Snapshot 与 Release 工作流

## CI 与发布

CI 工作流分 `android` 与 `wasm` 两个并行任务且不读取签名 Secrets：`android` 使用单次 `./gradlew` 执行 `:shared:testAndroidHostTest` 和未签名的 `:app:assembleRelease`；`wasm` 在 Pull Request 仅验证 `:shared:compileKotlinWasmJs`，推送 `main` 时构建完整的 `:shared:wasmJsBrowserDistribution`。Snapshot 工作流与打 `v*` tag 的 Release 工作流才会读取签名材料构建签名 APK；Release 工作流会在构建前校验 tag 版本与 `gradle/libs.versions.toml` 中的 `app-version-name` 是否一致。

推荐将以下内容配置为 GitHub Actions Secrets：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

签名文件只在 Runner 临时目录中解码，构建结束后删除。

## 许可

本项目基于 [Apache License 2.0](LICENSE) 开源。第三方依赖许可证文本位于 `app/src/main/assets/licenses/`，并在应用内「关于 → 第三方许可」页面提供完整正文查看。
