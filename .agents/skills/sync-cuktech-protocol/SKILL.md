---
name: sync-cuktech-protocol
description: >-
  Fetch the latest CUKTECH powerbank support page and protocol scripts from
  https://cuktech.com.cn/powerbank_support.html, statically diff them against
  VoltEar's Kotlin protocol implementation, and update models, parsers, tests,
  and sync metadata safely. Use when the user asks to check, compare, or sync
  CUKTECH protocol updates into VoltEar.
---

# Sync CUKTECH Protocol

按以下标准化步骤从 `https://cuktech.com.cn/powerbank_support.html` 同步最新协议到 VoltEar。开始前如需查看文件映射、避坑事项或工程不变量，先读取 [mapping.md](./references/mapping.md)。

## Steps

1. **拉取上游资源并生成静态对比报告**
   运行辅助脚本（需要联网，若沙盒阻断网络仅对本命令使用 `BypassSandbox: true`）：
   ```bash
   python3 .agents/skills/sync-cuktech-protocol/scripts/fetch_upstream.py --repo .
   ```
   输出默认位于 `/tmp/voltear-protocol-sync/<YYYY-MM-DD>/`（严禁将输出目录指向仓库内）：
   - `manifest.json`：`_assets` 前缀与各文件 URL、大小、SHA-256
   - `diff-summary.md`：与本地 `PbProtocol.kt`、`AboutScreen.kt` 的静态差异摘要

   校验终端未出现 HTTP 403 或 HTML 错误页提示，随后读取 `diff-summary.md`。

2. **按风险分级审查差异**
   结合 [mapping.md](./references/mapping.md) 静态核查上游源码（**禁止用 Node 执行或 `eval` 远端混淆 JS**）：
   - **低风险**：新增/更名型号（`check-map.js`）、故障码文案（`fault-handler.js`）、电芯厂商/型号映射（`battery-code-parser.js`）
   - **中风险**：电芯编码解析正则/分支、生产日期码表（如 GB/T 45565-2025）、故障现场数据解析、查询顺序与超时
   - **高风险**：握手/认证算法（`auth.js`）、帧格式/转义/CRC（`check.js`）、新增传输 SDK（`check-index.js` 如 `ktkupt`）

   若仅被要求检查差异则在此汇报并停止；若发现高风险变更，先向用户说明方案与风险，或拆分为独立 Issue / PR。

3. **更新 Kotlin 代码与同步日期**
   在独立分支上用干净室 Kotlin 代码逐项更新：
   - `PbProtocol.kt`（保留 `CRC` 策略分离、非法日期返回 `"-"`、`0x` 前缀、帧重同步与不可变 `data class` 等既有不变量）
   - `ProtocolSession.kt`（如有查询流程或命令变更）
   - `AboutScreen.kt`（更新 `ValueLine("同步日期", "<YYYY-MM-DD>")`）

4. **补齐单元测试**
   在 `PbProtocolTest.kt` 与 `ProtocolSessionTest.kt` 中为每项新增型号、编码规则、日期表、故障码或协议行为添加回归测试向量。

5. **全量本地验证**
   ```bash
   ANDROID_HOME=/home/ineffa/Android/Sdk ./gradlew --no-daemon :shared:testAndroidHostTest :shared:compileKotlinWasmJs :app:assembleRelease
   ```
   确认单测、Wasm 编译及 Android Release（含 R8 与 `lintVitalRelease`）全部通过。

6. **清理与交付**
   - 检查 `git status`，确保没有任何上游 HTML/JS 或临时文件混入仓库；
   - 删除 `/tmp/voltear-protocol-sync/<YYYY-MM-DD>/`；
   - 提交说明中写明上游 `_assets` 前缀、抓取日期及主要变更摘要。
