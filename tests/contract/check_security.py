"""静态安全基线校验：敏感文件不入库、CI 最小权限、生产配置不回落默认密钥。"""
import os
import re
import subprocess
import sys
import yaml
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SKIP_DIRS = {".git", "node_modules", "target", "dist", ".vite", "__pycache__", ".idea", ".venv", "venv"}
GENERATED_DIR_PARTS = ("frontend", "src", "api", "generated")

SENSITIVE_FILE_PATTERNS = [
    re.compile(r"^\.env$"),
    re.compile(r"^\.env\..+$"),
    re.compile(r".*\.(?:pem|key|p12|pfx|jks|keystore)$", re.IGNORECASE),
    re.compile(r"^(?:id_rsa|id_dsa|id_ecdsa|id_ed25519|credentials\.json|service-account\.json)$", re.IGNORECASE),
]

CONTENT_PATTERNS = [
    ("私钥", re.compile(r"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----")),
    ("AWS Access Key", re.compile(r"\bAKIA[0-9A-Z]{16}\b")),
    ("GitHub Token", re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{36}\b")),
    ("GitHub Fine-grained Token", re.compile(r"\bgithub_pat_[A-Za-z0-9_]{20,}\b")),
    ("Slack Token", re.compile(r"\bxox[baprs]-[A-Za-z0-9-]{10,}\b")),
    ("Google API Key", re.compile(r"\bAIza[0-9A-Za-z_-]{35}\b")),
    ("Stripe Secret Key", re.compile(r"\bsk_live_[0-9A-Za-z]{16,}\b")),
]

IGNORE_REQUIRED = [".env", ".env.*", "!.env.example", "*.pem", "*.key"]


def is_example_env(path: Path) -> bool:
    return path.name == ".env.example"


def is_generated(path: Path) -> bool:
    return tuple(GENERATED_DIR_PARTS) in path.parts


def walk_files() -> list[Path]:
    files: list[Path] = []
    for dirpath, dirnames, filenames in os.walk(ROOT):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        base = Path(dirpath)
        for name in filenames:
            p = base / name
            if not is_generated(p.relative_to(ROOT)):
                files.append(p)
    return files


def tracked_files() -> list[Path]:
    try:
        out = subprocess.run(
            ["git", "ls-files", "-z"], cwd=ROOT, check=True, capture_output=True
        ).stdout.decode("utf-8")
    except (OSError, subprocess.CalledProcessError):
        return []
    return [ROOT / rel for rel in out.split("\0") if rel]


def read_text(path: Path) -> str | None:
    try:
        data = path.read_bytes()
    except OSError:
        return None
    if b"\x00" in data or len(data) > 2_000_000:
        return None
    return data.decode("utf-8", errors="ignore")


def check_sensitive_files(problems: list[str]) -> int:
    files = walk_files()
    for p in files:
        rel = p.relative_to(ROOT)
        if is_example_env(p):
            continue
        if any(pat.match(p.name) for pat in SENSITIVE_FILE_PATTERNS):
            problems.append(f"发现敏感文件（不应入库）：{rel.as_posix()}")
    tracked = tracked_files()
    for p in tracked:
        rel = p.relative_to(ROOT)
        if is_example_env(p):
            continue
        if any(pat.match(p.name) for pat in SENSITIVE_FILE_PATTERNS):
            msg = f"敏感文件已被 Git 跟踪：{rel.as_posix()}"
            if msg not in problems:
                problems.append(msg)
    return len(files)


def check_content(files: list[Path], problems: list[str]) -> None:
    for p in files:
        rel = p.relative_to(ROOT)
        if rel.as_posix().startswith("tests/contract/check_security.py"):
            continue
        text = read_text(p)
        if text is None:
            continue
        for label, pattern in CONTENT_PATTERNS:
            m = pattern.search(text)
            if m:
                line = text.count("\n", 0, m.start()) + 1
                problems.append(f"疑似硬编码{label}：{rel.as_posix()}:{line}")


def check_gitignore(problems: list[str]) -> None:
    path = ROOT / ".gitignore"
    if not path.is_file():
        problems.append("缺少 .gitignore")
        return
    entries = {
        line.strip()
        for line in path.read_text(encoding="utf-8").splitlines()
        if line.strip() and not line.strip().startswith("#")
    }
    missing = [entry for entry in IGNORE_REQUIRED if entry not in entries]
    if missing:
        problems.append(f".gitignore 缺少敏感文件忽略规则：{missing}")


def check_prod_config(problems: list[str]) -> None:
    prod = ROOT / "backend/src/main/resources/application-prod.yml"
    if not prod.is_file():
        problems.append("缺少 application-prod.yml")
        return
    text = prod.read_text(encoding="utf-8")
    if not re.search(r"mock-token-enabled:\s*false\b", text):
        problems.append("application-prod.yml 必须显式关闭 mock-token-enabled")
    for var in ("DB_URL", "DB_USERNAME", "DB_PASSWORD", "JWT_SECRET", "RAW_STORAGE_DIR"):
        if re.search(r"\$\{" + var + r":[^}]*\}", text):
            problems.append(f"application-prod.yml 中 {var} 不得带默认值")
    exp = ROOT / "frontend/.env.example"
    if exp.is_file():
        for i, line in enumerate(exp.read_text(encoding="utf-8").splitlines(), 1):
            s = line.strip()
            if not s or s.startswith("#") or "=" not in s:
                continue
            key = s.split("=", 1)[0].strip()
            if not key.startswith("VITE_"):
                problems.append(f"frontend/.env.example:{i} 仅允许公开的 VITE_ 变量，发现 {key}")
            if re.search(r"(?i)(secret|password|private|credential)", key):
                problems.append(f"frontend/.env.example:{i} 变量名疑似含敏感词：{key}")


def permissions_are_read_only(perms: object) -> bool:
    if perms is None:
        return True
    if isinstance(perms, str):
        return perms.strip() == "read-all"
    if isinstance(perms, dict):
        return all(str(v).strip() in {"read", "none"} for v in perms.values())
    return False


def check_ci(problems: list[str]) -> None:
    ci = ROOT / ".github/workflows/ci.yml"
    if not ci.is_file():
        problems.append("缺少 .github/workflows/ci.yml")
        return
    raw = ci.read_text(encoding="utf-8")
    if "pull_request_target" in raw:
        problems.append("CI 不得使用 pull_request_target（会向不可信 PR 暴露仓库写权限与密钥）")
    try:
        doc = yaml.safe_load(raw)
    except yaml.YAMLError as exc:
        problems.append(f"ci.yml 无法解析：{exc}")
        return
    if not isinstance(doc, dict):
        problems.append("ci.yml 顶层不是映射")
        return
    if "permissions" not in doc or not permissions_are_read_only(doc.get("permissions")):
        problems.append("ci.yml 顶层 permissions 必须显式声明且仅只读")
    contents = (doc.get("permissions") or {}).get("contents") if isinstance(doc.get("permissions"), dict) else None
    if contents not in {"read", "none"}:
        problems.append("ci.yml 顶层 permissions.contents 必须为 read 或 none")
    jobs = doc.get("jobs") or {}
    if not isinstance(jobs, dict) or not jobs:
        problems.append("ci.yml 缺少 jobs")
        return
    security_step_found = False
    for job_name, job in jobs.items():
        if not isinstance(job, dict):
            continue
        if "permissions" in job and not permissions_are_read_only(job.get("permissions")):
            problems.append(f"ci.yml job {job_name} 的 permissions 不得包含写权限")
        for step in job.get("steps") or []:
            if not isinstance(step, dict):
                continue
            uses = str(step.get("uses") or "")
            if uses.startswith("actions/checkout@"):
                with_cfg = step.get("with") or {}
                if with_cfg.get("persist-credentials") is not False:
                    problems.append(f"ci.yml job {job_name} 的 checkout 必须设置 persist-credentials: false")
            run = str(step.get("run") or "")
            if "check_security.py" in run:
                security_step_found = True
    if not security_step_found:
        problems.append("ci.yml 必须执行 tests/contract/check_security.py")


def main() -> int:
    problems: list[str] = []
    count = check_sensitive_files(problems)
    files = walk_files()
    check_content(files, problems)
    check_gitignore(problems)
    check_prod_config(problems)
    check_ci(problems)
    if problems:
        print("FAIL: 安全基线校验未通过")
        for problem in problems:
            print("  - " + problem)
        return 1
    print(f"OK: security baseline passed ({count} files scanned; no sensitive files; prod config hardened; CI least-privilege)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
