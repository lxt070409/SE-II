# 法律论证标注与教学支持系统 · 析理台

软件工程与计算 II · 项目分工与对接说明 v2.5 · 项目设计说明书 V2.2（2027-01-01）

面向法学论证教学与研究的标注平台：管理员创建任务、导入文书并确认提取结果；标注员把文书切分为片段、标注命题与关系、绘制论证图示并提交；裁定者对多轮标注做比对、逐条裁定并冻结定稿；成果侧导出数据与质量统计。教学侧用标准答案组织练习、自动比对并给出一致率与班级学情，教学数据与科研标注库相互隔离。



## 用例与分工

| 成员 | 用例包 | 用例 | 业务域 | 主责交付 |
| --- | --- | --- | --- | --- |
| A | P1 用户与任务管理 | UC-01～06 | 任务创建、文书导入与提取确认、标签体系、分配、用户与班级、领取工作台 | 任务域 API + 管理端前端 + 解析模块 |
| B | P2 正式标注 | UC-07～12 | 切分、命题标注、关系标注、论证图示、提交、待裁定清单 | 标注工作台前端 + 标注域 API + 图示组件 |
| C | P3 冲突裁定 + P4 成果与质量 | UC-13～18 | 多版本比对、命题/关系裁定、冻结定稿、导出、质量统计 | 裁定域 API + 导出引擎 + 统计服务（裁定页面由 B 实现） |
| D | P5 教学练习 + 登录 | UC-19～24 | 标准答案、练习发布、学生作答、比对反馈、班级学情、登录 | 教学域全栈 + 认证服务 + 测试体系 |

科研侧流程不可逆，按 A→B→C 交接：创建 → 标注 → 裁定 → 冻结 → 导出。教学侧（D）数据独立，不进入科研标注库。

横向职责与备份：A 项目负责人（契约 owner、CI、里程碑），备份 C；B 前端负责人（组件库、视觉规范），备份 D；C 数据负责人（数据模型、导出格式、持久化规范），备份 A；D 质量负责人（测试计划、188 项回归基线、验收），备份 B。每个 UC 的 PR 由备份成员评审。

## 技术选型

| 层 | 选型 | 说明 |
| --- | --- | --- |
| 前端 | Vue 3.5 + Vite 7 + Pinia 3 + Vue Router 4，TypeScript 5.9，SVG 自绘图示 | 组件化与状态管理；视觉 token 与组件样式继承 `docs/DESIGN.md`（天青浅蓝玻璃版） |
| 后端 | Spring Boot 3.5.6（Java 17）+ MyBatis 3 + MySQL 8 | Controller / Service / Mapper 三层；统一响应、全局异常、参数校验、事务与权限拦截 |
| 文件解析 | 独立 `parse` 模块：TXT / DOCX / PDF / 粘贴文本 | PDF 尽力提取，不完整时返回可读原文供管理员人工修正，不阻塞任务创建 |
| 认证 | JWT Bearer（HS256，claims：`sub` / `roles` / `activeRole` / `iat` / `exp`）+ 可配置 mock token | 角色 `ADMIN` / `ANNOTATOR` / `ADJUDICATOR` / `TEACHER` / `STUDENT`；同一账号可兼任，授权按激活角色与任务/班级范围判断；`xilitai.auth.mock-token-enabled` 默认 `true`，接受 `Bearer mock.<loginName>.<activeRole>.<ts>`（M2 起携带本次进入角色；兼容旧两段式 `mock.<loginName>.<ts>`，此时按 `sys_user.user_type` 的主角色解析），生产部署应关闭 |
| 契约 | `contracts/openapi.yaml` | 契约先行，唯一事实源（58 paths / 72 operations / 52 error codes，info.version 1.0.0）；前端客户端由 `npm run api:generate` 生成到 `frontend/src/api/generated/`（gitignored） |
| 测试 | 当前：JUnit 5 后端测试（54 类 507 tests；未设 `XILITAI_DB_IT=1` 时本地执行 462 项，跳过 8 个门控真库测试类共 45 项；含上下文装配自检、鉴权双通道一致性与 mock 令牌激活角色链路用例；`-Pcoverage` 生成 JaCoCo 报告；当前全量基线（54 类 507 tests，本地执行 462、门控跳过 45）实测全后端行覆盖 87.70%（5413/6172）、分支 72.88%、D 域行 84.5%，CI 已由 `tests/contract/check_coverage.py` 强制全后端行覆盖 ≥70%）+ 门控 DB 侧集成测试 8 类 45 项（`SchemaConsistencyIT`、`AdjudicationPersistenceIT`、`AdjudicationFreezeDatabaseTest`、`AnnotationSubmissionDatabaseTest`、`AnnotationWorkspaceDatabaseTest`、`AdminTaskFlowIT`、`TaskFreezeLinkageIT`、`ResearchTeachingIsolationIT`，覆盖 `@EnabledIfEnvironmentVariable` 与 `@EnabledIf` 两种门控），需 `XILITAI_DB_IT=1`，CI 已开启并断言其确实执行 + 契约、SQL、安全与覆盖率校验脚本（6 个，含 `tests/contract/check_coverage.py`）+ 前端类型检查与构建 + 前端域回归（`npm test`，114 项） | 回归跑器为 `frontend/scripts/run-tests.mjs`（esbuild 打包 + `node:test`）；Vitest 与 CDP 回归尚未落地；黑盒脚本已落 A 域 `tests/e2e/admin-m5.md`（UC-01～06）、B 域 `tests/e2e/annotation.md`（UC-07～12）、C 域 `tests/e2e/adjudication-export.md`（UC-13～18）、D 域 `tests/e2e/teach-login.md`（UC-19～24），当前覆盖 UC-01～24 全量；A 域 `admin-m5.md` 已于 2026-12-31 用 Playwright + Edge 在真实前后端执行通过（17/17 用例、167/167 检查项，证据 `tests/e2e/evidence/admin-m5/`）；B 域 [UC-07～12](tests/e2e/annotation.md#正式验收记录) 与 [38 项交互基线](tests/e2e/baseline-188/results/annotation-B.md) 已通过 Edge 真库验收；C 域 UC-13～18 与 D 域 UC-19～24 的正式验收记录均已回填；A 域 B-019～B-066 共 48/48 通过（[结果](tests/e2e/baseline-188/results/a-admin-2027-01-02.md)），C 域补测 B-108～B-146 共 32/32 通过（含 B-139/B-140，[结果](tests/e2e/baseline-188/results/c-adjudication-2027-01-02.md)），按编号合并后 188 项基线 160/188 通过、28 项待核（公共 3、D 25）；全后端行覆盖 87.70%、D 域行 84.5%，均达 ≥70% 门槛，CI 覆盖率门禁已接入（`mvn -B -Pcoverage test` + `check_coverage.py`） |

## 仓库结构

第 12 章的 `xilitai/` 即本仓库根目录；方括号内为目录 Owner，路径同时作为 CODEOWNERS 条目。括号内落地状态以 2027-01-02 仓库现状为准。

```text
SE-II/
├─ frontend/                      [B] Vue 3.5 + TypeScript + Vite 7
│  ├─ src/api/                    [各域] http.ts / auth.ts / admin.ts / teach.ts / annotation.ts / errorMessages.ts + generated/（生成客户端，gitignored）
│  ├─ src/auth/                   [D] 会话模型 session.ts
│  ├─ src/styles/                 [B] tokens.css / base.css
│  ├─ src/components/             [B] GlassCard / Drawer / Modal / Dropdown / Tooltip / ToastHost / SegTools / GuideDrawer / useToast
│  │  └─ diagram/                 [B] ArgumentDiagram.vue（SVG 论证图示，配 utils/diagramLayout.ts 纯函数布局）+ types.ts
│  ├─ src/utils/                  [B] segmentation.ts / relationGraph.ts / draftIntegrity.ts / diagramLayout.ts；[A] adminExports.ts / qualityStats.ts / browserDownload.ts
│  ├─ src/mocks/                  [B] MSW mock：browser.ts / handlers.ts / annotationHandlers.ts / annotationMockBridge.ts；[A] exportHandlers.ts（导出与统计 mock）
│  ├─ src/stores/                 [各域] Pinia：auth.ts（D）、annotation.ts（B，工作台草稿与冲突态）、adminExports.ts（A，导出任务与轮询）
│  ├─ src/router/                 [B] 路由与角色守卫（23 条路由记录，含 /teach 7 个子路由）
│  ├─ tests/ · scripts/           [各域] annotation-m1.regression.ts（22 项）+ workbench-m2.regression.ts（20 项）+ adjudication-m3.regression.ts（22 项）+ admin-m4.regression.ts（18 项）+ export-m4.regression.ts（9 项）+ quality-m4.regression.ts（5 项）+ teach-m4.regression.ts（18 项，共 114 项）、run-tests.mjs
│  └─ src/views/
│     ├─ admin/                   [A] TaskListView / TaskWizardView / TaskDetailView / UserAdminView / ClassAdminView / ExportCenterView / QualityStatsView（已落地）
│     ├─ workbench/               [B] WorkbenchView（UC-07～12，已落地，MSW mock 先行）+ WorkbenchDevMenu；WorkbenchPlaceholderView 未挂路由
│     ├─ adjudication/            [B] AdjudicationQueueView（待裁定清单）+ AdjudicationView（/adjudication/:docId，比较/裁定/冻结裁定台，含统一构图确认与发布）已落地；配套 AdjudicationFreezePanel / UniformSegmentationPanel 等组件
│     └─ teach/                   [D] SampleList / SampleDetail / SampleNew / ExerciseList / ExerciseDetail / StatView + TeachLayout
├─ backend/                       Spring Boot 3.5.6（Java 17），包根 com.xilitai
│  └─ src/main/
│     ├─ java/com/xilitai/
│     │  ├─ common/web/           [A] ApiResponse / BusinessException / ErrorCode / GlobalExceptionHandler / PageVO / AuthContext / MockTokenAuthFilter
│     │  ├─ common/security/      [D] JWT 签发解析 / JwtAuthInterceptor / SecurityService / AuthUserContext
│     │  ├─ auth/                 [D] 登录 UC-24（已落地）
│     │  ├─ task/                 [A] 任务域 UC-01～06（已落地）
│     │  ├─ user/                 [A] 用户管理 UC-05（已落地）
│     │  ├─ classes/              [A] 班级与成员 UC-05（已落地）
│     │  ├─ parse/                [A] ParserFactory + Txt/Docx/PdfParser + CandidateExtractor（已落地）
│     │  ├─ annotation/           [B] 标注域 UC-07～12 已接通：工作台三栏读写、草稿 CAS、提交/撤回、待裁定队列、我负责的在办文书、统一切分候选与发布（PR #44 + M2 补齐）
│     │  ├─ adjudication/         [C] 裁定域 UC-13～16：compare / decide（PR #34）与 freeze 已落地，冻结事务内调用 A 的 TaskService#syncFrozenStatusByDocument 完成任务冻结联动（PR #56）
│     │  ├─ export/               [C] 导出引擎 + 质量统计 UC-17、18（M4 已落地：export.create/createBatch/scopeSummary/get/download/downloadPart、quality.stats/listReports/getReport；A 管理端导出中心/质量统计已接契约）
│     │  └─ teach/                [D] 教学域 UC-19～23 + compare/CompareStrategy（已落地）
│     └─ resources/
│        ├─ mapper/               [各域] MyBatis XML，按域分子目录（auth / task / user / classes / annotation / adjudication / teach / export；export/ExportMapper.xml 已落地）
│        ├─ application.yml       端口 8080、context-path /api/v1、mock 开关、上传与存储配置（开发默认值）
│        ├─ application-prod.yml  生产／验收 profile：`JWT_SECRET`、`DB_*`、`RAW_STORAGE_DIR` 必须注入，mock 口令通道关闭
│        └─ db/                   [C] schema.sql（39 表 + 1 视图）+ seed.sql（无迁移脚本 / Flyway）
├─ contracts/
│  ├─ openapi.yaml                [A] 契约唯一事实源（58 paths / 72 operations）
│  └─ generated/                  预留空目录（当前仅 .gitkeep；生成物位于 frontend/src/api/generated/）
├─ docs/                          [A 汇总] 设计说明 / 数据字典 / 决策记录
│  ├─ DESIGN.md                   [B] 视觉规范
│  ├─ data-dictionary.md          [C] 数据字典（含 res_adjudication.member_keys 等 M3 扩展列）
│  ├─ decisions/                  [A] 决策记录（角色码、schema/契约对齐等）
│  └─ placeholder-m0-d/           [D] M0 占位存档（不参与构建）
├─ tests/
│  ├─ contract/                   [A] check_openapi.py / check_error_codes.py / check_mapper_sql.py / check_security.py / check_db_it_executed.py / annotation-m1-cases.md / adjudication-export-cases.md（已落地）
│  ├─ unit/                       [各成员] 占位（.gitkeep）；当前后端单测位于 backend/src/test/
│  ├─ integration/                [D 牵头] annotation-draft.md（B 标注域）、admin-m5.md（A 管理端/任务域，M5）、teach.md（D 教学/认证域，M5）
│  └─ e2e/                        admin-m5.md（A 域 UC-01～06，含 Playwright 脚本、fixtures、证据与已填写验收记录）、annotation.md（B 域 UC-07～12）、adjudication-export.md（C 域 UC-13～18，含本地复测记录）、teach-login.md（D 域 UC-19～24）；当前覆盖 UC-01～24 全量，188 项基线见 baseline-188/
├─ .github/workflows/ci.yml       [A] CI：安全基线与契约/SQL 静态校验 → 后端 `mvn -B -Pcoverage test`（含 mysql service 上的 DB 集成测试）→ 门控真库用例执行断言 → 行覆盖率 ≥70% 门禁 → 前端生成客户端并构建 → 前端 npm test（114 项回归）
├─ .gitignore
└─ README.md
```

## 快速开始

环境：JDK 25（编译 release=17）、Maven 3.9、Node 24（`engines` 要求 ≥20.19）、MySQL 8。

```bash
# 1. 初始化数据库（schema 与 seed 由 C 维护，与 CI 一致；schema 不含 USE，需先建库或指定目标库）
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS xilitai DEFAULT CHARACTER SET utf8mb4;"
mysql -u root -p --default-character-set=utf8mb4 xilitai < backend/src/main/resources/db/schema.sql
mysql -u root -p --default-character-set=utf8mb4 xilitai < backend/src/main/resources/db/seed.sql

# 2. 后端：http://localhost:8080/api/v1（默认连接 localhost:3306/xilitai，root 空口令，可用 DB_URL / DB_USERNAME / DB_PASSWORD 覆盖）
cd backend
mvn spring-boot:run

# 3. 前端：http://localhost:5173，/api 代理到 8080
cd frontend
npm ci
npm run dev
```

- 生成客户端：`npm run api:generate` 读取 `contracts/openapi.yaml`，输出到 `frontend/src/api/generated/`（目录已在 `.gitignore` 中忽略，禁止手改）；`dev` / `build` / `typecheck` / `test` 前会经 `pre*` 脚本自动执行。
- 本地校验：`python tests/contract/check_openapi.py`、`python tests/contract/check_error_codes.py`、`python tests/contract/check_mapper_sql.py`、`python tests/contract/check_security.py`（安全基线：敏感文件/硬编码密钥/生产配置默认值/CI 只读权限）、`python tests/contract/check_db_it_executed.py`（门控真库用例的执行断言，未设 `XILITAI_DB_IT=1` 时只列出发现的门控类）、`python tests/contract/check_coverage.py`（解析 JaCoCo 报告并校验全后端行覆盖 ≥70%）、`cd backend && mvn -B -Pcoverage test`（507 项中本地执行 462 项；8 个门控真库测试类未设 `XILITAI_DB_IT=1` 时整类跳过，共 45 项；生成 JaCoCo 报告）、`cd frontend && npm run build && npm test`（114 项）。后端单测为 JUnit 5 + Mockito（standalone MockMvc），不连数据库；其中 `ApplicationContextTest` 会真启动 Spring 上下文做装配自检（数据源指向不可达地址且 Hikari 延迟建池，因此仍不需要 MySQL）。DB 侧验证见下文「DB 侧验证通道」。
- 上下文装配自检（无数据库）：`backend/src/test/java/com/xilitai/persistence/ApplicationContextTest.java` 断言「每个 mapper XML 的 namespace 接口都必须注册为 bean」。它抓的是真实事故：`AnnotationDraftMapper` 当初漏标 `@Mapper`，而 `@MapperScan(annotationClass = Mapper.class)` 只登记带注解的接口，于是 `AnnotationDraftService` 注入失败、整个后端启动即崩——纯 Mockito 单测与静态 SQL 校验都照不出来。
- 前端开发模式默认启用 MSW mock（`VITE_USE_MOCK` 未设为 `false` 时）；设置 `VITE_USE_MOCK=false` 后走 Vite `/api` 代理调用后端真实接口。
- 认证当前为 JWT + mock token 双轨：正式登录签发 HS256 JWT（`jwt.secret` 至少 32 字节、`jwt.ttl-hours` 默认 8，连续 5 次登录失败锁定 15 分钟）；后端 `xilitai.auth.mock-token-enabled` 默认 `true` 时同时接受前端 MSW 签发的 `Bearer mock.<loginName>.<activeRole>.<ts>`（旧两段式仍兼容）。开发与 CI 用 `application.yml` 的默认值即可；**验收或对外部署用 `--spring.profiles.active=prod`**，该 profile 关闭 mock 通道且不给 `JWT_SECRET` / `DB_*` / `RAW_STORAGE_DIR` 兜底默认值（缺变量即启动失败）。生产 CORS 目前仅放行 `localhost:5173`（`common/web/WebConfig`），换域名部署需同步调整。
- DB 侧验证通道（M1→M2 阻塞项处置）：`backend/src/test/java/com/xilitai/persistence/SchemaConsistencyIT.java` 以 `@SpringBootTest` 真连 MySQL，校验 `AnnotationDraftMapper` 的 CAS 与锁查询打到真实表 `res_annotation_draft`、`res_guide` 的 guide_version 登记闭环、以及 `segments_json` 的 JSON 列读写。仅在 `XILITAI_DB_IT=1` 时启用，连接参数取 `backend/src/test/resources/application-test.yml`（默认对齐 CI 的 mysql service：`root/root@127.0.0.1:3306/xilitai`）；本地要跑需先导入 `schema.sql` 与 `seed.sql`，再按本机口令覆盖 `DB_PASSWORD`。CI 的 Backend job 已注入这些变量，并在 `mvn -B -Pcoverage test` 之后跑 `tests/contract/check_db_it_executed.py` 与 `tests/contract/check_coverage.py`：门控开启时若任一门控类缺 surefire 报告、tests=0 或存在 skipped 即失败，堵住「变量或 mysql service 被摘掉后用例静默跳过而 job 仍绿」的口径漏洞。C 域的 `AdjudicationPersistenceIT`（裁定 mapper SQL 与录入链路）以及 B 域的 `AnnotationSubmissionDatabaseTest`、`AnnotationWorkspaceDatabaseTest`（通过 `@EnabledIf("com.xilitai.annotation.AnnotationDatabaseFixture#databaseTestsEnabled")` 门控，支持 `XILITAI_DB_IT=1` 或 `ANNOTATION_DB_TEST=true`）、A 域的 `AdminTaskFlowIT`（UC-01～06 管理端真库闭环）、`TaskFreezeLinkageIT`（任务冻结联动与并发幂等）、C 域的 `AdjudicationFreezeDatabaseTest` 与 D 域的 `ResearchTeachingIsolationIT`（科研/教学数据物理隔离）同受该门控与该断言覆盖。
- 演示账号（MSW 与 seed 同为 6 个，口令均不少于 8 位）：`admin / admin123`、`annotator / annotator123`、`adjudicator / adjudicator123`、`teacher / teacher123`、`student / student123`、`annotator2 / annotator2pass`。角色授权共 7 行：`admin` 自 M2 起兼任 `ADMIN` + `ANNOTATOR`（演示「同一账号登录时先选本次进入角色」，MSW 账号集与 seed 同数，默认进入角色仍为 `ADMIN`），其余每人一个角色。
- 标注标签口径：16 个标签码及其显示名以 `seed.sql` 的 `res_label_config`、`TaskService#insertDefaultLabels` 与 `frontend/src/components/GuideDrawer.vue` 为准（SRS 表 93 / BR-B06），`frontend/src/mocks/annotationHandlers.ts` 的 `DEFAULT_LABELS` 必须与之一致；关系码固定 `S/A/J/M/I`（契约 `relType` 枚举 = `schema.sql` 的 `ck_res_relation_type`）。

## 接口契约

- 统一前缀 `/api/v1`；响应体 `{code, message, data}`（成功 `code=0`），分页 `data` 为 `PageVO`。
- 当前契约规模：58 paths / 72 operations / 72 unique operationIds / 732 refs，错误码 52 个（`ErrorCode` 枚举，另有 `SUCCESS(0)`）；由 `tests/contract/check_openapi.py` 与 `tests/contract/check_error_codes.py` 校验。后端 `GET /health`（`HealthController`，认证白名单内）为运维探针，**不计入业务契约**，前端 MSW 亦按此返回。
- 错误码分段：`10xx` 认证（1001～1005）、`20xx` 任务/用户/班级（2001～2024）、`30xx` 标注（3001～3005）、`40xx` 裁定（4001～4002）、`50xx` 教学（5001～5010）、`90xx` 通用（9001～9006）；常量集中在 `ErrorCode`，前端文案表 `frontend/src/api/errorMessages.ts` 与之逐码一致。
- 认证：`Authorization: Bearer <token>`；JWT（HS256）claims 为 `sub`（用户 ID 字符串）、`roles`（角色码列表）、`activeRole`（本次激活角色）、`iat` / `exp`；授权按激活角色与任务/班级范围判断。认证拦截器排除路径（白名单）由 `SecurityWebConfig` 配置为 `/auth/login`、`/health`、`/error`。
- 分页 `page` / `size`；时间统一 ISO 8601。
- 命名：`operationId` 为「域.动词」（如 `task.create`、`annotation.submit`），CI 生成器据此产出前端函数名；后端由 Controller 类承载「域」、方法承载「动词」，允许省略域前缀并按 REST 惯例命名（`teach.listSamples` → `SampleController#list`、`teach.getSample` → `#detail`），PR 评审核对「每个 operationId 有且仅有一个后端方法、路径与 HTTP 方法一致」，不要求字面同名；请求体 `XxxRequest`，响应 `data` 为 `XxxResponse` / `XxxVO`，枚举全大写、类型 PascalCase（`teach.freezeSample` / `teach.withdrawExercise` 的响应 `data` 在契约层仍写为 `ApiResponse`，其余 `teach.*` 端点已有具体包装模型）。
- 契约变更只改 `contracts/openapi.yaml`，由 A 评审合入并周知全员；`frontend/src/api/generated/` 由 `npm run api:generate` 生成（已 gitignore，禁止手改）。

## 数据归属

| 聚合 / 表 | Owner | 说明 |
| --- | --- | --- |
| `sys_user`、`sys_user_role`、`sys_login_log`、`sys_user_credential` | D | 用户、角色、登录日志与凭证（认证） |
| `res_task`、`res_label_config`、`res_document`、`res_assignment`、`res_guide` | A | 任务与资源；标签体系绑定指南版本 |
| `tch_class`、`tch_class_member` | A | 班级与成员（供教学域只读引用） |
| `res_segment_version`、`res_segment`、`res_annotation_draft`、`res_annotation_proposition`、`res_annotation_relation`、`res_annotation_submission`、`res_prop_set_version`、`res_proposition`、`res_relation`、`res_relation_layout` | B | 切分版本、标注草稿/命题/关系/提交与定稿命题集；提交后进入待裁定 |
| `res_adjudication`、`res_freeze_snapshot`、`res_export_log`、`res_quality_stat`、`res_export_part`、`res_quality_report`、`res_audit_log` | C | 裁定与冻结不可变快照；导出记录与分片；质量统计与历史报表快照；审计日志 |
| `tch_sample`、`tch_sample_version`、`tch_sample_item`、`tch_exercise`、`tch_exercise_target`、`tch_answer`、`tch_answer_item`、`tch_comparison`、`tch_comparison_item`、`tch_followup`、`tch_report` | D | 教学独立库表，不与科研表互写 |

跨聚合只引用 ID，不建跨 owner 外键、不做跨 owner 联表；统计类跨域读取由 C 提供视图或读接口。全库共 39 张表（`sys_` 4、`res_` 22、`tch_` 13）与 1 个只读视图 `v_annotation_submission`，表结构以 `backend/src/main/resources/db/schema.sql` 为准；`schema.sql` 与 `docs/data-dictionary.md` 由 C 统一维护，各域提交本域 DDL 变更 PR。

## 里程碑

| 里程碑 | 周 | 内容 | 出口条件 |
| --- | --- | --- | --- |
| M0 | W1 | 仓库骨架、schema v1、openapi v0、登录 mock、CI | 四人本地跑通前后端空壳，CI 绿 |
| M1 | W2 | 契约冻结 v1；UC-24 真实登录；UC-01～06 任务域 | 契约冻结；任务可建、文书可导入并完成提取确认 |
| M2 | W3–4 | UC-07～12 标注闭环 | 两人独立标注同一文书可提交并进入待裁定；B+C 结对演示通过 |
| M3 | W5 | UC-13～16 比对、两轮裁定、冻结 | 冻结后命题集不可变，统计可读，全流程演示通过 |
| M4 | W6 | UC-17～18 导出与统计；UC-19～23 教学闭环 | 导出含指南版本；科研/教学隔离验证；24 用例全部可演示 |
| M5 | W7 | 全量回归与验收 | 黑盒 24 用例逐条过、单测 ≥70%、188 项基线回归、演示录屏 |

当前仓库状态（2027-01-02，develop @ 7c489ff，CI #220 成功）：契约 58 paths / 72 operations（info.version 1.0.0）；登录（JWT + mock 双轨，两条通道的激活角色语义已收口）、任务/用户/班级、文件解析、教学域 18 个端点（含跟进练习候选、派生草稿生成、草稿发布 `teach.publishDraft`、冻结文书派生样例 `teach.createSampleFromFreeze`，以及冻结文书只读列表/预览 `teach.listFrozenDocuments`、`teach.getFrozenDocument`）已落地；教师端 `SampleNew` 支持从已冻结文书列表选择来源并只读预览后派生标准答案（PR #64 的 M4 教学闭环）。裁定域 `adjudication.compare` / `adjudication.decide`（PR #34）、`adjudication.freezeProposition` 与 `adjudication.freeze`（PR #56）已落地，导出（`export.create` / `export.get` / `export.download`）与质量统计（`quality.stats`）已由 C 在 M4 实现（PR #67：`export.create` 生成六格式产物、`export.get` 查询导出记录、`export.download` 下载文件；`quality.stats` 按文书/任务/标注员维度统计一致率、完全一致文书数、分歧分布与标注员采纳率）；标注域 13 个端点已接通（PR #44 的工作台、草稿持久化、提交/撤回、待裁定队列，加上 M2 补齐的 `GET /documents/review`、`GET /documents/{docId}/segmentation-candidates`、`POST /documents/{docId}/segmentation`），前端标注工作台、待裁定队列与裁定台（`/adjudication/:docId`，含比较/裁定/冻结状态）已接通真实 API；`AnnotationRoundService#openRelations` 在 `adjudication.freezeProposition` 命题轮定稿事务内调用，负责开启关系轮。A 侧 W5 任务状态机冻结联动入口 `TaskService#syncFrozenStatusByDocument(docId)` 已落地：C 冻结事务在写入 `res_freeze_snapshot`、置两轮 `is_final=1` 后于同一事务内调用，同一任务全部文书定稿后任务 ACTIVE→FROZEN，已 FROZEN 幂等返回 false，DRAFT/ARCHIVED 抛 TASK_STATUS_INVALID（不新增 REST 端点，不改 openapi/schema）；C 的 `adjudication.freeze` 冻结事务已接入该联动（PR #56）。`FreezeRequest.createStandardAnswer` 仅作为兼容字段保留，不生成教学标准答案；科研冻结只保存不可变定稿快照，教学样例由教师通过 `teach.createSampleFromFreeze` 另行派生（PR #60 已在前端裁定台移除冻结时生成教学样例的入口并补充回归测试）。A 侧 M4 已完成管理端「导出中心」（`/admin/exports`：单文书 `DOCUMENT` / 任务批量 `TASK` / 统计报表 `STAT` 三种范围，导出前范围计数 `export.scopeSummary`，六格式多选、文件名/指南版本、轮询 `export.create`/`export.createBatch`→`export.get`，DONE 后 Bearer 下载或分片下载 `export.downloadPart`）与「质量统计」（`/admin/statistics`：任务/日期/维度/标注员筛选，`quality.stats` 每次查询归档 `quality.listReports`，低样本仍展示百分比并标样本不足，含裁定完成率/平均耗时，支持历史报表回看与一键导出），并在任务详情 FROZEN 状态添加入口；两者已按契约对接，C 后端由 PR #67 落地。M4 验收修复（提交见 M4 验收记录 `docs/decisions/2026-12-22-M4-acceptance.md` 与 M4 缺口处理记录 `docs/decisions/2026-12-23-M4-gap-closure.md`）：`export.create` 自定义指南版本必须与冻结快照一致（不一致 400／9002）、显式 SVG/PNG/JPG 尊重 `includeRelationDiagram`、`quality.stats` 补齐已提交版本数/完全一致/分歧分布（按一级标签与关系类型）/标注员标注量、采纳量与采纳率并每次调用写入 `res_quality_stat`；缺口已收口：TASK/STAT 批量导出（>50 份异步分片 `res_export_part`）、导出前范围计数 `export.scopeSummary`、分片下载 `export.downloadPart`、统计报表历史归档 `res_quality_report` 与导出（`quality.listReports`/`quality.getReport`）、JSON 携带布局坐标、图示固定图元 S●/A○/J/M⊕/I 与嵌套关系节点、XLSX 四表（命题列表/标签明细/关系矩阵/关系列表）、统计新增标注员过滤/裁定完成率/平均耗时、样本阈值默认 5（可比标记 `comparable`，百分比数值照常返回，不设隐藏）并写入 `res_quality_report` 历史快照（每次 `quality.stats` 查询归档，报表可按 reportId 导出 XLSX/JSON/ZIP）。契约增至 58 paths / 72 operations / 72 unique operationIds / 732 refs，schema 39 表 + 1 视图；测试 54 类 507 tests（本地执行 462、8 门控类 45 项）、前端 114 项（adjudication-m3 22 项、admin-m4 18 项）。新增 `tests/contract/check_security.py` 并接入 CI 契约 job，`.gitignore` 补齐 `.env*`/密钥文件忽略，checkout 关闭凭据持久化。D 侧 M4 补齐教学闭环回归与科研/教学数据物理隔离真库集成测试（`ResearchTeachingIsolationIT`），门控真库类增至 8 个共 45 项。表中其余内容为里程碑计划口径。

2026-12-24 修复：管理端导出中心改为按单篇文书冻结状态判定（`DocumentVO` 透出 `frozen` / `frozenAt`，来源 `res_freeze_snapshot`）：任务仍为 `ACTIVE` 时，其下已单独冻结的文书可单篇导出；`TASK` 批量导出只打包已冻结文书，无已冻结文书时拒绝；未冻结文书不可导出。记录见 `docs/decisions/2026-12-24-single-doc-export-freeze.md`（未修改 schema）。

2026-12-30 A 域 M5：补齐解析、用户、班级、任务与分配的单元测试及 UC-01～06 真库门控 `AdminTaskFlowIT`；后端 47 类 416 tests（本地执行 373、门控跳过 43；为 A 分支提交时快照；合并 B/C M5 后当时 develop 全量为 53 类 502 tests（2027-01-01 当前为 54 类 507 tests，本地执行 462、门控跳过 45），当时前端 113 项（当前 114 项）与构建通过；新增管理端黑盒脚本 `tests/e2e/admin-m5.md`、集成说明 `tests/integration/admin-m5.md` 与记录 `docs/decisions/2026-12-30-A-M5-acceptance.md`。本地 MySQL root 口令非默认且 Docker daemon 未启动，真库门控以 CI 的 MySQL 8 服务执行结果为准；188 项基线、演示录屏与 M5 总结报告由 D 统一组织。2026-12-31 A 域冲刺：完成 UC-01～06 真实浏览器验收（`tests/e2e/admin-m5.playwright.cjs`，Playwright + 本机 Edge，17/17 用例、167/167 检查项，截图与日志见 `tests/e2e/evidence/admin-m5/`）、接入覆盖率 CI 门禁、同步 README 口径，并新增简版用户手册 `docs/user-guide.md`；记录见 `docs/decisions/2026-12-31-A-sprint-autonomy.md` 与 `docs/decisions/2026-12-31-A-M5-sprint.md`。

2027-01-01 A 域待办收尾：裁定 DEF-001 为后端路由缺陷，`SampleController` 的冻结文书端点已对齐契约 `/teach/frozen-documents[/{docId}]` 并补 `FrozenDocumentRouteTest` 回归；OBS 处置（OBS-B-01/02 标已修复关闭，其余延期）与文档口径同步见 `docs/decisions/2027-01-01-A-m5-followup.md`。D 域 2027-01-01 的 `teach-login.md` 验收记录与 M5 报告/缺陷清单草稿已落盘（D 维护，报告尚待定稿）。

2027-01-01 B 域收尾：`e47f519` 前端构建、114 项测试及类型检查通过。五组通用浏览器脚本 54 项通过、134 项跳过。B 专项 38 项全部通过，其中 2 项编号与通用脚本重复。两组[按编号合并](tests/e2e/baseline-188/results/e47f519-edge.csv)后 90 项通过，另 98 项待对照其他专项证据或补测。详见 [M5 验收报告](docs/decisions/2026-12-31-M5-acceptance-report.md)。M5 验收会与 v1.0 标签待 D 完成后由 A 主持。

2027-01-02 M5 收尾同步：D 域 `teach-login.md` 六项已全部通过（UC-19 的 D-19-04、UC-22 在 DEF-001/DEF-002 修复后复测通过）；`docs/user-guide.md` 的 B/C/D 审阅记录已齐；A 域 48/48 结果已合入（`7019c91`）；M5 验收报告已同步四域 UC 结果与缺陷状态，最终结论待验收会；DLV-06 录屏按状态表标为忽略。详见 [2027-01-02 文档同步记录](docs/decisions/2027-01-02-M5-status-sync.md)。

2027-01-02 C 域基线补测：C 在 PR #94（develop `7c489ff`，CI #220 成功）补齐 C 域 32 项 188 基线（B-108～B-146，含 PR #93 仍 skip 的 B-139/B-140），结果 32/32 通过、0 失败；按编号合并后 188 项基线 160/188 通过、28 项待核（公共 3、D 25）。同时更正 `docs/user-guide.md` 6.2/6.3 错误码，补充 §9 冻结后论证图示预览限制与 §10 审阅记录。详见 [C 域基线同步记录](docs/decisions/2027-01-02-C-baseline-sync.md)。

单个 UC 的完成定义：代码合入 `develop` + 单测绿 + 黑盒用例脚本留档 + openapi 与文档同步 + 备份成员评审通过。

## 协作约定

- 分支：`main`（验收）/ `develop`（集成）/ `feat-成员-UC号`（如 `feat-b-uc08`）/ `fix/<成员>-<主题>`（如 `fix/a-role-code`）。
- 提交：`feat(UC-08): 命题标注保存`；PR 评审人固定为该 UC 的备份成员。
- 节奏：每日 15 分钟站会；周三、周日晚集成窗合 `develop`，跑集成测试与冒烟；每个里程碑打 tag `M0`～`M5`。
- 跟踪：每个 UC 一个 issue，状态为待开发/开发中/待评审/待验收/完成；阻塞超过一天升级给 A。
- 环境：`backend/src/main/resources/db/schema.sql` + `seed.sql` 统一初始化；前端 dev 代理 `/api` → 8080；CI 跑安全与契约校验（`check_security.py`、`check_openapi.py`、`check_error_codes.py`、`check_mapper_sql.py`）、后端 `mvn -B -Pcoverage test`（含 `XILITAI_DB_IT=1` 的 DB 集成测试）与 `check_db_it_executed.py` / `check_coverage.py` 门禁、前端 `npm run api:generate` + `npm run build` + `npm test`（114 项域回归）。

## 测试与验收

- 白盒：后端 JUnit 5 测试（`backend/src/test/`，54 个测试类 507 tests，含门控真库 8 类 45 项；覆盖认证/JWT、任务、用户/班级、解析、教学（含草稿发布与冻结文书派生）、标注校验、标注域真库闭环、裁定→冻结→导出→质量统计闭环、任务冻结联动、科研/教学隔离与上下文装配）、`tests/contract/` 契约/错误码/SQL/安全静态校验与前端域回归（`frontend/tests/annotation-m1.regression.ts` 22 项 + `workbench-m2.regression.ts` 20 项 + `adjudication-m3.regression.ts` 22 项 + `admin-m4.regression.ts` 18 项 + `export-m4.regression.ts` 9 项 + `quality-m4.regression.ts` 5 项 + `teach-m4.regression.ts` 18 项，共 114 项，`npm test`）已落地；`cd backend && mvn -B -Pcoverage test` 生成 JaCoCo 报告；当前全量基线（54 类 507 tests，本地执行 462、门控跳过 45）实测全后端行覆盖 87.70%（5413/6172）、分支 72.88%、D 域行覆盖 84.5%，CI 已通过 `tests/contract/check_coverage.py` 强制全后端行覆盖 ≥70%（分支覆盖率仅参考）。
- 黑盒：按 UC 主流程与分支写等价类/边界/判定表用例，随 PR 提交，共 24 条（`tests/contract/` 已落地 `annotation-m1-cases.md`、`adjudication-export-cases.md`；`tests/e2e/` 已落地 `admin-m5.md`、`annotation.md`、`adjudication-export.md`、`teach-login.md`，覆盖 UC-01～24 全量；A 域 `admin-m5.md` 已由 `admin-m5.playwright.cjs` 于 2026-12-31 在真实浏览器执行并填写正式验收记录；B 域 UC-07～12 于 2027-01-01 在 Edge 和 MySQL 8 上复测通过，详见[正式验收记录](tests/e2e/annotation.md#正式验收记录)；C 域 UC-13～18 于 2027-01-01 复测通过（34 件证据，记录见 `tests/e2e/adjudication-export.md`）；D 域 `teach-login.md` 六项于 2027-01-01 复测通过（UC-19 的 D-19-04、UC-22 在 DEF-001/DEF-002 修复后通过；证据 `acceptance-teach.spec.js`）。
- 集成：B 标注域见 `tests/integration/annotation-draft.md`（含与 C 的服务层交接），A 任务/管理域见 `tests/integration/admin-m5.md`（测试清单、A↔B/C/D 交接与门控执行说明），D 教学/认证域见 `tests/integration/teach.md`（测试清单、C→D from-freeze、D↔C 物理隔离、A→D 认证交接与门控执行说明）；B+C 标注→裁定、A+D 权限矩阵与科研/教学隔离、C+A 导出携带指南版本等其他结对脚本待补。
- 回归：D 维护 [188 项等价基线](tests/e2e/baseline-188/README.md)及 Playwright + Edge 跑器。A 域已完成 B-019～B-066 共 48/48（[执行记录](tests/e2e/baseline-188/results/a-admin-2027-01-02.md)），B 域已完成 B-067～B-104 共 38/38（[逐项结果](tests/e2e/baseline-188/results/annotation-B.csv)与[复跑说明](tests/e2e/baseline-188/runner/annotation-README.md)），C 域补测 B-108～B-146 共 32/32（[执行记录](tests/e2e/baseline-188/results/c-adjudication-2027-01-02.md)）；按编号合并后 160/188 通过、28 项待核（公共 3、D 25），全组结果由 D 汇总。

## 目录归属规则

目录树路径即 CODEOWNERS 条目；跨域修改他人目录必须经该目录 Owner 评审。`frontend/src/api/generated/` 由 `npm run api:generate` 生成并被 `.gitignore` 忽略，禁止手改；`contracts/generated/` 仅为预留空目录。`schema` 变更由各域 Owner 提 DDL PR、C 合入 `schema.sql` 并同步 `docs/data-dictionary.md`；前端新增页面先落对应 `views/` 子目录，公共组件下沉 `components/` 并由 B 评审。

## 文档

- 《项目分工与对接说明》与《项目设计说明书》：由团队通过 Box 共享维护，不纳入仓库（README 与决策记录只记录所依据的版本号）。
- `contracts/openapi.yaml`：接口契约唯一事实源（58 paths / 72 operations）。
- `docs/DESIGN.md`：视觉规范（天青浅蓝玻璃版）。
- `docs/data-dictionary.md`：数据字典（与 `schema.sql` 同步，39 表 + 1 视图）。
- `docs/user-guide.md`：简版用户手册（五角色流程、登录与角色选择、FAQ、已知限制；B/C/D 三域审阅记录均已回填）。
- `docs/decisions/`：决策记录（角色码、schema/契约对齐等）。
- `docs/placeholder-m0-d/`：D 域 M0 占位存档（不参与构建）。
- 本 README：仓库结构、分工、里程碑与协作口径。

## 说明

课程项目，仅用于教学与学习。
