# VoltEar

VoltEar 是一款 Android 设备诊断与数据记录工具，面向通过 USB MIDI 连接的酷态科移动电源。它把移动电源的协议数据读出来，用更容易查看的界面展示设备信息、电池状态和历史快照。

## 它能做什么

- 自动发现支持双向 MIDI 通信的设备，并建立连接
- 读取型号、产品信息、固件版本和硬件版本
- 展示电压、电流、SOC、SOH、循环次数和温度
- 读取电芯电压、电池编码、生产时间和设备时间
- 解析异常记录，便于定位设备状态和通信问题
- 保存连接快照，支持导出 JSON、Markdown 和文本摘要
- 记录协议收发日志，方便调试和问题复现
- 通过 USB 设备接入通知自动响应设备连接

VoltEar 通过 Android MIDI API 收发厂商 SysEx 数据。应用不会替代设备固件，也不会在后台修改设备配置，主要用途是监测、读取和记录。

## 使用条件

- Android 设备需要支持 USB host
- 目标设备需要通过 USB 暴露双向 MIDI 接口
- 当前协议适配面向酷态科移动电源，设备识别会优先匹配 CH9347 相关接口
- Android 7.0（API 24）或更高版本

连接设备后打开 VoltEar，应用会自动扫描 MIDI 设备。进入设备页后可以查看实时数据、刷新查询、查看历史快照和导出记录。

## 技术栈

- Kotlin
- Jetpack Compose / Compose Multiplatform 1.12.2
- MIUIX KMP UI 与图标库
- AndroidX Core KTX、Activity Compose、Lifecycle Runtime
- Android SDK 37，minSdk 24，targetSdk 36
- Java/Kotlin JVM target 11

## 构建

项目使用 Gradle Kotlin DSL。需要 JDK 11 或更高版本、Android SDK 和可用的网络连接来下载依赖。

```bash
gradle assembleDebug
```

构建 Release APK：

```bash
gradle assembleRelease
```

输出目录是 `app/build/outputs/apk/`。仓库没有提交签名密钥，Release 签名应通过本地安全配置或 CI Secrets 注入。

## 项目结构

- `app/src/main/java/dev/bot/ineffa/voltear` 应用界面、USB MIDI 会话、协议解析、日志和快照存储
- `app/src/main/res` Android 资源、主题、文件共享路径和 USB 设备过滤器
- `app/build.gradle.kts` Android 配置、版本号和依赖
- `.github/workflows` CI 与 Release 工作流

## CI 与发布

Pull Request 工作流只执行 Debug 构建，不读取签名 Secrets。打 tag 的 Release 工作流才会读取签名材料，生成签名 APK 并上传到 GitHub Release。

推荐将以下内容配置为 GitHub Actions Secrets：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

签名文件只在 Runner 临时目录中解码，构建结束后删除。

## 许可

第三方许可证文本位于 `app/src/main/assets/licenses/`。项目当前没有在仓库根目录声明统一的开源许可证。
