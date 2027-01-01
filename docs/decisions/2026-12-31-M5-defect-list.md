# M5 缺陷清单（DLV-10）

> 主责：D（质量负责人）汇总；各域 owner 修复本域缺陷；A 裁定非阻塞缺陷是否延期。
> 依据：《M5 验收补齐任务文档》M-08 缺陷标准、第 8 节缺陷管理流程。
> 红线：不伪造记录；关闭须记录修复提交号、复测人、复测结果与证据；不得以「口头确认」关闭。

## 一、缺陷状态说明

| 状态 | 含义 |
| --- | --- |
| 新建 | 已发现，待定责/修复 |
| 阻塞 | 影响主流程，需当场修复并复测 |
| 非阻塞 | 记录在案，由 A 裁定是否延期 |
| 已修复 | 记录修复提交号、复测人、复测结果与证据 |
| 已关闭 | 复测通过，缺陷关闭 |

## 二、缺陷清单

| 编号 | 域 | 严重级 | 发现途径 | 描述 | 影响 | 状态 | 责任人 | 修复提交号 | 复测结论 | 备注 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| DEF-001 | D(契约/后端) | 高 | UC-19 实机验收 | `GET /teach/frozen-documents` 返回 404/9003，与 `contracts/openapi.yaml` 契约（`teach.listFrozenDocuments`）不一致。后端 `SampleController` 类级 `@RequestMapping("/teach/samples")` 将 `/frozen-documents`、`/frozen-documents/{docId}` 错误挂到 `/teach/samples/frozen-documents` 下。 | UC-19「定稿复制」from-freeze 派生功能在真实环境不可用：前端 `src/api/teach.ts#listFrozenDocuments()` 按契约调 `/teach/frozen-documents`，必然 404，冻结文书列表无法加载。 | 已修复 | D | 见下节（修复提交号） | 通过（接口 200 + D-19-04 复测通过） | 见下节证据 |
| DEF-002 | D(后端/作答) | 中 | UC-22 实机验收 | 学生提交作答生成比对后，再点「保存草稿」会新建一条 `DRAFT` 作答（attemptNo+1），而 `getComparison` 用 `findLatestAnswer`（按轮次降序取「最新一条」）判断是否已提交，最新变为 DRAFT → 返回 5008「提交后可查看比对结果」，已提交的比对结果被草稿遮蔽。 | 学生提交后在下一轮保存草稿，将无法再查看上一轮的比对结果，直至草稿被提交。UC-21「保存草稿」与 UC-22「查看比对」产生数据互斥。 | 已修复 | D | 见下节（修复提交号） | 通过（接口 200 + UC-22 浏览器 2/2 通过） | 见下节证据 |
| DEF-003 | D(后端/跟进) | 高 | 188 基线 B-186 放开复测 | `FollowupMapper.xml` 的 `listCandidateSamples` 与 `countCandidateItems` 两处 `<choose><when test="weakPointType == 'R'">` 用单引号单字符 `'R'` 比较字符串，MyBatis OGNL 将 `'R'` 解析为 char 而与 String `weakPointType` 比较，触发 `NumberFormatException: For input string: "L"` → 500「服务器内部错误」。 | UC-23「发起跟进」候选样例查询（`GET /teach/followup/candidates`）任何请求均 500，跟进练习派生功能完全不可用。 | 已修复 | D | 见下节 | 通过（B-184/B-186 复测通过） | 见下节 |

## 三、缺陷详情

### DEF-001 frozen-documents 端点路径契约不一致

- **发现时间**：2027-01-01，提交 `ff27d94`，环境 MySQL 8 + 后端 8080 + 前端 5173（真实接口，`VITE_USE_MOCK=false`）。
- **复现步骤**：
  1. 以 `teacher/teacher123` 登录，获取 JWT。
  2. 按 openapi 契约请求 `GET /api/v1/teach/frozen-documents` → 返回 `{"code":9003,"message":"请求的资源不存在"}`，HTTP 404。
  3. 实际后端可用路径为 `GET /api/v1/teach/samples/frozen-documents` → HTTP 200（空列表，因本机库尚无冻结文书）。
- **根因**：`backend/src/main/java/com/xilitai/teach/SampleController.java` 类级 `@RequestMapping("/teach/samples")`，而其内的 `@GetMapping("/frozen-documents")`、`@GetMapping("/frozen-documents/{docId}")` 方法被错误归属到 `/teach/samples` 前缀下。
- **契约依据**：`contracts/openapi.yaml` L1872 `/teach/frozen-documents`（operationId `teach.listFrozenDocuments`）、L1893 `/teach/frozen-documents/{docId}`（`teach.getFrozenDocument`）。
- **前端影响面**：`frontend/src/api/teach.ts` L171-177（`listFrozenDocuments` / `getFrozenDocument`）、`frontend/src/api/generated/services/TeachService.ts` L117/L137；调用方 `frontend/src/views/teach/SampleNewView.vue`（from-freeze 派生界面）。
- **处置建议**：二选一，由 A 裁定——
  1. 改后端：将两个 frozen-documents 端点移出 `SampleController`，新建独立 `FrozenDocumentController` 挂 `/teach/frozen-documents`（对齐契约，改动最小、推荐）。
  2. 改契约：openapi 改为 `/teach/samples/frozen-documents`，前端生成代码同步（不推荐，路径语义弱）。
- **范围合规**：按任务文档第 10 节「不改契约/schema，修复阻塞缺陷除外，须走原评审流程」，本缺陷是否定性「阻塞」待 A 判断；若判定阻塞则按原评审流程修复。

### DEF-001 修复记录（2027-01-01）

- **修复方案**：新建独立 `FrozenDocumentController`（类级 `@RequestMapping("/teach/frozen-documents")`），将 `listFrozenDocuments`、`getFrozenDocument` 两端点从 `SampleController` 挪出、对齐 openapi 契约。**未改动 openapi 契约、未改动前端**（契约与前端本就正确，仅后端映射错位）。
- **改动文件**：
  1. `backend/src/main/java/com/xilitai/teach/FrozenDocumentController.java`（新增）
  2. `backend/src/main/java/com/xilitai/teach/SampleController.java`（删除两个 frozen-documents 端点 + 清理 FrozenSnapshotQueryService 依赖与 import）
- **复测人**：D（2027-01-01）
- **复测结果**：通过。接口层——`GET /teach/frozen-documents` 返回 200（含 1 条冻结文书 docId=1）；`GET /teach/frozen-documents/1` 返回 200（原文 + 2 命题 + 1 关系）；旧错误路径 `/teach/samples/frozen-documents` 已被 `/teach/samples/{sampleId}` 正确拒绝（400）。浏览器层——D-19-04 from-freeze 派生复测通过（1 passed）。
- **数据准备**：本机原无冻结文书，Faust 按 `FrozenSnapshotQueryService.load` 的 payload 规范（见其单测）对 doc_id=1 构造了一条合法 `res_freeze_snapshot` seed（guideVersion v1.2，payload 含 schemaVersion/docId/guideVersion/propositions/relations），用于复测 D-19-04。
- **待确认**：本缺陷为跨域契约缺陷，Faust 采用「改后端对齐契约」的处置方向（不动 openapi/前端）。请 A 确认此方向是否认可；若 A 倾向「改契约」，需同步 openapi + 前端生成代码，工作量更大。

### DEF-002 保存草稿遮蔽已提交比对结果

- **发现时间**：2027-01-01，提交 `f610792` 之后，UC-22 实机验收过程中。
- **复现步骤**：
  1. seed 数据：学生 5（`student/student123`）对练习 1（feedbackPolicy=F1）已提交第 1 轮（`tch_answer` answer_id=1，status=SUBMITTED），比对 `tch_comparison` 已生成。
  2. 学生登录 → 练习 1 详情 → 点「保存草稿」→ 后端 `saveAnswerInternal` 见最新作答 status=SUBMITTED，新建 answer_id=2（attemptNo=2，status=DRAFT）。
  3. 刷新或重新进入 → 前端调 `getComparison`，后端 `findLatestAnswer` 取「最新轮次」answer_id=2（DRAFT），判断 `status != SUBMITTED` → 抛 `5008 COMPARISON_NOT_READY`「提交后可查看比对结果」，比对反馈区不渲染。
- **根因**：`backend/src/main/java/com/xilitai/teach/AnswerService.java` `getComparison` L83 用 `answerMapper.findLatestAnswer`（按 attemptNo 降序，取最新作答，不论状态），未过滤「仅已提交作答」。草稿一旦成为最新轮次，即遮蔽已提交比对。
- **影响**：UC-21「保存草稿」与 UC-22「查看比对」数据互斥——学生提交后进入下一轮草稿，即看不到上一轮比对结果。非数据丢失（提交后比对仍在），属交互/语义缺陷。
- **处置建议**：`getComparison` 改为取「status=SUBMITTED 的最新一轮作答」，或新增 `findLatestSubmitted` 查询；草稿不应影响比对可见性。待 D 域 owner 评估是否阻塞（任务文档 M-08 标准）后修复。

### DEF-002 修复记录（2027-01-01）

- **修复方案**：新增 `AnswerMapper.findLatestSubmittedAnswer`（`WHERE status='SUBMITTED' ORDER BY attempt_no DESC LIMIT 1`），`getComparison` 改用该查询，比对可见性独立于草稿状态。`findLatestAnswer` 保留原语义（`saveAnswerInternal` 仍用它判断「新建轮次 vs 覆盖草稿」）。
- **改动文件**：
  1. `backend/src/main/java/com/xilitai/teach/AnswerMapper.java`（新增方法声明）
  2. `backend/src/main/resources/mapper/teach/AnswerMapper.xml`（新增 `findLatestSubmittedAnswer` SQL）
  3. `backend/src/main/java/com/xilitai/teach/AnswerService.java`（`getComparison` 改用新查询 + 注释说明）
- **复测人**：D（2027-01-01）
- **复测结果**：通过。接口层——保存草稿（`PUT /teach/exercises/1/answers`）制造 DRAFT 第 2 轮后，`GET /teach/exercises/1/comparison` 仍返回 200（`comparisonId=1`、`answerId=1`、propCounts OK×2/LD×1/MI×1、relCounts RM×1），不再 5008；浏览器层——UC-22 D-22-01/02 两条 Playwright 验收均通过（2 passed / 0 failed）。
- **数据清理**：复测产生的草稿（answer_id=3）已删除，库恢复 seed 干净状态（仅 answer_id=1 SUBMITTED）。

## 四、待补充

- 四域 UC-01～24 浏览器验收中发现的其他缺陷（A/B/C/D 各域 owner 回填）。
- 188 条基线放开 skip 执行后发现的数据/交互缺陷。

### DEF-003 跟进练习候选查询 OGNL 字符串比较异常

- **发现时间**：2027-01-01，放开 188 基线 D 域 skip（B-184 候选样例列表 / B-186 候选为空）复测时发现。
- **复现步骤**：
  1. 以 `teacher/teacher123` 登录，获取 JWT。
  2. 请求 `GET /api/v1/teach/followup/candidates?weakPointType=L&weakPointCode=SM-C` → HTTP 500「服务器内部错误」。
  3. 后端日志堆栈：`java.lang.NumberFormatException: For input string: "L"`，`Caused by` 指向 `FollowupMapper.listCandidateSamples` 的 MyBatis OGNL 求值。
- **根因**：`backend/src/main/resources/mapper/teach/FollowupMapper.xml` 的 `listCandidateSamples`（L37）与 `countCandidateItems`（L61）两处 `<when test="weakPointType == 'R'">`，单引号 `'R'` 在 MyBatis OGNL 里是 `char` 字面量，与 `String` 型参数 `weakPointType` 比较时 OGNL 尝试把 `"L"` 转数值，抛 `NumberFormatException`。应使用双引号 `"R"`（String 字面量）或 `'R'.toString()`。
- **影响**：UC-23「发起跟进」的候选样例查询接口对任何入参均 500，跟进练习派生链路（`/teach/followup`）在真实环境完全不可用。此前 188 基线 B-184/B-186 因 `test.skip` 未被执行，缺陷未被暴露。
- **修复**：两处 `<when test="weakPointType == 'R'">` 改为 `<when test="weakPointType == &quot;R&quot;">`（双引号 String 字面量）。
- **改动文件**：`backend/src/main/resources/mapper/teach/FollowupMapper.xml`（仅此一处）。
- **复测人**：D（2027-01-01）
- **复测结果**：通过。放开后的 B-184（候选样例列表，用 SM-C 查询）、B-186（候选为空，用不存在 code 查询）两条 Playwright 均通过；D 域 spec 全量 27 passed / 15 skipped / 0 failed。
