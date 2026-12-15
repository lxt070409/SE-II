# 2026-12-15 演示账号口径与文档基线推进

## 背景

D 的 M1 合入（PR #28 与其后 4 个提交）与 B 的前端 M1（PR #29）落地后，仓库现状与两份交付文档、`README.md`、决策记录 D6 之间出现 7 处口径不一致：契约端点与错误码数量、认证实现状态、教学域落地状态、测试基线、演示账号口令、CI 门禁范围、后端方法命名。本记录固化修订决定，并解除 D6 中与现状冲突的两条。

## 决定

1. **解除 D6 的部分条款**：D6（2026-12-13）规定「mock 账号不写入后端、不写入 seed 口令」，并给出 `annotator / anno123`、`adjudicator / adj123`。真实登录落地后该条款不再成立：演示账号需要同时支持 JWT 真实登录与 MSW mock，否则关闭 mock 就无法演示。现统一为——`admin / admin123`、`annotator / annotator123`、`adjudicator / adjudicator123`、`teacher / teacher123`、`student / student123`、`annotator2 / annotator2pass`，口令一律不少于 8 位，`sys_user_credential` 存 BCrypt（cost=10）散列，由 `seed.sql` 写入。D6 的其余条款（仅 DEV 启用 MSW、token 形如 `mock.<loginName>.<ts>`、生产构建不含 mock 逻辑）继续有效。`backend/src/main/resources/db/seed.sql` 的注释改为指向本记录。
2. **错误码**：与 `ErrorCode.java` 对齐为 52 个；50xx 由原占位 `5001 TEACH_NOT_FOUND` / `5002 TEACH_STATUS_INVALID` 重定义为 10 个具体教学业务码（5001 练习未发布 … 5010 可重作次数已用尽）。规则固化为：**未发布的占位码可由本域 owner 重定义并周知，已发布码一律不复用**;「部分成功」语义不占用 5006，待 M4 由 D 另立码并补契约。
3. **接口数量**：以 `contracts/openapi.yaml` 为准，42 paths / 56 operations / 585 refs（`check_openapi.py` 实证）。新增的 5 个端点为 `auth.me`、`teach.getSample`、`teach.freezeSample`、`teach.withdrawExercise`、`teach.getClassStats`。
4. **认证口径**：由「设计目标」改为「已落地」。JWT HS256，claims 为 `sub` / `roles` / `activeRole` / `iat` / `exp`，不设 `scope` claim，任务与班级授权范围在服务层判定；与 `MockTokenAuthFilter` 双轨（`xilitai.auth.mock-token-enabled` 默认 `true`，生产设为 `false`）。退出登录黑名单与滑动续期仍为设计目标。
5. **测试基线与门禁**：当前为契约 2 脚本、后端 17 个测试类 97 tests、前端 `npm run build`（含 `vue-tsc`）与 `npm test`（22 项标注域回归）。CI 的 Frontend job 增加 `npm test` 步骤，使 B 的回归进入合并门禁。
6. **后端方法命名**：`operationId` 的「域.动词」由 Controller 类承载域、方法承载动词，允许省略域前缀并按 REST 惯例命名（`teach.listSamples` → `SampleController#list`、`teach.getSample` → `#detail`、`teach.getClassStats` → `StatController#stats`）；PR 评审核对「每个 operationId 有且仅有一个后端方法、路径与 HTTP 方法一致」，不要求与 operationId 字面同名。同一 operationId 因内容协商有多个实现时以动词后缀消歧（`task.importDocument` 的 multipart 与 JSON 实现分别为 `importDocument` / `importText`）。
7. **文档基线**：《项目设计说明书》推进为 V1.3（文件 `项目设计说明书_v1.3.docx`），《项目分工与对接说明》推进为 V1.6（文件 `项目分工与对接说明_v1.6.docx`），日期 2026-12-15，两份文档与 `README.md` 互引一致。

## 后续

- `teach.*` 与 `auth.logout` 的响应 `data` 在契约层仍只写为 `ApiResponse`，未建模为具体 `*Response`，与命名规则不符——由 D 在 openapi v1 冻结前补齐，并同步分工说明第 11.2 章。
- `frontend/scripts/run-tests.mjs` 直接 `import esbuild`，但 `esbuild` 未列入 `frontend/package.json` 的 `devDependencies`（当前靠 Vite 的传递依赖可解析）。由 B 显式声明版本，避免上游升级后回归跑器断裂。
- C 域 6 个端点（`adjudication.compare` / `decide` / `freeze`、`export.create` / `get`、`quality.stats`）仍只有契约，关闭 MSW 后 B 的裁定与导出页面拿不到数据，属 M3/M4 计划内，验收演示须保持 MSW 开启。
- 设计说明书主键 `CHAR(32)` 与契约 `int64` 的口径差（2026-12-14 记录遗留）仍待 C 定 schema。

## main 同步与复测（同日追加）

- B 的前端分支已经合入主干：`codex/b-m1-frontend`（tip `7b63c6f`）经 PR #29 合入 develop（`4ef974a`），随后 `bf48e8d` 清理 `frontend/src/mocks/handlers.ts` 的未用类型导入；develop 经 PR #30 合入 main（`7bd1ade`）。`git diff origin/develop origin/main` 为空，即 **main 与 develop 内容完全一致**，远端 `codex/b-m1-frontend` 分支已删除。因此本记录的口径基线从「develop + 待合并的 PR #29」改为「main = develop = `bf48e8d`」。
- 在 main（`7bd1ade`）上复跑，与上述基线一致：`check_openapi.py` → 42 paths／56 operations／56 唯一 operationId／585 refs；`check_error_codes.py` → 52 码与 `ErrorCode.java` 同文案；`mvn -B test` → 17 个测试类 97 tests、BUILD SUCCESS；`npm run build`（含 `vue-tsc`）通过。
- main 上的 `npm test` 在 Windows 直接失败：`frontend/scripts/run-tests.mjs` 用 `execFileSync` 调 `node_modules/.bin/esbuild`，该文件在 Windows 是 `#!/bin/sh` 包装脚本，报 `ENOENT: spawnSync ...\node_modules\.bin\esbuild`（Linux CI 上是符号链接到真实二进制，故 CI 不受影响）。本记录第 5 条的 CI 门禁要生效，须同时合入该跑器修复。
- `teach.*` 与 `auth.logout` 共 13 个端点的响应 `data` 在 main 上仍只写为 `ApiResponse`（仅 `auth.login`／`auth.me` 已建模），与「后续」第 1 条相符。
- 6 个演示账号的口令与 `seed.sql` 中的 BCrypt 散列逐条 `BCrypt.checkpw` 验证匹配（cost=10），前端 MSW `handlers.ts` 的 5 个 mock 口令与之一致（`annotator2` 仅存在于真实登录）。

## 修订文件

- `README.md`：版本行、仓库结构（前端 tests/scripts、workbench/adjudication 落地状态、diagram 渲染）、快速开始（本地校验命令）、接口契约命名条、当前仓库状态、协作环境、测试与验收。
- `.github/workflows/ci.yml`：Frontend job 新增 `Run annotation regression suite`（`npm test`）。
- `backend/src/main/resources/db/seed.sql`：凭证注释改指本记录。
- `frontend/scripts/run-tests.mjs`：改用 esbuild JS API 并将中间产物写入 `node_modules/.cache`，修复 Windows 下 `.bin` 包装脚本无法 spawn 与杀软拦截 `%TEMP%` 写入导致的回归无法运行。
- 两份 Word 文档：见「文档基线」。
- 落地位置：以上修订基线为 main（`7bd1ade`）的分支 `fix/a-baseline-align`（跑器修复 + 文档/CI/注释对齐），合入 develop 后 CI 的 `npm test` 门禁方能生效。
