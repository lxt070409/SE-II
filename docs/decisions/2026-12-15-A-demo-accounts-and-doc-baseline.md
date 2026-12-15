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
7. **文档基线**：《项目设计说明书》推进为 V1.3（文件 `项目设计说明书_v1.3.docx`），《项目分工与对接说明》推进为 V1.6（文件 `项目分工与对接说明_v1.6.docx`），日期 2026-12-15，两份文档与 `README.md` 互引一致。（同日第四轮随阻塞项处置再推进为 V1.4／V1.7，见「Word 交付件同步」。）

## 后续

- `teach.*` 与 `auth.logout` 的响应 `data` 在契约层仍只写为 `ApiResponse`，未建模为具体 `*Response`，与命名规则不符——由 D 在 openapi v1 冻结前补齐，并同步分工说明第 11.2 章。
- `frontend/scripts/run-tests.mjs` 直接 `import esbuild`，但 `esbuild` 未列入 `frontend/package.json` 的 `devDependencies`（当前靠 Vite 的传递依赖可解析）。由 B 显式声明版本，避免上游升级后回归跑器断裂。
- C 域 6 个端点（`adjudication.compare` / `decide` / `freeze`、`export.create` / `get`、`quality.stats`）仍只有契约，关闭 MSW 后 B 的裁定与导出页面拿不到数据，属 M3/M4 计划内，验收演示须保持 MSW 开启。
- ~~设计说明书主键 `CHAR(32)` 与契约 `int64` 的口径差（2026-12-14 记录遗留）仍待 C 定 schema。~~ **已消解**：`schema.sql` 实测 113 个 `bigint` 标识列、0 个 `CHAR(32)`，即 C 已按契约 `int64` 落地；剩余动作是把《项目设计说明书》里的 `CHAR(32)` 表述改为 `BIGINT`（A 侧文档）。**已完成**：V1.4 全文 9 处命中均为 `VARCHAR(32)`，无 `CHAR(32)` 主键残留，见「Word 交付件同步」第 5 条。

## main 同步与复测（同日追加）

- B 的前端分支已经合入主干：`codex/b-m1-frontend`（tip `7b63c6f`）经 PR #29 合入 develop（`4ef974a`），随后 `bf48e8d` 清理 `frontend/src/mocks/handlers.ts` 的未用类型导入；develop 经 PR #30 合入 main（`7bd1ade`）。`git diff origin/develop origin/main` 为空，即 **main 与 develop 内容完全一致**，远端 `codex/b-m1-frontend` 分支已删除。因此本记录的口径基线从「develop + 待合并的 PR #29」改为「main = develop = `bf48e8d`」。
- 在 main（`7bd1ade`）上复跑，与上述基线一致：`check_openapi.py` → 42 paths／56 operations／56 唯一 operationId／585 refs；`check_error_codes.py` → 52 码与 `ErrorCode.java` 同文案；`mvn -B test` → 17 个测试类 97 tests、BUILD SUCCESS；`npm run build`（含 `vue-tsc`）通过。
- main 上的 `npm test` 在 Windows 直接失败：`frontend/scripts/run-tests.mjs` 用 `execFileSync` 调 `node_modules/.bin/esbuild`，该文件在 Windows 是 `#!/bin/sh` 包装脚本，报 `ENOENT: spawnSync ...\node_modules\.bin\esbuild`（Linux CI 上是符号链接到真实二进制，故 CI 不受影响）。本记录第 5 条的 CI 门禁要生效，须同时合入该跑器修复。
- `teach.*` 与 `auth.logout` 共 13 个端点的响应 `data` 在 main 上仍只写为 `ApiResponse`（仅 `auth.login`／`auth.me` 已建模），与「后续」第 1 条相符。
- 6 个演示账号的口令与 `seed.sql` 中的 BCrypt 散列逐条 `BCrypt.checkpw` 验证匹配（cost=10），前端 MSW `handlers.ts` 的 5 个 mock 口令与之一致（`annotator2` 仅存在于真实登录）。

## M1 冲突处置（同日第二轮，基线 main `7bd1ade`）

对 M1 已合入代码做了契约↔后端↔前端↔mock 四方比对，发现并处置下列不一致：

1. **标签显示名两套（已修）**：`frontend/src/mocks/annotationHandlers.ts` 的 `DEFAULT_LABELS` 原为 13 码且 9 个显示名与基线不符（`SM` 个别规范判断、`GM` 一般规范判断、`GM-L` 一般规范·法条、`GM-I` 一般规范·法理、`AS` 态度声明、`SS` 总结性陈述、`JG` 判决依据、`JD` 判决结果、`Non-O` 其他非论证），且缺 `GM-U`/`GM-M`/`GM-O`。现按 `seed.sql` 的 `res_label_config`、`TaskService#insertDefaultLabels` 与 `GuideDrawer.vue` 的统一基线（16 码、SRS 表 93 显示名、`sortNo` 10～55）改写，只动 mock 数据，未动组件与 store。影响面：`WorkbenchView.vue` 同一屏渲染 mock 下发的 `lbl.displayName` 与 `GuideDrawer` 的指南名，修复前会在演示中出现「一个码两个名字」，其中 `JG`/`JD` 还是语义颠倒。B 的回归仅断言标签 `code` 与 `level`（`frontend/tests/annotation-m1.regression.ts:219`），故显示名修正不破测。
2. **MSW 账号集与 seed 不同数（已修）**：决定 1 要求「真实登录与 MSW mock 使用同一套账号」，但 mock 只有 5 个（缺 `annotator2` / `sys_user.user_id=6`）。现 `handlers.ts` 补 `annotator2 / annotator2pass`、`annotationHandlers.ts` 的 `MOCK_USER_IDS` 补 `annotator2: 6`，双标注员场景在 MSW 模式下可复现。
3. **关系码只在 DB 层有约束（已补契约）**：`contracts/openapi.yaml` 的 `relType` 在 4 个教学 schema（`SampleItemInput`、`SampleItemVO`、`AnswerItemInput`、`WeakPointVO`）原为无枚举的 `{type: string, nullable: true}`，而 `schema.sql:404` 有 `CHECK (rel_type IN ('S','A','J','M','I'))`、指南亦为这 5 个。现契约补 `enum: [S, A, J, M, I]`，与 `ck_res_relation_type` 同口径。后端 teach 侧对 `relType` 无白名单校验，建议 D 在 M2 于 Service 层补校验（契约已给出取值域）。
4. **`GET /health` 口径落定**：后端 `HealthController` 与前端 mock 都实现了 `/api/v1/health`，但契约里没有——即「后端有、契约无」的唯一一项。定为**运维探针，不计入业务契约**，在契约 `info.description` 与 `README.md` 写明，避免为它改动 42 paths / 56 operations 的已发布基线（已发布口径不复用/不漂移，同决定 2 的规则）。
5. **契约自述与实际不符（已修）**：`contracts/openapi.yaml` 的 `info.description` 仍写「端点总数 51」且只提 A 25 / B 10，与实际 56 矛盾。现按域写全：A 25 + B 10 + C 6（仅契约）+ D 15（auth 3 / teach 12）= 56，并补 health 例外说明。
6. **生产口径缺运行期约束（已补）**：`application.yml` 的 `jwt.secret` 带仓库内默认值 `dev-only-change-me-…`、`xilitai.auth.mock-token-enabled` 默认 `true`，决定 4 的「生产设为 false」此前只停在文档。新增 `backend/src/main/resources/application-prod.yml`：`JWT_SECRET` / `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` / `RAW_STORAGE_DIR` 无兜底（缺变量即启动失败），`mock-token-enabled: false`。该开关在两处生效并已核实：`MockTokenAuthFilter:38`（不绑定 mock 身份）与 `JwtAuthInterceptor:47`（拒绝 mock 令牌放行）。
7. **明确不动的项**：C 域 6 端点仍仅契约（M3/M4）、B 域 10 端点仍统一抛 3005（M2 接通业务）——均为计划内而非冲突；`common.web.AuthContext` 与 `common.security.AuthUserContext` 双通道是 `JwtAuthInterceptor:50-69` 显式桥接的过渡设计，收口随 M2 范围鉴权；CORS 仅放行 `localhost:5173`（`common/web/WebConfig`），属部署前置条件而非本轮缺陷。

## M1→M2 阻塞项处置（同日第三轮，基线 main `7bd1ade` + 分支 `fix/a-baseline-align`）

评估口径：只做「M1 现状是否阻塞 M2」，不展开 M2 任务本身。结论与处置如下。

1. **B1 · 后端没有任何 DB 侧验证通道（已建）**。证据：`grep -rn SpringBootTest backend/src/test` 为 0，`backend/src/test/resources` 不存在，`mvn -B test` 从不建立连接——因此 `backend/src/main/resources/mapper/annotation/AnnotationDraftMapper.xml` 两条语句查询的表 `segment_version` **在 schema.sql 里不存在**（正确目标是 `res_annotation_draft`：`version` / `updated_by` / `updated_at` / `draft_status` / `uk_res_annotation_draft_doc_annotator(doc_id, annotator_id)` 均在该表；`res_segment_version` 是「指南颗粒度版本」表，无 `annotator_id`、无 `draft_status`），CI 仍全绿。`AnnotationDraftServiceTest` 用的是 mapper 桩，所以逻辑测试全过也照不出。处置分两级：
   - 静态零依赖通道：新增 `tests/contract/check_mapper_sql.py`，把 13 个 mapper 文件 104 条语句、19 处 seed INSERT 与 `schema.sql` 交叉核对（表存在性、列归属、`alias.col` 回溯、`INSERT ... ON DUPLICATE KEY UPDATE`、字符串字面量与 `#{}` 占位剔除），并纳入 CI 的 Contract job。已用「故意把表名改回 `segment_version`」与「故意把列名改成 `annotator_no`」两次验证：分别报出表不存在与列不属于该表，恢复后为 0 报错。
   - 运行期真库通道：新增 `backend/src/test/java/com/xilitai/persistence/SchemaConsistencyIT.java`（`@SpringBootTest` + `@ActiveProfiles("test")` + `@Transactional` 回滚），覆盖草稿 CAS 与 `FOR UPDATE` 锁查询打到真表、`res_guide` 登记闭环、`segments_json` 的 JSON 往返。以 `@EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")` 门控，未设变量的本地跑整体跳过（本地实测：110 tests，其中该 3 项 skipped，其余 107 全绿）。`backend/pom.xml` 的 surefire `includes` 补 `**/*IT.java`，否则该命名不会被 `mvn test` 拾取。
   - **诚实边界**：该 IT 本地未真正执行过——本机 `MySQL80` 服务在跑但现有凭据无法登录（不猜测口令，也不改用户数据库），故首跑发生在 CI（Backend job 已注入 `XILITAI_DB_IT` / `DB_URL` / `DB_USERNAME` / `DB_PASSWORD`，默认值同样对齐 CI 的 mysql service 便于本地复现）。若 CI 首跑暴露 SQL 细节问题，按报错改 IT 或改 mapper，不删断言。
2. **B2 · `res_guide` 的「启动时校验 guide_version 存在」无人实现（已补，属 A 域）**。`schema.sql:172` 的表注释是承诺，但全仓无 `GuideMapper` / 无校验代码、`seed.sql` 无 `res_guide` 行，且两套版本写法并存：`res_task.guide_version='GUIDE-2026.1'`（seed:43）与 `tch_sample_version.guide_version='v1.2'`（seed:95），前端 `TaskWizardView.vue:15` 与 `annotationHandlers.ts:172` 分别使用。处置：新增 `task/mapper/GuideMapper`（+ `mapper/task/GuideMapper.xml`），`TaskService#create` 与 `#setLabels` 在落库前校验（未登记 → 既有 `2003 TASK_CONFIG_INCOMPLETE`，不新增码；格式不合法仍是 `2007`），`seed.sql` 登记这两个版本（`file_name`/`file_path`/`file_hash` 留 NULL，因指南正文目前内置于 `GuideDrawer.vue` 而非独立文件），契约在 `TaskCreateRequest.guideVersion` 与 `LabelConfigRequest.guideVersion` 的 `description` 写明取值须已登记，`check_mapper_sql.py` 第 4 项把「凡被 `res_task` / `tch_sample_version` / `res_annotation_draft` 引用的 guide_version 必须在 `res_guide` 登记」固化为断言。
3. **B3 · JSON 列读写无约定（定为约定，不改现有代码）**。现状即事实：`grep -rn "TypeHandler|JacksonTypeHandler" backend/src/main` 为 0，mapper 不映射任何 JSON 列，序列化在 Service 层用 Jackson 完成后以字符串传入 `#{}`。约定固化为：JSON 列由 Service 层负责序列化／反序列化，mapper 只收发 `String`；需要 DB 侧过滤或聚合时用 `JSON_EXTRACT` 并显式 `CAST`（驱动返回的 JSON 标量不保证是 `Integer`）；写入不得给 `NOT NULL` 的 JSON 列传 SQL NULL——`res_annotation_draft.segments_json` 带 `CHECK (JSON_TYPE(segments_json) = 'ARRAY')`，空集合写 `JSON_ARRAY()`／`"[]"`。`SchemaConsistencyIT#segmentsJsonRoundTrip` 断言文本往返、`JSON_EXTRACT` 取值与 `JSON_TYPE='ARRAY'` 三点成立。若 C 在 M3 引入 MyBatis-Plus `JacksonTypeHandler`，须回头统一，不两轨并存。
4. **接口缺口 · 范围鉴权入口（A 已交付，供 B 在 M2 直接调用）**。决定 4 把「任务与班级授权范围在服务层判定」写进了 JWT 口径，但 A 域此前只有 `SecurityService.requireRole` 角色判定，没有「该用户对该文书是否有生效分配」的入口。新增 `AssignmentService#requireActiveAssignment(taskId, docId, userId, assignmentRole)`，返回 `Assignment`；错误码全部复用既有码（任务不存在 2001、未发布 2002、文书不属于任务 2004、未确认提取 2005、角色入参非法 2008、无生效分配或已撤销 1002、匿名 1001），**不新增码**；配套 `AssignmentServiceTest` 8 项覆盖各分支。B 的 workbench／提交类接口调本方法，不要再自行查 `res_assignment`。
5. **不在本轮动的**：`frontend/package.json` 缺 `esbuild` 显式声明（B）、`teach.*` 与 `auth.logout` 的响应建模与 `relType` 的 Service 层白名单（D）、C 域 6 端点实现（M3/M4）、CORS 仅放行 `localhost:5173`（部署前置条件）。
6. **基线数字变化**：后端 `mvn -B test` 由 17 类 97 tests → **18 类 107 tests（另 3 项 DB 集成用例按环境变量启用）**；契约仍是 42 paths / 56 operations / 56 operationId / 585 refs、52 错误码（本轮只加 `description` 文本，未新增 schema 或 ref）；CI 的 Contract job 由 2 个校验步骤增至 3 个，Backend job 的 `mvn -B test` 现在真跑 DB 集成测试。

## Word 交付件同步（同日第四轮）

1. **版本推进**：《项目设计说明书》V1.3 → **V1.4**（`项目设计说明书_v1.4.docx`），《项目分工与对接说明》V1.6 → **V1.7**（`项目分工与对接说明_v1.7.docx`）。原件不动、新版本号另落盘；共 62 处改动（设计书 34 处、分工书 28 处），每处都是「锚点断言 + 就地改」，锚点缺失或一词多义即抛错，跨 run 替换保留原有粗体前缀与字体。
2. **同步进文档的内容**：指南版本校验由「启动时拒绝」改为服务层实现（`GuideMapper` + `TaskService`，未登记 → 400／2003，seed 登记 `GUIDE-2026.1` 与 `v1.2`）；两级验证通道（`check_mapper_sql.py` 静态校验 + 门控 `SchemaConsistencyIT` 真库断言）及其在 CI 的位置；JSON 列读写约定；范围鉴权入口 `AssignmentService#requireActiveAssignment` 与错误码复用口径；`application-prod.yml` 的生产口径（密钥与数据源无兜底、mock 令牌通道固定 false）；`GET /health` 属运维探针不计入 42 paths／56 operations；测试基线 17 类 97 tests → **18 类 107 tests ＋ 3 项门控 DB 集成用例**、校验脚本 2 个 → 3 个；`AnnotationDraftMapper` 的 `segment_version` → `res_annotation_draft`。
3. **过期口径清理**：正文与状态表中的「17 个测试类 97 tests」「契约 2 脚本」「不存在则拒绝启动」「生产部署应设为 false」等旧表述全部改为当前口径（设计书 P130／P230／P242／P295／P308／P429／P439／P550／P567／P584／P586／P602／P603／P624—P627、表 1-3 实现状态行与新增「验证通道」行、表 9-10 JSON 约定、表 12-1、表 13-2、附录修订记录 V1.4 行；分工书 P1／P44／P45／P46／P106／P110／P114／P115、表 0-7、表 1-4、表 4-1、表 4-2、表 6-2、表 6-4、表 7-3、表 8-1、表 9-2、表 10-1、表 10-5）。复核脚本 `out/scan_stale_docs.py` 的剩余命中均为留档：附录修订记录的 V1.2／V1.3 历史行（当时的 51 端点／44 码、97 tests）与本轮新增的缺陷描述行（曾误写 `segment_version`）。
4. **顺带修正仓库内指向 Word 的引用**：`README.md` 版本行推进为「分工 v1.7 · 设计 V1.4」；`docs/data-dictionary.md`（owner 是 C）只改设计依据的版本指针与三处「待同步」结论——按设计书修订记录核实为：37 张表 + 1 视图与 BIGINT 主键在 **V1.2** 已同步，个人切分存 `res_annotation_draft.segments_json` 的口径在 **V1.3** 补齐；未改 C 的任何表义描述。
5. **关闭遗留待办**：「后续」一节里「把《项目设计说明书》的 `CHAR(32)` 表述改为 `BIGINT`」经复核已完成——V1.4 全文 9 处命中均为 `VARCHAR(32)`，无 `CHAR(32)` 主键残留。
6. **证据（仓库外 `C:/Users/24569/SEII_project/out/`）**：改动脚本 `revise_docs_v14_v17.py`、逐处清单 `doc_changes.txt`、扫描 `scan_stale_docs.py`、纯文本差异 `design_v13_v14_diff.txt`（+44 −29 行）与 `division_v16_v17_diff.txt`（+20 −20 行）。脚本从旧版复制后重放，重复执行得到同样的 62 处与同样的差异行数（已复验两次）。

## CI 首跑失败与修复（同日第五轮）

`fix/a-baseline-align` 推送后，GitHub Actions 的 Backend job 在 `mvn -B test` 失败：`Tests run: 110, Failures: 0, Errors: 3`，3 个错误全在 `SchemaConsistencyIT`，日志给出 `APPLICATION FAILED TO START` 与

```
Parameter 0 of constructor in com.xilitai.annotation.service.AnnotationDraftService
required a bean of type 'com.xilitai.annotation.mapper.AnnotationDraftMapper' that could not be found.
```

1. **根因（已定位并复现，非猜测）**：`backend/src/main/java/com/xilitai/annotation/mapper/AnnotationDraftMapper.java` 的接口**没有 `@Mapper` 注解**，而 `XilitaiApplication` 是 `@MapperScan(value = "com.xilitai", annotationClass = Mapper.class)`——只登记带注解的接口，于是该 mapper 不生成 bean，`@Service AnnotationDraftService` 构造注入失败，Spring 上下文无法装配。其余 7 个 mapper 接口（`task`／`user`／`classes`，含本轮新增的 `GuideMapper`）都带 `@Mapper`，只有这一个漏。引入提交是 `0bc4440`（B，2026-12-14「feat(UC-07): 搭建标注 API 骨架…」），**已在 main 与 develop**，不是本分支带来的。
2. **影响面比测试失败更大**：上下文装不起来意味着**后端进程本身起不来**（`mvn spring-boot:run` 同样报这个错），不只是 CI 红。此前没人发现的原因正是 B1 那一节记录的缺陷：仓库里没有任何 `@SpringBootTest`，`AnnotationDraftServiceTest` 用 mapper 桩，静态 SQL 校验也不看 bean——两类通道都覆盖不到装配层。
3. **修复（两处，最小化）**：
   - `AnnotationDraftMapper.java` 补 `@Mapper` 与一行说明注解为何不可省（属实证缺陷顺手修，功能实现仍归 B）。
   - 新增 `backend/src/test/java/com/xilitai/persistence/ApplicationContextTest.java`（2 项，**不需要数据库**）：断言「每个 mapper XML 的 `namespace` 接口都必须注册为 bean」，并单独断言标注域 Service 与 mapper 同时存在。数据源指向不可达地址（`jdbc:mysql://127.0.0.1:1/...`）并设 `spring.datasource.hikari.initialization-fail-timeout=-1`，Hikari 不在启动时建池，因此只验装配不碰 SQL；命名用 `*Test` 而非 `*IT`，**不设门控，每次提交都跑**，与 `SchemaConsistencyIT` 的「真库语义」分工不重叠。
4. **先红后绿的证据**：修复前单独跑该类 → `Tests run: 2, Errors: 2`，异常链与 CI 完全一致（`NoSuchBeanDefinitionException: AnnotationDraftMapper`），即本地无 MySQL 也稳定复现；补上 `@Mapper` 后全量 `mvn -B -o test` → **`Tests run: 112, Failures: 0, Errors: 0, Skipped: 3`**（19 类 109 项执行，`SchemaConsistencyIT` 3 项仍按环境变量跳过）。`grep -rL @Mapper` 遍历 `*/mapper/*.java` 无其余漏标。
5. **基线数字再次变化**：后端由 18 类 107 tests → **19 类 109 tests ＋ 3 项门控 DB 集成用例**（README 已同步）。两份 Word 交付件里的 107 口径随之下一次刷新时再推进版本（V1.5／v1.8），本轮不动 Word，避免同一版本反复改。
6. **仍未验证的**：真库断言（草稿 CAS 命中 `res_annotation_draft`、`res_guide` 闭环、`segments_json` 的 JSON 往返）本地依旧跑不了（无 MySQL 凭据）；本次 CI 的 3 个错误全部发生在上下文阶段，**尚未走到 SQL**，所以 SQL 是否正确要等下一次 CI 才有结论。若 CI 再红，按报错改 IT 或 mapper，不删断言。

## 修订文件（按轮次）

- 第一轮（口径基线与跑器）：
- `README.md`：版本行、仓库结构（前端 tests/scripts、workbench/adjudication 落地状态、diagram 渲染）、快速开始（本地校验命令）、接口契约命名条、当前仓库状态、协作环境、测试与验收。
- `.github/workflows/ci.yml`：Frontend job 新增 `Run annotation regression suite`（`npm test`）。
- `backend/src/main/resources/db/seed.sql`：凭证注释改指本记录。
- `frontend/scripts/run-tests.mjs`：改用 esbuild JS API 并将中间产物写入 `node_modules/.cache`，修复 Windows 下 `.bin` 包装脚本无法 spawn 与杀软拦截 `%TEMP%` 写入导致的回归无法运行。
- 第二轮（M1 冲突处置）：`frontend/src/mocks/annotationHandlers.ts`（标签 16 码 + `MOCK_USER_IDS` 补 annotator2）、`frontend/src/mocks/handlers.ts`（补 `annotator2` 账号）、`contracts/openapi.yaml`（`relType` 枚举、`info.description` 端点口径与 health 例外）、`backend/src/main/resources/application-prod.yml`（新增）、`README.md`（契约规模、演示账号、认证与 prod profile、标签/关系码口径）。
- 第三轮（M1→M2 阻塞项）：
  - `backend/src/main/resources/mapper/annotation/AnnotationDraftMapper.xml`：表名 `segment_version` → `res_annotation_draft`（两处）。
  - 新增 `tests/contract/check_mapper_sql.py`；新增 `backend/src/test/java/com/xilitai/persistence/SchemaConsistencyIT.java`；新增 `backend/src/test/resources/application-test.yml`。
  - 新增 `backend/src/main/java/com/xilitai/task/mapper/GuideMapper.java` 与 `backend/src/main/resources/mapper/task/GuideMapper.xml`；`backend/src/main/java/com/xilitai/task/service/TaskService.java`（构造参数 + `requireGuideRegistered`，两个调用点）；`backend/src/test/java/com/xilitai/task/service/TaskServiceTest.java`（guide 桩 + 2 个拦截用例）。
  - `backend/src/main/java/com/xilitai/task/service/AssignmentService.java`（新增 `requireActiveAssignment`）；新增 `backend/src/test/java/com/xilitai/task/service/AssignmentServiceTest.java`。
  - `backend/pom.xml`（surefire `includes` 补 `**/*IT.java`）；`.github/workflows/ci.yml`（Contract job 新增 SQL 校验步骤；Backend job 注入 DB 集成测试环境变量）；`contracts/openapi.yaml`（两处 `guideVersion` 的 `description`）；`backend/src/main/resources/db/seed.sql`（新增 `res_guide` 两行）；`README.md`（校验命令、测试基线、DB 验证通道、目录树与 CI 描述）。
- 第五轮（CI 首跑失败修复）：`backend/src/main/java/com/xilitai/annotation/mapper/AnnotationDraftMapper.java`（补 `@Mapper`）；新增 `backend/src/test/java/com/xilitai/persistence/ApplicationContextTest.java`；`README.md`（测试基线 109 项、新增装配自检条）。
- 第四轮（Word 交付件同步）：`项目设计说明书_v1.4.docx`、`项目分工与对接说明_v1.7.docx`（仓库外）；`README.md` 版本行；`docs/data-dictionary.md` 的版本指针与三处「待同步」结论。脚本与差异清单在 `C:/Users/24569/SEII_project/out/`，不入仓库。
- 两份 Word 文档：V1.3／V1.6 见「文档基线」决定 7，V1.4／V1.7 见「Word 交付件同步」。
- 落地位置：以上修订基线为 main（`7bd1ade`）的分支 `fix/a-baseline-align`（跑器修复 + 文档/CI/注释对齐），合入 develop 后 CI 的 `npm test` 门禁方能生效。
