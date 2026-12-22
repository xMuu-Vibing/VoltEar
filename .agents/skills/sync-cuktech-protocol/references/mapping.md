# 上游协议文件与 VoltEar 代码映射参考

本文档供 `sync-cuktech-protocol` Skill 与人工维护者查阅，列出 `https://cuktech.com.cn/powerbank_support.html` 各模块到 VoltEar 源码的对应关系及同步时的安全/工程不变量。

## 1. 文件与符号映射表

| 上游来源 | 关键符号 | VoltEar 目标文件与符号 | 风险等级 |
|---|---|---|---|
| `check-map.js` + 入口 HTML 型号表 | `PRODUCT_MAP`、连接引导说明 | `shared/src/commonMain/kotlin/dev/bot/ineffa/voltear/shared/protocol/PbProtocol.kt`（`MODEL`、`PRODUCT_NAME`、`SUPPORTED_PRODUCT_IDS`）<br>`shared/src/commonMain/kotlin/dev/bot/ineffa/voltear/shared/ui/SupportedDevicesScreen.kt` | 低 |
| `fault-handler.js` | `FAULT_CODE_MAP`、`FAULT_RECORD_TYPE_MAP`、`DISCONNECT_TYPE_MAP`、`SEVERITY_MAP`、`parseFaultRecord` | `PbProtocol.kt`（`FAULT_NAME`、`DISCONNECT_TYPE`、`faultSeverity`、`parseDetail`、`FaultRecord`） | 低（文案）/ 中（现场数据解析） |
| `battery-code-parser.js` | `MANUFACTURER_MAP`、`BATTERY_MODEL_MAP`、`parse*Code`、`parseProductionDate` | `PbProtocol.kt`（`BATTERY_MANUFACTURER`、`BATTERY_MODEL`、`parseBatteryCode`、`parseProductionDate`） | 低（映射表）/ 中（解析规则、日期编码） |
| `check.js` | `crc16_ccitt`、`buildFrame`、`parseFrame`、大小端读写 | `PbProtocol.kt`（`crc16ccitt`、`buildFrame`、`Parser`、`u16`、`u32`、`i32`） | 高 |
| `auth.js` | `PBAuth.compute`、`PBAuth.verify` | `PbProtocol.kt`（`computeAuth`） | 高 |
| `inline-app.js` | `doHandshake`、`doAuth`、`queryAll`、`queryBattery`、`queryFaultRecords`、`setDeviceTimestamp`、`refreshDeviceInfo` | `shared/src/commonMain/kotlin/dev/bot/ineffa/voltear/shared/protocol/ProtocolSession.kt`（`connect`、`queryBasic`、`queryLive`、`queryBatteryCodes`、`queryFaultRecords`、`writeDeviceTimestamp`） | 中（顺序/超时）/ 高（握手认证） |
| `check-index.js` + `CH9347Lib.js` + `KTKUPTLib.js` | `backends`（如 `ch9347`、`ktkupt`）、SysEx 壳封装 | `shared/src/commonMain/kotlin/dev/bot/ineffa/voltear/shared/MidiTransport.kt`、`AndroidMidiTransport.kt`、`WebMidiTransport.kt`、`PbProtocol.kt`（`VendorSysexUnwrapper`、`wrapVendorSysex`、`buildVendorCtrl`） | 高 |
| 同步日期元数据 | 抓取当天日期 | `shared/src/commonMain/kotlin/dev/bot/ineffa/voltear/shared/ui/AboutScreen.kt`（`ValueLine("同步日期", "YYYY-MM-DD")`） | 低 |
| 回归测试 | 新增型号/编码/故障/算法/会话行为 | `shared/src/commonTest/kotlin/dev/bot/ineffa/voltear/shared/protocol/PbProtocolTest.kt`、`ProtocolSessionTest.kt` | 必选 |

## 2. 抓取与解析避坑

1. **必须带 `Referer` 请求头**：`https://cuktech.com.cn/_assets/.../static/home/check/js/*.js` 有防盗链校验，缺少 `Referer: https://cuktech.com.cn/powerbank_support.html` 会返回 Nginx `403 Forbidden` HTML 页。
2. **禁止硬编码静态资源哈希**：官网发布时会更换 `/_assets/r109-.../` 前缀和 `?v=...` 查询参数，必须每次从入口 HTML 动态解析 `<script src="...check/js/...">`。
3. **禁止提交厂商源码或执行远端脚本**：
   - 下载目录必须放在仓库之外（如 `/tmp/voltear-protocol-sync/<YYYY-MM-DD>/`），绝不提交进 Git；
   - `battery-code-parser.js`、`CH9347Lib.js`、`KTKUPTLib.js` 含混淆代码，**禁止用 Node / 浏览器 `eval` 直接执行**，一律静态查阅（如核对字符串表索引）并以干净室 Kotlin 代码重写。

## 3. 同步时必须保留的 VoltEar 工程不变量

更新 `PbProtocol.kt` 与 `ProtocolSession.kt` 时，不得无意回退以下已验证的修复：

- **CRC 策略**：`Parser.decode` 只标记 `crcValid` 与累计 `crcFailCount`；会话默认 `CrcPolicy.COMPAT_STRICT_CRITICAL`（只读遥测兼容放行并告警，关键命令 `0x60`/`0x61`/`0x56`/`0x57` 拒绝坏帧）。
- **非法输入不编造**：`parseProductionDate` 对无效年/月/日或越界天数（如平年 2 月 29 日、4 月 31 日）一律返回 `"-"`，绝不回退成 `01/01`。
- **未知码保留 `0x` 前缀**：`faultName`、`parseDetail` 等未知十六进制输出统一为 `未知 (0xAB)` 格式。
- **故障解析长度防御**：`parseDetail` 继续保留 `payload[6]` 扣 1 字节的边界检查及旧格式回退逻辑。
- **帧解析重同步与长度保护**：`Parser.feed` 帧体内遇未转义 `0xA5` 立即重同步并限制 `MAX_FRAME_BODY_SIZE = 512`；`wrapVendorSysex` 校验 `frame.size <= 127`。
- **握手与故障三态**：保留 `0x55` 厂商控制帧探针、兼容 `dataLen == 4` / `>= 6` 握手载荷、`0x57`/`0x58` 故障三态（`OK` / `READ_FAILED` / `UNKNOWN`）。
- **不可变模型与原子快照**：`FixedInfo`、`DynamicInfo` 保持不可变 `data class`；`queryBasic()` 通过 `QuerySnapshot` 交付原子快照；`queryLive()` 仅在 `faultCount` 变化时重拉异常记录。
- **新传输层独立拆分**：若 `check-index.js` 出现新的传输 SDK（如非 `ch9347` 的 `ktkupt`），应先分析端口匹配与封包差异并单开 Issue / PR，不要混入常规表项同步。
