#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""构建 metadata 分支的 sources.json（2.1.1 / 11）。

- `sources`：从 App 源码的 CANDIDATE_DOMAINS 解析（App 仍是内置候选唯一事实来源）；
- 可选顶层 `whitelist`：来自仓库根目录的 `source_whitelist.json`（人工审核后提交；
  TVBox type=1 源池体检后的同内容镜像域名）。工作流**只做格式校验 + 30 天时效过滤**，
  不自动抓 TVBox 配置；`source_whitelist.json` 为空/缺失/解析失败 → 生成的 sources.json **不带 whitelist**；
- 工作流失败沿用上一版 `sources.json` 时，用 `strip` 模式剥掉顶层 `whitelist`（防止清空文件后旧白名单被回退带回来）；
- 缺失/失败不阻断元数据发布。

用法：
  python3 build_sources_manifest.py build --parse-dir <dir> --out sources.json \
      [--whitelist source_whitelist.json] [--now 2026-12-29T00:00:00Z]
  python3 build_sources_manifest.py strip --file sources.json
"""
import argparse
import datetime
import json
import os
import re
import sys

FILES = {"Lz": "LzSource.kt", "Bf": "BfSource.kt", "Md": "MdSource.kt"}
WHITELIST_SOURCES = ("Lz", "Bf", "Md")
MAX_PER_SOURCE = 2
MAX_GLOBAL = 6
TTL_DAYS = 30
FUTURE_TOLERANCE_SECONDS = 86400   # 时钟回拨容差：verified_at 最多允许比 now 晚 1 天

HOST_RE = re.compile(r"(?i)^(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$")


def parse_app_sources(parse_dir):
    """从 App *Source.kt 的 CANDIDATE_DOMAINS 解析内置候选域名（与旧内联脚本同口径）。"""
    sources = {}
    for tag, name in FILES.items():
        path = os.path.join(parse_dir, name)
        if not os.path.isfile(path):
            print("warn: missing %s" % path)
            continue
        text = open(path, encoding="utf-8").read()
        anchor = text.find("CANDIDATE_DOMAINS")
        if anchor < 0:
            print("warn: CANDIDATE_DOMAINS not found in %s" % path)
            continue
        window = text[anchor:anchor + 800]
        body = "\n".join(line for line in window.splitlines() if not line.strip().startswith("//"))
        domains = [d.strip() for d in re.findall(r'"(https://[^"]+)"', body)]
        if not domains:
            print("warn: no https domain in %s" % path)
            continue
        sources[tag] = {"domains": domains}
    return sources


def normalize_domain(raw):
    """https、纯域名（无路径/端口/用户信息）、合法 ASCII 域名；不合法返回 None。"""
    value = (raw or "").strip().rstrip("/")
    if not value.lower().startswith("https://"):
        return None
    host = value[len("https://"):]
    if not host or len(host) > 253 or any(c.isspace() for c in host):
        return None
    if any(c in host for c in "/?#@:"):
        return None
    if not HOST_RE.match(host):
        return None
    return "https://" + host.lower()


def parse_iso(value):
    text = (value or "").strip()
    if not text:
        return None
    try:
        if text.endswith("Z"):
            text = text[:-1] + "+00:00"
        dt = datetime.datetime.fromisoformat(text)
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=datetime.timezone.utc)
        return dt.timestamp()
    except Exception:
        return None


def load_whitelist(path, now_ts):
    """读 source_whitelist.json → 通过校验的 entries（列表）。

    空/缺失/解析失败 → []（生成不带 whitelist 的 sources.json = 回滚）。
    单条校验：domain 合法 https 纯域名、source 是 Lz/Bf/Md 单值字符串、
    verified_at 可解析且未超过 30 天（时钟回拨/未来时间按有效处理）；
    只保留白名单需要的字段（domain/source/verified_at/config）；每源最多 2、全局最多 6。
    """
    if not path or not os.path.isfile(path):
        return []
    try:
        with open(path, encoding="utf-8") as f:
            payload = json.load(f)
    except Exception as e:
        print("warn: whitelist parse failed: %s" % e)
        return []
    if not isinstance(payload, dict) or payload.get("schema") != 1:
        print("warn: whitelist schema not 1, ignored")
        return []
    entries = payload.get("entries")
    if not isinstance(entries, list):
        return []
    counts = {s: 0 for s in WHITELIST_SOURCES}
    out = []
    for raw in entries:
        if not isinstance(raw, dict):
            continue
        domain = normalize_domain(raw.get("domain"))
        if not domain:
            continue
        source = raw.get("source")
        if not isinstance(source, str) or source not in WHITELIST_SOURCES:
            continue
        at = parse_iso(raw.get("verified_at"))
        if at is None:
            continue
        if at - now_ts > FUTURE_TOLERANCE_SECONDS:
            continue
        if now_ts - at > TTL_DAYS * 86400:
            continue
        if counts[source] >= MAX_PER_SOURCE:
            continue
        counts[source] += 1
        out.append({
            "domain": domain,
            "source": source,
            # 统一规范成 UTC ...Z：App 的 Instant.parse 要求带时区；无时区输入按 UTC 处理
            "verified_at": datetime.datetime.fromtimestamp(at, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "config": str(raw.get("config") or ""),
        })
        if len(out) >= MAX_GLOBAL:
            break
    return out


def build_payload(sources, whitelist_entries, now_ts):
    updated_at = datetime.datetime.fromtimestamp(now_ts, datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    payload = {"schema": 1, "updated_at": updated_at, "sources": sources}
    if whitelist_entries:
        payload["whitelist"] = whitelist_entries
    return payload


def strip_whitelist(payload):
    """沿用上一版 sources.json 时剥掉顶层 whitelist（返回是否有改动）。"""
    if isinstance(payload, dict) and "whitelist" in payload:
        payload.pop("whitelist", None)
        return True
    return False


def main(argv=None):
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)

    b = sub.add_parser("build")
    b.add_argument("--parse-dir", required=True)
    b.add_argument("--out", required=True)
    b.add_argument("--whitelist", default="")
    b.add_argument("--now", default="")

    s = sub.add_parser("strip")
    s.add_argument("--file", required=True)

    args = ap.parse_args(argv)
    if args.cmd == "strip":
        try:
            with open(args.file, encoding="utf-8") as f:
                payload = json.load(f)
        except Exception as e:
            print("warn: strip: cannot read %s: %s" % (args.file, e))
            return 0
        if strip_whitelist(payload):
            with open(args.file, "w", encoding="utf-8", newline="\n") as f:
                json.dump(payload, f, ensure_ascii=False, indent=1)
                f.write("\n")
            print("stripped whitelist from %s" % args.file)
        return 0

    sources = parse_app_sources(args.parse_dir)
    if not sources:
        print("no sources parsed from App source", file=sys.stderr)
        return 1
    now_ts = parse_iso(args.now) if args.now else datetime.datetime.now(datetime.timezone.utc).timestamp()
    if now_ts is None:
        now_ts = datetime.datetime.now(datetime.timezone.utc).timestamp()
    entries = load_whitelist(args.whitelist, now_ts) if args.whitelist else []
    payload = build_payload(sources, entries, now_ts)
    with open(args.out, "w", encoding="utf-8", newline="\n") as f:
        json.dump(payload, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print("sources.json:", json.dumps(sources, ensure_ascii=False))
    print("whitelist entries:", len(entries))
    return 0


if __name__ == "__main__":
    sys.exit(main())
