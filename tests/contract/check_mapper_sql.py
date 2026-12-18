#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""校验 MyBatis mapper XML 与 seed.sql 引用的表/列是否存在于 schema.sql。

背景：CI 的 `mvn -B test` 全部是纯单元测试（无 @SpringBootTest，无数据库），
mapper XML 里的 SQL 从未真正执行过。2026-12-15 的 M1 审计发现
AnnotationDraftMapper.xml 查询了不存在的表 `segment_version`，单测全绿也照不出。
本脚本用静态交叉核对补上这条零依赖、本地可跑的验证通道，并纳入 CI 的 Contract job。

核对内容：
  1. mapper XML 每条语句引用的表名必须存在于 schema.sql；
  2. 语句内出现的列名必须属于该语句引用的表之一（别名/函数/关键字白名单除外，
     限定名 alias.col 会回溯到具体表校验）；
  3. seed.sql 的 INSERT 列名必须存在于目标表；
  4. 写入了 res_task.guide_version / tch_sample_version.guide_version 的取值，
     必须在 res_guide 中登记（schema.sql 对 res_guide 的注释即「启动时校验 guide_version 存在」）。

用法：python tests/contract/check_mapper_sql.py [仓库根目录]
退出码：0 全部一致；1 存在不一致（逐条打印 文件:语句 → 问题）。
"""
from __future__ import annotations

import html
import re
import sys
from pathlib import Path

# ---------------------------------------------------------------- schema 解析

SKIP_COL_PREFIX = re.compile(
    r"^(PRIMARY\s+KEY|UNIQUE\s+KEY|KEY|INDEX|CONSTRAINT|FOREIGN\s+KEY|FULLTEXT|SPATIAL|CHECK)\b",
    re.IGNORECASE,
)
COL_LINE = re.compile(r"^\s*`?([A-Za-z_][A-Za-z0-9_]*)`?\s+[A-Za-z]")


def parse_schema(path: Path) -> dict[str, set[str]]:
    text = path.read_text(encoding="utf-8")
    tables: dict[str, set[str]] = {}
    for m in re.finditer(
        r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?`?(\w+)`?\s*\((.*?)^\)\s*(?:ENGINE|DEFAULT)",
        text,
        re.IGNORECASE | re.DOTALL | re.MULTILINE,
    ):
        table, body = m.group(1).lower(), m.group(2)
        cols: set[str] = set()
        depth = 0
        for raw in body.splitlines():
            line = raw.split("--", 1)[0].strip()
            if not line:
                continue
            if depth == 0:
                if SKIP_COL_PREFIX.match(line):
                    pass
                else:
                    cm = COL_LINE.match(line)
                    if cm:
                        cols.add(cm.group(1).lower())
            depth += line.count("(") - line.count(")")
        tables[table] = cols
    return tables


# ---------------------------------------------------------------- SQL 词法


SQL_KEYWORDS = {
    "select", "from", "where", "and", "or", "not", "null", "is", "in", "like", "between",
    "insert", "into", "values", "update", "set", "delete", "join", "left", "right", "inner",
    "outer", "cross", "on", "as", "order", "by", "group", "having", "limit", "offset", "asc",
    "desc", "distinct", "case", "when", "then", "else", "end", "exists", "union", "all",
    "for", "duplicate", "key", "ignore", "default", "current_timestamp(3)", "interval",
    "now", "if", "ifnull", "coalesce", "cast", "signed", "unsigned", "char", "date",
    "datetime", "json_table", "json", "true", "false", "with", "recursive", "using",
    "lock", "read", "write", "count", "sum", "avg", "min", "max", "concat", "concat_ws",
    "date_format", "timestampdiff", "date_sub", "date_add", "substring", "substring_index",
    "locate", "replace", "lower", "upper", "trim", "length", "char_length", "greatest",
    "least", "json_extract", "json_unquote", "json_array", "json_object", "json_type",
    "json_valid", "json_contains", "group_concat", "row_count", "last_insert_id", "found_rows",
}


def strip_placeholders(sql: str) -> str:
    sql = re.sub(r"#\{[^}]*\}", " ?", sql)
    sql = re.sub(r"\$\{[^}]*\}", " ?", sql)
    # 字符串字面量整体丢弃（用非标识符占位，避免把内容当列名）
    sql = re.sub(r"'(?:[^']|'')*'", " @@ ", sql)
    # ON DUPLICATE KEY UPDATE 的 UPDATE 不是语句关键字，先折叠掉
    sql = re.sub(r"(?i)ON\s+DUPLICATE\s+KEY\s+UPDATE", " @@ ", sql)
    # MySQL 8 共享锁子句。仅匹配完整语法，独立的 share 仍需按列名校验。
    sql = re.sub(
    r"(?i)\bFOR\s+(?:UPDATE|SHARE)(?:\s+(?:NOWAIT|SKIP\s+LOCKED))?\b",
    " ",
    sql,
)
    return sql


def statement_tables(sql: str, tables: dict[str, set[str]]) -> tuple[list[str], list[str]]:
    found, unknown = [], []
    for m in re.finditer(
        r"(?i)\b(?:from|join|update(?:\s+ignore)?|insert\s+into|replace\s+into|delete\s+from)\s+`?(\w+)`?",
        sql,
    ):
        name = m.group(1).lower()
        tail = sql[m.end(): m.end() + 2].lstrip()
        if tail.startswith("("):  # FROM (SELECT ...) 子查询
            continue
        if name in SQL_KEYWORDS:
            continue
        if name in tables:
            if name not in found:
                found.append(name)
        else:
            if name not in unknown:
                unknown.append(name)
    return found, unknown


def alias_tokens(sql: str) -> set[str]:
    out = set()
    for m in re.finditer(r"(?i)\bAS\s+`?(\w+)`?", sql):
        out.add(m.group(1).lower())
    # FROM tbl alias / JOIN tbl alias ON ...（alias 后跟 ON/WHERE/... 时不算）
    stop = SQL_KEYWORDS | {"on", "where", "set", "values", "select", "using", "group", "order", "limit"}
    for m in re.finditer(r"(?i)\b(?:from|join)\s+`?(\w+)`?\s+`?([a-z_]\w*)`?", sql):
        cand = m.group(2).lower()
        if cand not in stop and cand != m.group(1).lower():
            out.add(cand)
    return out


def check_columns(sql: str, used_tables: list[str], tables: dict[str, set[str]], aliases: set[str]) -> set[str]:
    if not used_tables:
        return set()
    allowed: set[str] = set(SQL_KEYWORDS) | aliases
    for t in used_tables:
        allowed.add(t)
        allowed |= tables[t]
    bad: set[str] = set()
    prev_dot = False
    for m in re.finditer(r"(?i)(`?)([A-Za-z_]\w*)\1(?P<rest>\s*\(\s*)?", sql):
        tok = m.group(2).lower()
        is_func = bool(m.group("rest"))
        after_dot = prev_dot
        prev_dot = sql[m.end(): m.end() + 1] == "."
        if after_dot:
            # alias.col：若 alias 已知为表名，则按该表校验
            qualifier = sql[:m.start()].rstrip().rstrip(".").split(".")[-1].strip("`").lower()
            tail = qualifier.split()[-1] if qualifier else ""
            if tail in tables:
                if tok not in tables[tail]:
                    bad.add(f"{tail}.{tok}")
            prev_dot = False
            continue
        if is_func or tok in allowed:
            continue
        bad.add(tok)
    return bad


# ---------------------------------------------------------------- 主流程


def split_statements(xml: str) -> list[tuple[str, str, str]]:
    xml = re.sub(r"<!\[CDATA\[(.*?)\]\]>", r" \1 ", xml, flags=re.DOTALL)
    out = []
    for m in re.finditer(
        r"<(select|insert|update|delete)\b([^>]*)>(.*?)</\1>", xml, re.IGNORECASE | re.DOTALL
    ):
        attrs = m.group(2)
        idm = re.search(r'\bid="([^"]+)"', attrs)
        stmt_id = idm.group(1) if idm else "<无 id>"
        body = re.sub(r"<[^>]+>", " ", m.group(3))
        out.append((m.group(1).lower(), stmt_id, html.unescape(body)))
    return out


def split_top(text: str) -> list[str]:
    """按顶层逗号切分（忽略括号内与字符串内的逗号）。"""
    out, buf, depth, quote = [], [], 0, ""
    i, n = 0, len(text)
    while i < n:
        ch = text[i]
        if quote:
            if ch == quote:
                if text[i + 1: i + 2] == quote:
                    buf.append(ch)
                    i += 2
                    continue
                quote = ""
            buf.append(ch)
        elif ch in "'\"":
            quote = ch
            buf.append(ch)
        elif ch == "(":
            depth += 1
            buf.append(ch)
        elif ch == ")":
            depth -= 1
            buf.append(ch)
        elif ch == "," and depth == 0:
            out.append("".join(buf))
            buf = []
        else:
            buf.append(ch)
        i += 1
    if "".join(buf).strip():
        out.append("".join(buf))
    return out


def scan_rows(text: str, pos: int) -> list[list[str]]:
    """从 VALUES 关键字之后扫描成对的顶层括号，返回每行的单元格原文列表。"""
    rows: list[list[str]] = []
    i, n = pos, len(text)
    while i < n:
        ch = text[i]
        if ch == ";":  # 语句结束（分号只会出现在顶层，字符串内的分号在括号里已跳过）
            break
        if ch == "(":
            depth, j, quote = 0, i, ""
            while j < n:
                c = text[j]
                if quote:
                    if c == quote:
                        if text[j + 1: j + 2] == quote:
                            j += 2
                            continue
                        quote = ""
                elif c in "'\"":
                    quote = c
                elif c == "(":
                    depth += 1
                elif c == ")":
                    depth -= 1
                    if depth == 0:
                        break
                j += 1
            rows.append([c.strip() for c in split_top(text[i + 1: j])])
            i = j + 1
        else:
            i += 1
    return rows


def iter_inserts(text: str) -> list[dict]:
    """返回 [{table, cols, rows, line}]，cols/rows 由括号平衡扫描得到。"""
    out = []
    for m in re.finditer(
        r"(?i)INSERT\s+(?:IGNORE\s+)?INTO\s+`?(\w+)`?(?!\w)\s*(\([^)]*\))?\s*VALUES", text
    ):
        decl = (m.group(2) or "").strip()
        if decl.startswith("(") and decl.endswith(")"):
            decl = decl[1:-1]
        cols = [c.strip().strip("()`").lower() for c in split_top(decl)]
        out.append({
            "table": m.group(1).lower(),
            "cols": cols,
            "rows": scan_rows(text, m.end()),
            "line": text.count("\n", 0, m.start()) + 1,
        })
    return out


def literal_values(inserts: list[dict], table: str, column: str) -> list[str]:
    vals: list[str] = []
    for ins in inserts:
        if ins["table"] != table or column not in ins["cols"]:
            continue
        idx = ins["cols"].index(column)
        for row in ins["rows"]:
            if idx < len(row):
                cell = row[idx].strip()
                if cell.startswith("'") and cell.endswith("'"):
                    vals.append(cell[1:-1])
    return vals


def main() -> int:
    root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2]
    schema_path = root / "backend" / "src" / "main" / "resources" / "db" / "schema.sql"
    seed_path = root / "backend" / "src" / "main" / "resources" / "db" / "seed.sql"
    mapper_dir = root / "backend" / "src" / "main" / "resources" / "mapper"
    if not schema_path.is_file():
        print(f"[错误] 找不到 schema：{schema_path}")
        return 1

    tables = parse_schema(schema_path)
    problems: list[str] = []

    # 1/2 mapper XML
    mapper_files = sorted(mapper_dir.glob("**/*.xml")) if mapper_dir.is_dir() else []
    stmt_total = 0
    for f in mapper_files:
        rel = f.relative_to(root).as_posix()
        for kind, stmt_id, raw in split_statements(f.read_text(encoding="utf-8")):
            stmt_total += 1
            sql = strip_placeholders(raw)
            used, unknown = statement_tables(sql, tables)
            for t in unknown:
                problems.append(f"{rel} [{kind}#{stmt_id}] 表不存在于 schema.sql：{t}")
            for tok in sorted(check_columns(sql, used, tables, alias_tokens(sql))):
                problems.append(
                    f"{rel} [{kind}#{stmt_id}] 列 {tok} 不属于该语句引用的表 {used}"
                )

    # 3/4 seed.sql：INSERT 列名存在性 + guide_version 登记闭环
    seed_text = seed_path.read_text(encoding="utf-8") if seed_path.is_file() else ""
    inserts = iter_inserts(seed_text)
    for ins in inserts:
        label = f"行 {ins['line']} {ins['table']}"
        if ins["table"] not in tables:
            problems.append(f"seed.sql [{label}] 表不存在")
            continue
        for c in ins["cols"]:
            if c not in tables[ins["table"]]:
                problems.append(f"seed.sql [{label}] 无此列：{c}")

    declared = set(literal_values(inserts, "res_guide", "guide_version"))
    for table in ("res_task", "tch_sample_version", "res_annotation_draft"):
        if "guide_version" not in tables.get(table, set()):
            continue
        for val in literal_values(inserts, table, "guide_version"):
            if val not in declared:
                problems.append(
                    f"seed.sql {table}.guide_version='{val}' 未在 res_guide 登记"
                    f"（已登记：{sorted(declared) or '无'}）"
                )

    print(f"schema 表 {len(tables)} 张；mapper 文件 {len(mapper_files)} 个、语句 {stmt_total} 条；"
          f"seed INSERT {len(inserts)} 处；res_guide 已登记版本 {len(declared)} 个")
    if problems:
        print(f"\n[FAIL] 发现 {len(problems)} 处不一致：")
        for p in problems:
            print("  - " + p)
        return 1
    print("[OK] mapper / seed 与 schema.sql 的表、列、指南版本口径一致")
    return 0


if __name__ == "__main__":
    sys.exit(main())
