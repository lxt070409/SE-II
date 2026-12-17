#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门控 DB 集成测试「确实执行过」的断言（CI 门禁收紧，A 域 tests/contract）。

背景：backend 的真库用例有两种门控写法：
- 类级 @EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")；
- 类级 @EnabledIf("com.xilitai.annotation.AnnotationDatabaseFixture#databaseTestsEnabled")。
两者都以 XILITAI_DB_IT=1 为 CI 开启条件（后者亦兼容 ANNOTATION_DB_TEST）。
若哪天 CI 漏注入该变量、或 mysql service 被摘掉，这些用例会静默 skipped 而 Backend job 仍然绿灯——
「job 通过」就不等于「真库断言跑过」。本脚本在门控开启时扫描 surefire 报告，要求每个门控类都有报告、
tests > 0 且 skipped / failures / errors 全为 0；门控未开启时只列出将断言的类并退出 0（供本地使用）。

用法：
    python tests/contract/check_db_it_executed.py                   # 本地：未开门控，只报告发现结果
    XILITAI_DB_IT=1 python tests/contract/check_db_it_executed.py   # CI：缺报告或有 skipped 即退出 1
"""
import os
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
TEST_SRC = ROOT / "backend" / "src" / "test" / "java"
REPORTS = ROOT / "backend" / "target" / "surefire-reports"
GATE_ANNOTATIONS = (re.compile(r'@EnabledIfEnvironmentVariable\s*\([^)]*XILITAI_DB_IT'),
                    re.compile(r'@EnabledIf\s*\(\s*"[^"]*databaseTestsEnabled'))
PACKAGE_RE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.MULTILINE)


def discover_gated_classes():
    """扫描测试源码，返回所有被 XILITAI_DB_IT 门控的测试类全限定名。"""
    found = []
    for path in sorted(TEST_SRC.rglob("*.java")):
        text = path.read_text(encoding="utf-8")
        if not any(pattern.search(text) for pattern in GATE_ANNOTATIONS):
            continue
        match = PACKAGE_RE.search(text)
        if not match:
            print("[FAIL] %s 缺少 package 声明，无法定位报告文件名" % path)
            return None
        found.append("%s.%s" % (match.group(1), path.stem))
    return found


def check_executed(fqcn):
    """核对某个门控类的 surefire 报告：存在、有用例、无 skipped/failure/error。"""
    report = REPORTS / ("TEST-%s.xml" % fqcn)
    if not report.exists():
        return "缺少 surefire 报告 %s（该类根本没被拾取执行）" % report.relative_to(ROOT)
    root = ET.parse(report).getroot()
    attr = root.attrib
    tests = int(attr.get("tests", "0"))
    skipped = int(attr.get("skipped", "0"))
    failures = int(attr.get("failures", "0"))
    errors = int(attr.get("errors", "0"))
    if tests <= 0:
        return "%s 报告里 tests=0，门控用例没有真正执行" % fqcn
    if skipped:
        return "%s 有 %d 项 skipped（门控未生效或被条件排除）" % (fqcn, skipped)
    if failures or errors:
        return "%s 有 %d 项失败 / %d 项错误" % (fqcn, failures, errors)
    return None


def main():
    gated = discover_gated_classes()
    if gated is None:
        return 1
    if not gated:
        print("[FAIL] 未发现任何 XILITAI_DB_IT 门控的真库测试类，DB 侧验证通道已失效")
        return 1

    gated_label = "、".join(fqcn.rsplit(".", 1)[-1] for fqcn in gated)
    if os.environ.get("XILITAI_DB_IT") != "1":
        print("XILITAI_DB_IT 未设为 1，门控真库用例本就跳过；本脚本发现 %d 个门控类（%s），不做执行断言"
              % (len(gated), gated_label))
        return 0

    problems = []
    executed = 0
    for fqcn in gated:
        problem = check_executed(fqcn)
        if problem:
            problems.append(problem)
            continue
        report = REPORTS / ("TEST-%s.xml" % fqcn)
        executed += int(ET.parse(report).getroot().attrib.get("tests", "0"))

    if problems:
        for problem in problems:
            print("[FAIL] %s" % problem)
        print("门控真库用例未全部执行，Backend job 的绿灯不代表 DB 侧断言跑过")
        return 1

    print("OK: %d 个门控真库测试类（%s）共 %d 项全部执行，skipped=0" % (len(gated), gated_label, executed))
    return 0


if __name__ == "__main__":
    sys.exit(main())
