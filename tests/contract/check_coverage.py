#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""全后端行覆盖率门禁（CI，A 域 tests/contract）。

解析 JaCoCo 汇总报告 backend/target/site/jacoco/jacoco.xml（mvn -Pcoverage test 生成），
取 report 级 LINE 计数器判定全后端行覆盖率是否 >= 70%；分支覆盖率仅作参考打印，不设门槛。
报告缺失、解析失败、缺少 LINE 计数器或低于阈值均打印清晰原因并以非零退出。

用法：
    python tests/contract/check_coverage.py                                  # 默认报告路径从仓库根解析，任意 cwd 可运行
    python tests/contract/check_coverage.py --report path/to/jacoco.xml      # 指定报告（相对路径按当前 cwd 解析）
"""
import argparse
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_REPORT = ROOT / "backend" / "target" / "site" / "jacoco" / "jacoco.xml"
LINE_THRESHOLD_PERCENT = 70  # 全后端行覆盖率门槛（%），不设分支门槛


def read_counter(root, counter_type):
    """读取 report 顶层的 counter（missed, covered）；缺失或非法返回 None。"""
    for counter in root.findall("counter"):
        if counter.get("type") != counter_type:
            continue
        missed_raw = counter.get("missed")
        covered_raw = counter.get("covered")
        try:
            missed = int(missed_raw)
            covered = int(covered_raw)
        except (TypeError, ValueError):
            return None
        if missed < 0 or covered < 0:
            return None
        return missed, covered
    return None


def format_coverage(covered, missed):
    total = covered + missed
    if total == 0:
        return "N/A（无度量项）"
    percent = covered * 100.0 / total
    return "%d/%d = %.2f%%" % (covered, total, percent)


def check_report(report_path, threshold_percent=LINE_THRESHOLD_PERCENT):
    """校验报告并打印结果；通过返回 0，失败返回 1。"""
    if not report_path.is_file():
        print("[FAIL] 覆盖率报告不存在：%s" % report_path)
        print("       请确认以 mvn -B -Pcoverage test 运行了后端测试（coverage profile 生成 JaCoCo 报告）")
        return 1
    try:
        root = ET.parse(report_path).getroot()
    except (ET.ParseError, OSError) as exc:
        print("[FAIL] 覆盖率报告无法解析：%s（%s）" % (report_path, exc))
        return 1
    if root.tag != "report":
        print("[FAIL] 覆盖率报告格式异常：%s 根节点为 <%s>，期望 <report>" % (report_path, root.tag))
        return 1

    line = read_counter(root, "LINE")
    if line is None:
        print("[FAIL] 覆盖率报告缺少有效的 report 级 LINE 计数器：%s" % report_path)
        return 1
    line_missed, line_covered = line
    line_total = line_covered + line_missed
    branch = read_counter(root, "BRANCH")

    print("JaCoCo report: %s" % report_path)
    print("全后端行覆盖率: covered=%d total=%d (%s)" % (line_covered, line_total, format_coverage(line_covered, line_missed)))
    if branch is None:
        print("全后端分支覆盖率（参考）: N/A（报告无 BRANCH 计数器）")
    else:
        print("全后端分支覆盖率（参考，不设门槛）: covered=%d total=%d (%s)" % (branch[1], branch[0] + branch[1], format_coverage(branch[1], branch[0])))
    print("行覆盖率阈值: %d%%（整数交叉相乘判定：covered * 100 >= 阈值 * total）" % threshold_percent)

    if line_total == 0:
        print("[FAIL] 覆盖率报告 LINE 计数器 total=0，无法证明任何行被覆盖（视为未执行测试）")
        return 1
    # 用整数交叉相乘比较，避免浮点误差：covered / total >= threshold / 100
    if line_covered * 100 < threshold_percent * line_total:
        print("[FAIL] 全后端行覆盖率 %.2f%% 低于 %d%% 门槛" % (line_covered * 100.0 / line_total, threshold_percent))
        return 1
    print("PASS: 全后端行覆盖率 %.2f%% >= %d%%" % (line_covered * 100.0 / line_total, threshold_percent))
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description="全后端行覆盖率 >= %d%% 门禁（解析 JaCoCo jacoco.xml）" % LINE_THRESHOLD_PERCENT)
    parser.add_argument("--report", default=None, help="jacoco.xml 路径；缺省为 <仓库根>/backend/target/site/jacoco/jacoco.xml")
    args = parser.parse_args(argv)
    report_path = Path(args.report).expanduser() if args.report else DEFAULT_REPORT
    if not report_path.is_absolute():
        report_path = (Path.cwd() / report_path).resolve()
    return check_report(report_path)


if __name__ == "__main__":
    sys.exit(main())
