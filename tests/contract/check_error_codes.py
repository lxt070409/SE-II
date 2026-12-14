"""校验前端错误文案表与后端 ErrorCode 枚举的码集合、文案完全一致。"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
JAVA = ROOT / "backend/src/main/java/com/xilitai/common/web/ErrorCode.java"
TS = ROOT / "frontend/src/api/errorMessages.ts"

def parse_java(text: str) -> dict[int, str]:
    result: dict[int, str] = {}
    pattern = re.compile(r'^\s*[A-Z_]+\s*\(\s*(\d+)\s*,\s*HttpStatus\.[A-Z_]+\s*,\s*"([^"]*)"\s*\)\s*[,;]')
    for line in text.splitlines():
        m = pattern.match(line)
        if m:
            result[int(m.group(1))] = m.group(2)
    return result

def parse_ts(text: str) -> dict[int, str]:
    result: dict[int, str] = {}
    pattern = re.compile(r'^\s*(\d+)\s*:\s*([\'\"])(.*?)\2\s*,?\s*$')
    for line in text.splitlines():
        m = pattern.match(line)
        if m:
            result[int(m.group(1))] = m.group(3)
    return result

def main() -> int:
    java = parse_java(JAVA.read_text(encoding="utf-8"))
    ts = parse_ts(TS.read_text(encoding="utf-8"))
    java.pop(0, None)  # SUCCESS 不是错误提示
    problems: list[str] = []
    missing = sorted(set(java) - set(ts))
    extra = sorted(set(ts) - set(java))
    if missing:
        problems.append(f"前端缺少错误码: {missing}")
    if extra:
        problems.append(f"前端多出错误码: {extra}")
    for code in sorted(set(java) & set(ts)):
        if java[code] != ts[code]:
            problems.append(f"{code}: 后端={java[code]!r} 前端={ts[code]!r}")
    if problems:
        print("FAIL: 错误码映射不一致")
        for p in problems:
            print("  - " + p)
        return 1
    print(f"OK: {len(java)} error codes match ErrorCode.java exactly")
    return 0

if __name__ == "__main__":
    sys.exit(main())
