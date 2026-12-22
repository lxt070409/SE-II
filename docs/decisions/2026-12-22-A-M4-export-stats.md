# A 成员 M4 阶段交付记录：管理端导出中心、质量统计与安全基线

- 日期：2026-12-22
- 负责人：A（P1 任务与用户管理 / 契约 owner）
- 分支：`feat-a-m4-export-stats`
- 依据：`contracts/openapi.yaml`（49 paths / 63 operations）、`docs/data-dictionary.md`、《项目设计说明书 v1.8》与《项目分工与对接说明 v2.1》（Box 共享版本）

## 1. M4 范围与本分支交付

本阶段 A 的职责是管理端 UC-17（导出成果）与 UC-18（质量统计）页面，消费 C 域契约 `export.create`、`export.get`、`quality.stats`，并补齐 A 横向负责的安全基线、CI 与文档同步。

### 1.1 前端导出中心（UC-17 管理端入口）

- 新增路由 `/admin/exports`（`admin-exports`，角色 `ADMIN`）与 `frontend/src/views/admin/ExportCenterView.vue`；`AdminShell` 导航新增“导出中心”。
- 页面流程：选择 `FROZEN` 状态任务（支持 `?taskId=` 直达，非冻结任务仅提示并禁用提交）→ 加载该任务文书（支持 `?docId=` 预选）→ 六格式多选（JSON / XLSX / SVG / PNG / JPG / ZIP）→ 可选文件名（≤200 字符，禁止路径分隔符与控制字符）、指南版本（≤32 字符）、是否包含关系图 → 校验后调用 `POST /documents/{docId}/exports`。
- 导出任务状态展示：`PENDING 排队中 / RUNNING 处理中 / DONE 已完成 / FAILED 失败`；非终态用 1.5s 间隔轮询 `GET /exports/{exportId}`，最多 120 次，超时给出可恢复提示；组件卸载或重新提交时取消旧轮询。
- 仅 `DONE` 且返回 `fileUrl` 时可下载：`downloadFile` 带 Bearer 令牌请求，解析 `Content-Disposition` 的 `filename*`/`filename` 文件名，`saveBlobAsFile` 触发浏览器下载；页面提示不提供匿名链接。
- 任务详情页 `TaskDetailView.vue` 在任务 `FROZEN` 时展示“导出成果”“查看统计”入口，带 `taskId` 跳转。
- 支撑模块：`frontend/src/api/admin.ts`（导出/统计类型与请求）、`frontend/src/api/http.ts`（`downloadFile`、错误解析）、`frontend/src/utils/adminExports.ts`（格式/状态映射、表单校验、payload 构建、可取消轮询）、`frontend/src/utils/browserDownload.ts`、`frontend/src/stores/adminExports.ts`。

### 1.2 前端质量统计（UC-18 管理端入口）

- 新增路由 `/admin/statistics`（`admin-statistics`，角色 `ADMIN`）与 `frontend/src/views/admin/QualityStatsView.vue`；`AdminShell` 导航新增“质量统计”。
- 筛选：任务（`taskId`）、起止日期（校验起始不晚于截止）、统计维度 `DOC`（按文书）/`TASK`（按任务）/`ANNOTATOR`（按标注员），调用 `GET /quality/stats`。
- 展示：统计时点（`computedAt`，带时区格式化）、对象/标注员、命题一致率、关系一致率、综合一致率、样本量、可比性（可比/样本不足）；`comparable !== true` 时显示“样本不足”而非百分比，百分比保留两位小数。
- 页面附口径说明：完全一致=该文书全部标注版本在命题与关系上均无分歧；一致率=匹配项数/统一文本总项数；只读、仅科研侧、排除教学数据、历史报表不被覆盖；报表归档导出待 C 端契约补齐（当前无对应端点）。
- 支撑模块：`frontend/src/utils/qualityStats.ts`、`frontend/src/api/admin.ts`。

### 1.3 Mock 与契约先行说明

- 当前仓库 `backend/src/main/java/com/xilitai/export/` 仅有 `.gitkeep`，C 域 `export.create` / `export.get` / `quality.stats` 尚未实现。A 按 `contracts/openapi.yaml` 完成页面与 API 封装，开发环境使用 `frontend/src/mocks/exportHandlers.ts` 的 MSW mock（`FROZEN` 任务 9101、文书 9201/9202；`ACTIVE` 任务 9102、文书 9203；导出状态经两次轮询进入 `DONE`；统计含样本不足用例）。
- 契约中 `export.get` 的 `fileUrl` 指向文件下载地址；openapi 未定义单独下载端点，mock 的 `GET /api/v1/exports/{exportId}/file` 仅用于开发演示，**不是契约端点**，后端实现时须由 C 明确下载入口并同步契约。
- 后端 C 接入时需保证：非 `FROZEN` 文书返回 `4002`；非法格式/空格式返回 `9002`；未认证 `1001`、无权限 `1002`。

## 2. 安全基线与 CI 加固

- 新增 `tests/contract/check_security.py`（Python + PyYAML），已通过：扫描 543 个文件，无敏感文件、生产配置加固、CI 最小权限。检查项：
  1. 工作区与 `git ls-files` 中不得出现 `.env` / `.env.*`（`.env.example` 除外）、`*.pem` / `*.key` / `*.p12` / `*.pfx` / `*.jks` / `*.keystore`、`id_rsa*` 等敏感文件；
  2. 不得出现私钥、AKIA、GitHub token（`ghp_`/`gho_`/`ghu_`/`ghs_`/`ghr_`/`github_pat_`）、Slack token、Google API key、Stripe secret key 等硬编码密钥模式；
  3. `.gitignore` 必须包含 `.env`、`.env.*`、`!.env.example`、`*.pem`、`*.key`；
  4. `backend/src/main/resources/application-prod.yml` 必须显式 `mock-token-enabled: false`，`DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`JWT_SECRET`、`RAW_STORAGE_DIR` 不得有默认值；
  5. `frontend/.env.example` 只允许 `VITE_` 前缀变量且不含敏感词；
  6. `.github/workflows/ci.yml` 顶层权限只读、不使用 `pull_request_target`、所有 `actions/checkout` 设置 `persist-credentials: false`、必须执行 `check_security.py`。
- `.gitignore` 增加本地环境与密钥忽略段：`.env`、`.env.*`、`!.env.example`、`*.pem`、`*.key`、`*.p12`、`*.pfx`、`*.jks`、`*.keystore`。
- `.github/workflows/ci.yml`：三处 `actions/checkout` 增加 `persist-credentials: false`；contract job 新增步骤“Validate security baseline”执行 `python tests/contract/check_security.py`。

## 3. 文档同步

- `README.md`：契约规模更新为 49 paths / 63 operations；测试计数更新为后端 39 类 260 tests（未设 `XILITAI_DB_IT=1` 本地执行 222 项，跳过 6 个门控真库测试类共 38 项）、前端 73 项（annotation-m1 22 + workbench-m2 19 + adjudication-m3 19 + admin-m4 13）；目录树、路由 23 条、CI 安全步骤、当前状态（A M4 页面按契约+MSW 完成、C 导出/统计待实现、`adjudication.freeze` 已落地但未接入 `TaskService#syncFrozenStatusByDocument`）与文档说明（两份 docx 通过 Box 共享、不纳入仓库）同步。
- `contracts/openapi.yaml` 顶部 `info.description`：A 25 / B 13 / C 7（导出与统计待 M4 实现）/ D 18，端点总数 63（49 paths）。
- 本记录：`docs/decisions/2026-12-22-A-M4-export-stats.md`。
- 未纳入提交的本机教学/答辩资料：`docs/decisions/2026-12-17-design-defense-decisions.md`、`docs/defense/`（非 A M4 范围，保持未跟踪）。

## 4. 验证结果

- 前端：`cd frontend && npm test` → 73 项通过（含 `admin-m4.regression.ts` 13 项：表单校验、payload、轮询超时/取消、mock 导出闭环、下载、store、统计筛选与样本不足展示、权限与错误码）；`npm run build` 成功。
- 契约与安全静态脚本：`python tests/contract/check_openapi.py` → OK（49 paths / 63 operations / 63 unique operationIds）；`check_error_codes.py` → OK（52 error codes）；`check_mapper_sql.py` → OK（schema 37 表、18 mapper / 158 语句、seed 19 处、res_guide 2 版本）；`check_security.py` → OK。
- 后端未做 M4 生产代码改动（C 域待实现）；此前在本分支/基线运行 `mvn -B clean test`：39 类 260 tests，本地执行 222 项、门控 6 类 38 项跳过，0 失败。

## 5. 遗留与对接

- **C 后端缺口**：`export.create`、`export.get`、`quality.stats` 未实现；`export` 包仅占位；导出下载入口未在契约定义；`res_quality_stat` 统计落库与报表归档导出待补契约。前端页面已在 mock 下可用，C 落地后联调。
- **冻结联动缺口（M3 遗留）**：`FreezeService` 仍直接读任务状态而未调用 `TaskService#syncFrozenStatusByDocument`，任务不会在文书冻结后变为 `FROZEN`，将影响导出中心对“已冻结任务”的筛选。
- **Mock 文件端点**：`GET /exports/{exportId}/file` 只存在于 MSW mock，不是契约；联调时需与 C 统一。
- 未创建 PR：分支已具备复核条件后可按协作约定由 C 评审合入 develop。
+
## 6. 合并后核对（2026-12-22）

- PR #59 合入 develop（`5f36c7c`）后本地 pull 核对：`contracts/openapi.yaml` 实际为 **50 paths / 64 operations / 64 unique operationIds / 672 refs**（新增 `teach.createSampleFromFreeze`，D 域 auth 3 + teach 16 = 19；A 25 / B 13 / C 7 / D 19）；本文第 3 节记录的是提交当时的 49/63 口径。
- PR #56（M3 修复）已落地：`FreezeService` 在冻结事务内调用 `TaskService#syncFrozenStatusByDocument(docId)`，第 5 节所列冻结联动缺口已关闭；`export.create` / `export.get` / `quality.stats` 仍待 C 实现（`backend/src/main/java/com/xilitai/export/` 仍仅 `.gitkeep`）。
- 合并后验证：后端 `mvn -B clean test` → 39 个测试类 276 tests（本地执行 238 项，门控 6 类 38 项跳过），0 失败；前端 `npm test` → 74 项通过；契约检查 → 50 paths / 64 operations，错误码 52，mapper 19 个 / 159 语句，安全基线通过。
- `README.md` 与 `contracts/openapi.yaml` 的契约规模、测试计数、教学端点数量、冻结核对状态已按合并后仓库现状同步。
- Box 共享文档最新仍为《项目分工与对接说明 v2.1》与《项目设计说明书 v1.8》（2026-12-18），其中 48 paths / 62 端点、C 域 6 端点、35 类 229 tests、C freeze 占位等口径已落后于 develop，需要更新（本记录只登记差异，文档正文由团队在 Box 更新）。
