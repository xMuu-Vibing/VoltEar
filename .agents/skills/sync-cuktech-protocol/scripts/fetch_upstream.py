#!/usr/bin/env python3
"""Fetch CUKTECH powerbank support protocol assets and statically diff against VoltEar.

This script only downloads files to an external temporary directory (default under /tmp)
and performs pure static regex/text comparisons. It never executes or evaluates remote JS.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import pathlib
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

DEFAULT_URL = "https://cuktech.com.cn/powerbank_support.html"
USER_AGENT = (
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
)


def fetch_bytes(url: str, referer: str | None = None, timeout: int = 20) -> bytes:
    headers = {"User-Agent": USER_AGENT}
    if referer:
        headers["Referer"] = referer
    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.read()
    except urllib.error.HTTPError as exc:
        raise RuntimeError(f"HTTP {exc.code} fetching {url}") from exc
    except urllib.error.URLError as exc:
        raise RuntimeError(f"Network error fetching {url}: {exc.reason}") from exc


def looks_like_html_error(data: bytes) -> bool:
    head = data[:512].decode("utf-8", errors="ignore").lstrip().lower()
    return head.startswith("<!doctype html") or head.startswith("<html") or "403 forbidden" in head


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def extract_js_block(text: str, marker: str, open_ch: str = "{", close_ch: str = "}") -> str:
    idx = text.find(marker)
    if idx < 0:
        return ""
    start = text.find(open_ch, idx)
    if start < 0:
        return ""
    depth = 0
    in_str: str | None = None
    escaped = False
    for i in range(start, len(text)):
        ch = text[i]
        if in_str:
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == in_str:
                in_str = None
            continue
        if ch in ("'", '"', "`"):
            in_str = ch
        elif ch == open_ch:
            depth += 1
        elif ch == close_ch:
            depth -= 1
            if depth == 0:
                return text[start : i + 1]
    return ""


def parse_hex_int(raw: str) -> int:
    return int(raw.strip(), 16)


def parse_kt_hex_map(pb_text: str, name: str) -> dict[int, str]:
    block = extract_js_block(pb_text, f"private val {name}", "(", ")")
    out: dict[int, str] = {}
    for m in re.finditer(r'(0x[0-9A-Fa-f]+)\s+to\s+"([^"]+)"', block):
        out[parse_hex_int(m.group(1))] = m.group(2)
    return out


def parse_kt_str_map(pb_text: str, name: str) -> dict[str, str]:
    block = extract_js_block(pb_text, f"private val {name}", "(", ")")
    out: dict[str, str] = {}
    for m in re.finditer(r'"([^"]+)"\s+to\s+"([^"]+)"', block):
        out[m.group(1)] = m.group(2)
    return out


def parse_kt_supported_ids(pb_text: str) -> list[int]:
    block = extract_js_block(pb_text, "val SUPPORTED_PRODUCT_IDS", "(", ")")
    return [parse_hex_int(m.group(1)) for m in re.finditer(r"(0x[0-9A-Fa-f]+)", block)]


def parse_kt_auth_algos(pb_text: str) -> set[int]:
    idx = pb_text.find("fun computeAuth(")
    if idx < 0:
        return set()
    when_block = extract_js_block(pb_text[idx:], "when (algoId)", "{", "}")
    algos = {parse_hex_int(m.group(1)) for m in re.finditer(r"(0x[0-9A-Fa-f]+)\s*->", when_block)}
    if re.search(r"\belse\s*->", when_block):
        algos.add(0x00)
    return algos


def parse_kt_severity_codes(pb_text: str) -> set[int]:
    idx = pb_text.find("fun faultSeverity(")
    if idx < 0:
        return set()
    when_block = extract_js_block(pb_text[idx:], "when (code)", "{", "}")
    return {parse_hex_int(m.group(1)) for m in re.finditer(r"(0x[0-9A-Fa-f]+)", when_block)}


def parse_kt_detail_codes(pb_text: str) -> set[int]:
    idx = pb_text.find("fun parseDetail(")
    if idx < 0:
        return set()
    when_block = extract_js_block(pb_text[idx:], "return when (code)", "{", "}")
    return {parse_hex_int(m.group(1)) for m in re.finditer(r"(0x[0-9A-Fa-f]+)", when_block)}


def parse_js_product_map(text: str) -> dict[int, str]:
    block = extract_js_block(text, "const PRODUCT_MAP", "{", "}")
    out: dict[int, str] = {}
    for m in re.finditer(r'"(0x[0-9A-Fa-f]+)"\s*:\s*"([^"]+)"', block):
        out[parse_hex_int(m.group(1))] = m.group(2)
    return out


def parse_js_top_hex_keys(text: str, var_name: str) -> set[int]:
    block = extract_js_block(text, f"const {var_name}", "{", "}")
    if not block:
        return set()
    keys: set[int] = set()
    depth = 0
    in_str: str | None = None
    escaped = False
    i = 0
    while i < len(block):
        ch = block[i]
        if in_str:
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == in_str:
                in_str = None
            i += 1
            continue
        if ch in ("'", '"', "`"):
            in_str = ch
            i += 1
            continue
        if ch == "{":
            depth += 1
            i += 1
            continue
        if ch == "}":
            depth -= 1
            i += 1
            continue
        if depth == 1:
            m = re.match(r"(0x[0-9A-Fa-f]+)\s*:", block[i:])
            if m:
                keys.add(parse_hex_int(m.group(1)))
                i += m.end()
                continue
        i += 1
    return keys


def parse_js_obj_str_keys(text: str, var_name: str) -> list[str]:
    block = extract_js_block(text, var_name, "{", "}")
    if not block:
        return []
    keys: list[str] = []
    depth = 0
    in_str: str | None = None
    escaped = False
    i = 0
    while i < len(block):
        ch = block[i]
        if in_str:
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif ch == in_str:
                in_str = None
            i += 1
            continue
        if ch == "{":
            depth += 1
            i += 1
            continue
        if ch == "}":
            depth -= 1
            i += 1
            continue
        if depth == 1:
            m = re.match(r"""['"]([A-Za-z0-9_]+)['"]\s*:""", block[i:])
            if m:
                keys.append(m.group(1))
                i += m.end()
                continue
        if ch in ("'", '"', "`"):
            in_str = ch
        i += 1
    return keys


def fmt_hex_list(codes: set[int] | list[int], width: int = 2) -> str:
    return ", ".join(f"0x{c:0{width}X}" for c in sorted(codes))


def build_diff_summary(
    today: str,
    url: str,
    asset_prefix: str,
    out_dir: pathlib.Path,
    repo_dir: pathlib.Path,
    files: dict[str, str],
) -> str:
    pb_path = (
        repo_dir
        / "shared/src/commonMain/kotlin/dev/bot/ineffa/voltear/shared/protocol/PbProtocol.kt"
    )
    about_path = (
        repo_dir
        / "shared/src/commonMain/kotlin/dev/bot/ineffa/voltear/shared/ui/AboutScreen.kt"
    )
    pb_text = pb_path.read_text(encoding="utf-8") if pb_path.exists() else ""
    about_text = about_path.read_text(encoding="utf-8") if about_path.exists() else ""

    lines: list[str] = [
        "# CUKTECH 上游协议静态对比报告",
        "",
        f"- 抓取日期：`{today}`",
        f"- 入口 URL：{url}",
        f"- 静态资源前缀：`{asset_prefix or '(未识别)'}`",
        f"- 输出目录：`{out_dir}`",
        "",
    ]

    # Sync date check
    m_sync = re.search(r'ValueLine\("同步日期",\s*"([^"]+)"\)', about_text)
    current_sync = m_sync.group(1) if m_sync else "(未找到)"
    lines.extend(
        [
            "## 0. 同步日期元数据",
            "",
            f"- 当前 `AboutScreen.kt` 同步日期：`{current_sync}`（今日：`{today}`）",
            "",
        ]
    )

    # 1. Product map
    lines.extend(["## 1. 产品型号表（`check-map.js` vs `PbProtocol.kt`）", ""])
    if "check-map.js" in files:
        up_models = parse_js_product_map(files["check-map.js"])
        kt_models = parse_kt_hex_map(pb_text, "MODEL")
        kt_supported = set(parse_kt_supported_ids(pb_text))
        added = sorted(set(up_models) - set(kt_models))
        removed = sorted(set(kt_models) - set(up_models))
        renamed = sorted(
            pid for pid in set(up_models) & set(kt_models) if up_models[pid] != kt_models[pid]
        )
        missing_in_supported = sorted(set(up_models) - kt_supported)
        extra_in_supported = sorted(kt_supported - set(kt_models))

        lines.append(
            f"- 上游 `PRODUCT_MAP`：{len(up_models)} 个；本地 `MODEL`：{len(kt_models)} 个；"
            f"`SUPPORTED_PRODUCT_IDS`：{len(kt_supported)} 个"
        )
        if added:
            lines.append("- **上游新增型号**：")
            for pid in added:
                lines.append(f"  - `0x{pid:04X}` -> `{up_models[pid]}`")
        if renamed:
            lines.append("- **型号名变更**：")
            for pid in renamed:
                lines.append(f"  - `0x{pid:04X}`: `{kt_models[pid]}` -> `{up_models[pid]}`")
        if removed:
            lines.append("- **仅本地保留型号（上游未列出）**：")
            for pid in removed:
                lines.append(f"  - `0x{pid:04X}` -> `{kt_models[pid]}`")
        if missing_in_supported:
            lines.append(
                f"- `SUPPORTED_PRODUCT_IDS` 缺少：{fmt_hex_list(missing_in_supported, width=4)}"
            )
        if extra_in_supported:
            lines.append(
                f"- `SUPPORTED_PRODUCT_IDS` 存在未在 `MODEL` 定义的 ID："
                f"{fmt_hex_list(extra_in_supported, width=4)}"
            )
        if not (added or renamed or removed or missing_in_supported or extra_in_supported):
            lines.append("- 无差异。")
    else:
        lines.append("- 未抓取到 `check-map.js`。")
    lines.append("")

    # 2. Auth algorithms
    lines.extend(["## 2. 握手认证算法（`auth.js` vs `PbProtocol.computeAuth`）", ""])
    if "auth.js" in files:
        auth_js = files["auth.js"]
        ver_m = re.search(r"version:\s*'([^']+)'", auth_js)
        ver = ver_m.group(1) if ver_m else "(未知)"
        up_algos = {parse_hex_int(m.group(1)) for m in re.finditer(r"_0x30\[(0x[0-9A-Fa-f]+)\]", auth_js)}
        kt_algos = parse_kt_auth_algos(pb_text)
        added = up_algos - kt_algos
        removed = kt_algos - up_algos
        lines.append(f"- 上游 `PBAuth` 版本：`{ver}`")
        lines.append(f"- 上游算法 ID：{fmt_hex_list(up_algos)}")
        lines.append(f"- 本地算法 ID：{fmt_hex_list(kt_algos)}")
        if added:
            lines.append(f"- **上游新增算法**：{fmt_hex_list(added)}（高风险，须核对公式与 `verify`）")
        if removed:
            lines.append(f"- **仅本地存在算法**：{fmt_hex_list(removed)}")
        if not (added or removed):
            lines.append("- 算法 ID 集合一致（若 `PBAuth` 版本变化仍需逐行核对 `_0x20`–`_0x25` 与初值）。")
    else:
        lines.append("- 未抓取到 `auth.js`。")
    lines.append("")

    # 3. Fault & disconnect maps
    lines.extend(["## 3. 故障码与异常表（`fault-handler.js` vs `PbProtocol.kt`）", ""])
    if "fault-handler.js" in files:
        fh = files["fault-handler.js"]
        up_faults = parse_js_top_hex_keys(fh, "FAULT_CODE_MAP")
        up_record_types = parse_js_top_hex_keys(fh, "FAULT_RECORD_TYPE_MAP")
        up_disconnect = parse_js_top_hex_keys(fh, "DISCONNECT_TYPE_MAP")
        kt_faults = set(parse_kt_hex_map(pb_text, "FAULT_NAME"))
        kt_disconnect = set(parse_kt_hex_map(pb_text, "DISCONNECT_TYPE"))
        kt_severity = parse_kt_severity_codes(pb_text)
        kt_detail = parse_kt_detail_codes(pb_text)

        lines.append(
            f"- `FAULT_CODE_MAP`：{len(up_faults)} 项 vs 本地 `FAULT_NAME`：{len(kt_faults)} 项"
        )
        if up_faults - kt_faults:
            lines.append(f"  - **上游新增故障码**：{fmt_hex_list(up_faults - kt_faults)}")
        if kt_faults - up_faults:
            lines.append(f"  - 仅本地存在故障码：{fmt_hex_list(kt_faults - up_faults)}")
        if up_record_types - kt_detail:
            lines.append(
                f"  - **上游新增 `parseDetail` 类型**：{fmt_hex_list(up_record_types - kt_detail)}"
            )
        if up_faults - kt_severity - {0xA7}:
            lines.append(
                f"  - 需核对 `faultSeverity` 的故障码：{fmt_hex_list(up_faults - kt_severity)}"
            )
        lines.append(
            f"- `DISCONNECT_TYPE_MAP`：{len(up_disconnect)} 项 vs 本地 `DISCONNECT_TYPE`："
            f"{len(kt_disconnect)} 项"
        )
        if up_disconnect - kt_disconnect:
            lines.append(f"  - **上游新增断线类型**：{fmt_hex_list(up_disconnect - kt_disconnect)}")
        if kt_disconnect - up_disconnect:
            lines.append(f"  - 仅本地存在断线类型：{fmt_hex_list(kt_disconnect - up_disconnect)}")
    else:
        lines.append("- 未抓取到 `fault-handler.js`。")
    lines.append("")

    # 4. Battery code parser
    lines.extend(["## 4. 电池编码与生产日期（`battery-code-parser.js` vs `PbProtocol.kt`）", ""])
    if "battery-code-parser.js" in files:
        bc = files["battery-code-parser.js"]
        has_obf = bool(re.search(r"function\s+a0_0x[0-9a-f]+\s*\(", bc))
        if has_obf:
            lines.append(
                "- **注意**：`battery-code-parser.js` 含混淆字符串表（`a0_0x...`），"
                "请静态查阅字符串表核对厂商/型号明文，**禁止用 Node 直接 eval 远端脚本**。"
            )
        up_mfcs = parse_js_obj_str_keys(bc, "MANUFACTURER_MAP")
        up_models = parse_js_obj_str_keys(bc, "BATTERY_MODEL_MAP")
        kt_mfcs = parse_kt_str_map(pb_text, "BATTERY_MANUFACTURER")
        kt_models = parse_kt_str_map(pb_text, "BATTERY_MODEL")

        added_mfcs = [k for k in up_mfcs if k not in kt_mfcs]
        added_models = [k for k in up_models if k not in kt_models]
        parse_funcs = sorted(set(re.findall(r"\bfunction\s+(parse[A-Za-z0-9_]*)\s*\(", bc)))

        lines.append(f"- 上游厂商键（{len(up_mfcs)}）：`{', '.join(up_mfcs)}`")
        if added_mfcs:
            lines.append(f"  - **上游新增厂商码**：`{', '.join(added_mfcs)}`")
        lines.append(f"- 上游型号键（{len(up_models)}）vs 本地 `BATTERY_MODEL`（{len(kt_models)}）")
        if added_models:
            lines.append(f"  - **上游新增型号键**：`{', '.join(added_models)}`")
        lines.append(f"- 上游解析函数：`{', '.join(parse_funcs)}`")

        prod_date_idx = bc.find("function parseProductionDate")
        if prod_date_idx >= 0:
            body = extract_js_block(bc[prod_date_idx:], "parseProductionDate", "{", "}")
            comment_ctx = bc[max(0, prod_date_idx - 120) : prod_date_idx].strip().splitlines()
            lines.append("")
            lines.append("### `parseProductionDate` 原文摘要（请核对编码表）")
            if comment_ctx:
                lines.append("```js")
                lines.append(comment_ctx[-1])
                lines.append(f"function parseProductionDate(code) {body}")
                lines.append("```")
            else:
                lines.append("```js")
                lines.append(f"function parseProductionDate(code) {body}")
                lines.append("```")
    else:
        lines.append("- 未抓取到 `battery-code-parser.js`。")
    lines.append("")

    # 5. Commands & transport backends
    lines.extend(["## 5. 命令码与传输后端（`inline-app.js` / `check-index.js`）", ""])
    if "inline-app.js" in files:
        inline = files["inline-app.js"]
        cmds = sorted(
            {
                parse_hex_int(m.group(0))
                for m in re.finditer(r"0x[0-9A-Fa-f]{2}", inline)
                if 0x50 <= parse_hex_int(m.group(0)) <= 0x6F
            }
        )
        async_methods = sorted(set(re.findall(r"\basync\s+([A-Za-z0-9_]+)\s*\(", inline)))
        kt_cmds = sorted(
            {
                parse_hex_int(m.group(1))
                for m in re.finditer(r"const val CMD_[A-Z0-9_]+\s*=\s*(0x[0-9A-Fa-f]+)", pb_text)
            }
        )
        lines.append(f"- 上游命令码（0x50–0x6F）：{fmt_hex_list(cmds)}")
        lines.append(f"- 本地命令码（`CMD_*`）：{fmt_hex_list(kt_cmds)}")
        new_cmds = set(cmds) - set(kt_cmds)
        if new_cmds:
            lines.append(f"- **上游新增命令码**：{fmt_hex_list(new_cmds)}")
        lines.append(f"- 上游 `async` 查询方法：`{', '.join(async_methods)}`")
    else:
        lines.append("- 未提取到内联 Vue 脚本 `inline-app.js`。")

    if "check-index.js" in files:
        ci = files["check-index.js"]
        backends_block = extract_js_block(ci, "const backends", "{", "}")
        backends: list[str] = []
        depth = 0
        i = 0
        while i < len(backends_block):
            ch = backends_block[i]
            if ch == "{":
                depth += 1
            elif ch == "}":
                depth -= 1
            elif depth == 1:
                m = re.match(r"([A-Za-z0-9_]+)\s*:\s*\{", backends_block[i:])
                if m:
                    backends.append(m.group(1))
                    i += m.end() - 1
                    continue
            i += 1
        lines.append(f"- `check-index.js` 传输后端：`{', '.join(backends) or '(未识别)'}`")
        if any(b.lower() != "ch9347" for b in backends):
            lines.append(
                "- **提示**：检测到非 `ch9347` 传输后端（高风险变更），"
                "请单独评估新 SDK 协议封包差异后再另开 PR 实现。"
            )
    else:
        lines.append("- 未抓取到 `check-index.js`。")

    lines.append("")
    lines.append("---")
    lines.append("注：本报告仅作静态辅助比对，修改 Kotlin 代码前请人工/逐行复核具体字节偏移与语义。")
    return "\n".join(lines) + "\n"


def main() -> int:
    today = dt.date.today().isoformat()
    parser = argparse.ArgumentParser(
        description="Fetch CUKTECH protocol scripts to /tmp and statically diff against VoltEar."
    )
    parser.add_argument("--url", default=DEFAULT_URL, help=f"Entry HTML URL (default: {DEFAULT_URL})")
    parser.add_argument(
        "--out",
        default=f"/tmp/voltear-protocol-sync/{today}",
        help="Output directory outside the git repository",
    )
    parser.add_argument("--repo", default=".", help="VoltEar repository root directory")
    args = parser.parse_args()

    out_dir = pathlib.Path(args.out).resolve()
    repo_dir = pathlib.Path(args.repo).resolve()
    try:
        out_dir.relative_to(repo_dir)
    except ValueError:
        pass
    else:
        print(
            f"ERROR: --out ({out_dir}) must be outside the repository ({repo_dir}) "
            "to avoid committing vendor scripts.",
            file=sys.stderr,
        )
        return 2

    out_dir.mkdir(parents=True, exist_ok=True)

    print(f"Fetching entry HTML: {args.url}")
    html_bytes = fetch_bytes(args.url)
    html_text = html_bytes.decode("utf-8", errors="replace")
    (out_dir / "powerbank_support.html").write_bytes(html_bytes)

    manifest_files: list[dict[str, object]] = [
        {
            "name": "powerbank_support.html",
            "url": args.url,
            "size": len(html_bytes),
            "sha256": sha256_hex(html_bytes),
        }
    ]

    script_srcs = re.findall(r"""<script[^>]+src=['"]([^'"]*check/js/[^'"]+)['"]""", html_text, re.I)
    if not script_srcs:
        print("ERROR: No check/js/*.js script tags found in entry HTML.", file=sys.stderr)
        return 1

    asset_prefix = ""
    prefix_match = re.search(r"(/_assets/[^/]+)/", script_srcs[0])
    if prefix_match:
        asset_prefix = prefix_match.group(1)

    downloaded_texts: dict[str, str] = {}
    seen_names: set[str] = set()
    for src in script_srcs:
        abs_url = urllib.parse.urljoin(args.url, src)
        parsed = urllib.parse.urlparse(abs_url)
        name = pathlib.PurePosixPath(parsed.path).name
        if not name or name in seen_names:
            continue
        seen_names.add(name)
        print(f"Fetching JS: {name} ({abs_url})")
        data = fetch_bytes(abs_url, referer=args.url)
        if looks_like_html_error(data):
            print(
                f"ERROR: Response for {name} looks like an HTML error/403 page "
                f"(size={len(data)}B). Check Referer/network.",
                file=sys.stderr,
            )
            return 1
        (out_dir / name).write_bytes(data)
        downloaded_texts[name] = data.decode("utf-8", errors="replace")
        manifest_files.append(
            {
                "name": name,
                "url": abs_url,
                "size": len(data),
                "sha256": sha256_hex(data),
            }
        )

    # Extract largest inline script containing Vue / protocol flow
    inline_candidates: list[str] = []
    for m in re.finditer(r"<script(?![^>]+src=)[^>]*>(.*?)</script>", html_text, re.I | re.S):
        body = m.group(1).strip()
        if "new Vue" in body or "doHandshake" in body or "queryAll" in body:
            inline_candidates.append(body)
    if inline_candidates:
        inline_body = max(inline_candidates, key=len)
        inline_bytes = inline_body.encode("utf-8")
        (out_dir / "inline-app.js").write_bytes(inline_bytes)
        downloaded_texts["inline-app.js"] = inline_body
        manifest_files.append(
            {
                "name": "inline-app.js",
                "url": f"{args.url}#inline-script",
                "size": len(inline_bytes),
                "sha256": sha256_hex(inline_bytes),
            }
        )

    manifest = {
        "fetched_at": dt.datetime.now(dt.timezone.utc).isoformat(),
        "date": today,
        "entry_url": args.url,
        "asset_prefix": asset_prefix,
        "files": manifest_files,
    }
    (out_dir / "manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )

    summary = build_diff_summary(
        today=today,
        url=args.url,
        asset_prefix=asset_prefix,
        out_dir=out_dir,
        repo_dir=repo_dir,
        files=downloaded_texts,
    )
    summary_path = out_dir / "diff-summary.md"
    summary_path.write_text(summary, encoding="utf-8")

    print("")
    print(f"Asset prefix: {asset_prefix or '(unknown)'}")
    print(f"Downloaded files: {len(manifest_files)}")
    print(f"Manifest: {out_dir / 'manifest.json'}")
    print(f"Diff summary: {summary_path}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
