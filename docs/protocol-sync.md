# 协议同步与更新流程

VoltEar 的酷态科（CUKTECH）移动电源协议定义以官方调试页为参考来源：

- 官方入口：`https://cuktech.com.cn/powerbank_support.html`
- 工作区 Skill：`.agents/skills/sync-cuktech-protocol/`（在 Antigravity 中可直接要求「同步官网协议」触发 `sync-cuktech-protocol`）

## 1. 上游文件与代码对应关系

| 上游模块 | 同步目标 |
|---|---|
| `check-map.js`（`PRODUCT_MAP`）+ 页面型号说明 | `PbProtocol.kt`（`MODEL`、`PRODUCT_NAME`、`SUPPORTED_PRODUCT_IDS`）、`SupportedDevicesScreen.kt` |
| `fault-handler.js` | `PbProtocol.kt`（`FAULT_NAME`、`DISCONNECT_TYPE`、`faultSeverity`、`parseDetail`、`FaultRecord`） |
| `battery-code-parser.js` | `PbProtocol.kt`（`BATTERY_MANUFACTURER`、`BATTERY_MODEL`、`parseBatteryCode`、`parseProductionDate`） |
| `auth.js` | `PbProtocol.kt`（`computeAuth`） |
| `check.js` | `PbProtocol.kt`（`crc16ccitt`、`buildFrame`、`Parser`、大小端工具） |
| 入口页内联脚本（`inline-app.js`） | `ProtocolSession.kt`（握手、认证、查询顺序、故障记录读取、校时） |
| `check-index.js`、`CH9347Lib.js`、`KTKUPTLib.js` | 传输层（`MidiTransport`、`AndroidMidiTransport`、`WebMidiTransport`）与 SysEx 封装 |
| 同步日期 | `AboutScreen.kt`（`ValueLine("同步日期", "YYYY-MM-DD")`） |

更详细的符号映射与工程不变量见 `.agents/skills/sync-cuktech-protocol/references/mapping.md`。

## 2. 标准更新步骤

### 第 1 步：抓取上游资源并生成静态对比报告

运行零依赖 Python 脚本（输出强制写入仓库外目录，避免误提交厂商脚本）：

```bash
python3 .agents/skills/sync-cuktech-protocol/scripts/fetch_upstream.py --repo .
```

脚本会自动：
1. 下载入口 HTML 并动态解析 `<script src="...check/js/...">`（不写死 `_assets/<hash>` 前缀和 `?v=` 参数）；
2. 附带 `Referer: https://cuktech.com.cn/powerbank_support.html` 下载协议脚本并校验非 403/HTML 错误页；
3. 提取入口页内联 Vue 脚本为 `inline-app.js`；
4. 在 `/tmp/voltear-protocol-sync/<YYYY-MM-DD>/` 下生成 `manifest.json`（含 SHA-256）和 `diff-summary.md`（纯静态比对，不执行任何远端 JS）。

### 第 2 步：按风险分级审查差异

打开 `diff-summary.md`，对照具体变更分级处理：

- **低风险**（可直接随常规 PR 同步）：新增/更名产品型号、故障码中文名、电芯厂商/型号映射表。
- **中风险**（需仔细核对边界用例）：电池编码正则解析规则、生产日期码表（例如 GB/T 45565-2025）、故障现场字段解析、查询顺序与超时。
- **高风险**（建议单开 Issue / PR 并充分评估）：握手/认证算法变化、帧格式/转义/CRC 变更、新增传输后端 SDK（如非 CH9347 的 KTKUPT 设备）。

### 第 3 步：更新代码与元数据

- 以干净室 Kotlin 代码更新 `PbProtocol.kt`、`ProtocolSession.kt`；
- 保留项目既有不变量（如 `CrcPolicy.COMPAT_STRICT_CRITICAL`、非法生产日期返回 `"-"`、未知码保留 `0x` 前缀、`payload[6]` 扣 1 边界保护、`0x55` 探针、故障三态与不可变 `data class`）；
- 更新 `AboutScreen.kt` 中的 `同步日期` 为当天日期（`YYYY-MM-DD`）。

### 第 4 步：补齐单元测试并执行验证

在 `PbProtocolTest.kt` 和 `ProtocolSessionTest.kt` 中为每项新规则/型号/故障码补充回归用例，然后执行：

```bash
./gradlew --no-daemon :shared:testAndroidHostTest :shared:compileKotlinWasmJs :app:assembleRelease
```

### 第 5 步：清理与提交

- 确认 `git status` 中没有混入任何厂商 HTML/JS；
- 删除临时目录 `/tmp/voltear-protocol-sync/<YYYY-MM-DD>/`；
- 在提交信息或 PR 描述中注明本次同步的日期、上游 `_assets` 前缀以及关键差异清单。

## 3. 安全与合规注意事项

- **禁止提交厂商脚本**：从官网抓取的 HTML/JS 仅用于本地临时比对，不得加入 Git 仓库。
- **禁止执行远端脚本**：尤其是带混淆字符串表的脚本，一律静态查阅并按协议规范以 Kotlin 重写。
- **必须保留 `Referer`**：官网静态资源启用了防盗链，缺少 `Referer` 会返回 `403 Forbidden`。
