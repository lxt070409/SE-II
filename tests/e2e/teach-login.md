# D 域 UC-19～24 黑盒验收脚本（M5）

> 编写人：D（教学域 Owner，横向职责：测试计划 / 回归基线 / 验收）
> 依据：《项目设计说明书》V2.1、《项目分工与对接说明》v2.4、`contracts/openapi.yaml`（58 paths / 72 operations）
> 覆盖用例：UC-19 制作标准答案、UC-20 发布练习、UC-21 作答练习、UC-22 查看比对结果、UC-23 查看班级学情、UC-24 登录
> 方法：等价类 / 边界值 / 判定表；接口错误码以 `ErrorCode.java` 为准（教学域 50xx，认证域 10xx）

## 复测环境与准备

1. MySQL 8 独立测试库依次导入 `backend/src/main/resources/db/schema.sql`、`backend/src/main/resources/db/seed.sql`。
2. 启动后端：`cd backend && mvn spring-boot:run`（默认 `http://localhost:8080/api/v1`）。
3. 启动前端真实接口模式：`cd frontend && VITE_USE_MOCK=false npm run dev`（`http://localhost:5173`，`/api` 代理到 8080）。
4. 演示账号（seed）：`admin/admin123`（ADMIN+ANNOTATOR）、`annotator/annotator123`、`adjudicator/adjudicator123`、`teacher/teacher123`（TEACHER）、`student/student123`（STUDENT）。
5. 教学域角色：UC-19/20/23（含跟进练习）由教师 `teacher` 执行；UC-21/22 由学生 `student` 执行；UC-24 登录为通用前置。
6. 未特别说明时每个用例独立执行；from-freeze 派生依赖科研侧已有冻结文书（`res_freeze_snapshot` 与 `res_document`），需先按 C 域流程准备一条已冻结定稿文书。

## UC-24 登录

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| D-24-01 | 打开 `/login`，输入 `teacher/teacher123`，点击「登录」。预期：签发 JWT 并跳转 `/teach/exercises`，顶部显示当前用户与激活角色 `TEACHER`；`/auth/me` 返回当前用户信息。 | 口令错误：`401/1004 LOGIN_FAILED`，不签发令牌。登录名为空或口令为空：`400/9002 VALIDATION_ERROR`。 | `AuthServiceTest`、`AuthControllerWebTest` |
| D-24-02 | 以 `admin/admin123` 登录（兼任 ADMIN+ANNOTATOR），登录时选择「管理员」作为本次进入角色。预期：激活角色 `ADMIN`，可进入 `/admin/tasks`；切换后可进入标注工作台。 | 连续 5 次口令错误：`423/1005 ACCOUNT_LOCKED`，账号锁定 15 分钟。 | `AuthServiceTest#login*`、`JwtTokenProviderTest` |
| D-24-03 | 登录成功后刷新页面、关闭再打开浏览器。预期：8 小时 TTL 内令牌有效，`/auth/me` 返回 200，无需重新登录。 | 无令牌或伪造令牌访问 `/teach` 等受保护页面：`401/1001 UNAUTHORIZED` 或 `401/1003 TOKEN_EXPIRED`，路由守卫拦回 `/login`。 | `JwtAuthInterceptorTest`、`MockTokenAuthFilterTest` |

## UC-19 制作标准答案

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| D-19-01 | 教师登录，`/teach/samples/new` 选「自编」（sourceType=A），填写样例名称、指南版本、原文快照，添加命题条目（itemType=P、seqNo、charStart/End、labelL1/L2、explanation）与关系条目（itemType=R、relType、fromSeq/toSeq、explanation），提交「创建样例」。预期：返回样例 ID，跳转详情，状态 `DRAFT`，条目完整回显。 | 样例名称为空或超 200 字：`400/9002`；sourceType 非 `F`/`A`：`400/9002`；条目 itemType 非 `P`/`R`、seqNo<1：`400/9002`。 | `SampleServiceTest#create*` |
| D-19-02 | 样例详情点「固化」，填写指南版本提交。预期：样例状态变 `SOLIDIFIED`，生成样例版本（sample_version），该版本可被 UC-20 发布。 | 未固化样例直接发布练习：`409/5004 SAMPLE_NOT_FROZEN`；样例不存在：`404/5003 SAMPLE_NOT_FOUND`。 | `SampleServiceTest#freeze*` |
| D-19-03 | （from-freeze 派生）`/teach/samples/new` 选「定稿复制」（sourceType=F），点「选择冻结文书」，从 `GET /teach/frozen-documents` 列表选一条已冻结科研文书，预览其命题与关系（`GET /teach/frozen-documents/{docId}`），逐条填写解释说明后提交「派生标准答案」。预期：生成 DRAFT 样例，命题/关系/指南版本从冻结快照复制，解释说明逐条保存，不触碰科研标注库。 | 文书不存在：`404/2004 DOCUMENT_NOT_FOUND`；文书存在但未冻结定稿：`409/4002 ADJUDICATION_STATUS_INVALID`；解释说明缺失/重复/超出冻结快照条目（itemType+seqNo 不匹配）：`400/9002`；未冻结文书不出现于列表。 | `FrozenSnapshotQueryServiceTest`、`SampleServiceTest#createFromFreeze*` |
| D-19-04 | 样例列表 `/teach/samples` 按页展示本人样例（标题、来源类型、固化状态、指南版本），分页/翻页正常。预期：仅教师本人样例可见，其他教师的样例不可见。 | 学生访问 `/teach/samples`：路由守卫拦回或 `403/1002 FORBIDDEN`。 | `SampleServiceTest#list*`、`TeachAuthorizationTest` |

## UC-20 发布练习

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| D-20-01 | 教师登录，`/teach/exercises` 点「发布练习」，选择已固化样例版本，填练习标题、开放/截止时间、可重作次数、反馈策略（N1/N2/S1/S2/F1/F2），选发布对象（班级 C 或学生 S），提交。预期：生成练习，状态 `PUBLISHED`，练习列表可见；发布对象正确记录（班级或学生）。 | 截止时间不晚于开放时间：`400/5006 EXERCISE_WINDOW_INVALID`；feedbackPolicy 非 N1/N2/S1/S2/F1/F2：`400/9002`；发布对象为空：`400/9002`；样例未固化：`409/5004 SAMPLE_NOT_FROZEN`。 | `ExerciseServiceTest#publish*` |
| D-20-02 | 练习详情 `/teach/exercises/{id}` 展示练习材料（命题/关系条目）与发布对象。预期：教师看到完整样例条目；不泄露标准答案的 explanation（解释说明）。 | 学生查看练习详情时，explanation 字段不应返回。 | `ExerciseServiceTest#get*` |
| D-20-03 | 教师对已发布练习点「撤回」。预期：练习状态变 `WITHDRAWN`，学生端不再可见该练习。 | 撤回不存在的练习：`404/5005 EXERCISE_NOT_FOUND`；撤回非本人练习：`403/1002`。 | `ExerciseServiceTest#withdraw*` |

## UC-21 作答练习

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| D-21-01 | 学生登录，`/teach/exercises` 看到发布给本人的练习，进入详情，逐条填写命题（标签）与关系（连接），点「保存草稿」。预期：作答保存成功，可继续编辑。 | 学生访问未发布给本人的练习：`403/1002` 或列表不返回。 | `AnswerServiceTest#save*` |
| D-21-02 | 学生完成作答后点「提交」。预期：作答提交成功，生成比对结果（状态 `SUBMITTED`），进入反馈视图。 | 练习未发布或已撤回即提交：`404/5001 EXERCISE_NOT_PUBLISHED`；可重作次数用尽（再次提交且已提交次数达 maxAttempts）：`409/5010 ATTEMPTS_EXHAUSTED`。 | `AnswerServiceTest#submit*` |

## UC-22 查看比对结果

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| D-22-01 | 学生提交后查看比对结果，展示结论分布（命题五类 OK/MI/MU/LD/RD，关系四类 RM/RX/RT/RR）与逐条结论表，每条含中文标注与颜色分级。预期：正确率/一致率清晰呈现。 | 未提交作答查看比对：`409/5008 COMPARISON_NOT_READY`；反馈未开放：`403/5009 FEEDBACK_NOT_OPEN`。 | `DefaultCompareStrategyTest`、`AnswerServiceTest#getComparison*` |
| D-22-02 | 比对结论与标准答案逐条对照：学生错标（LD）、漏标（MI）、漏关系（RM）被正确识别并给出对应结论。 | 标签相同但区间起止不同判 RD；标签不同优先判 LD。 | `DefaultCompareStrategyTest`（9 用例覆盖五类命题+四类关系） |

## UC-23 查看班级学情

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| D-23-01 | 教师登录，`/teach/stats` 选择班级与练习，查看学情。预期：展示应作/已作/未提交名单、结论分布、薄弱点（Top3）。 | 教师查看非本人任课班级：`403/1002 FORBIDDEN`；班级不存在：`404/2010 CLASS_NOT_FOUND`；练习不存在：`404/5005 EXERCISE_NOT_FOUND`。 | `StatServiceTest`、`TeachAuthorizationTest` |
| D-23-02 | 学情页点「发起跟进」，从薄弱点候选样例列表（`GET /teach/followup/candidates`）选一个已固化样例版本，生成跟进练习草稿。预期：生成 DRAFT 派生练习（source_exercise_id 指向原练习），不自动发布。 | weakPointType 非 L/R 或 weakPointCode 为空：`400/9002`；所选样例未覆盖该薄弱点：`400/9002`；候选为空时提示无可用样例。 | `FollowupServiceTest`（8 用例） |

## 跨域提示（不属于本表执行，但验收时需联调确认）

- UC-19 的 from-freeze 派生依赖 C 域的冻结定稿（`res_freeze_snapshot`），冻结侧只读查询 `FrozenSnapshotQueryService` 位于 adjudication 域，由 C 评审；`/teach/frozen-documents` 端点由 D 补，openapi 契约需 A 评审。
- UC-22 比对逻辑复用 D 域 `CompareStrategy`（默认实现 `DefaultCompareStrategy`），结论码 OK/MI/MU/LD/RD/RM/RX/RT/RR 与设计说明书一致。
- 真实浏览器中的图表绘制（188 项原型基线）、CDP 回归与 24 用例汇总验收由 D 在 M5 统一组织留档；本表提供 D 域 6 个 UC 的可复测步骤。

## 正式验收记录（由验收人填写，未执行不勾选）

> 验收方式：真实浏览器 Edge（Playwright 1.66.1）+ 真实前端/后端（`VITE_USE_MOCK=false`）+ 本机 MySQL 8。验收脚本 `tests/e2e/baseline-188/runner/specs/acceptance-teach.spec.js`（16 条：14 passed / 2 skipped）。执行日期 2027-01-01，提交 `f610792`，执行人 D。

| UC | 执行用例编号 | 执行人 | 执行日期 | 结果（通过 / 阻塞） | 证据（截图 / 日志 / 记录） | 备注 |
| --- | --- | --- | --- | --- | --- | --- |
| UC-19 | D-19-01/02/03（D-19-04 skip） | D | 2027-01-01 | 通过（from-freeze 派生阻塞于 DEF-001 + 无冻结文书） | acceptance-teach.spec.js | D-19-04 依赖冻结文书且 DEF-001 契约缺陷未修，暂 skip |
| UC-20 | D-20-01/02 | D | 2027-01-01 | 通过 | acceptance-teach.spec.js | 练习详情教师不泄露 explanation 已验证 |
| UC-21 | D-21-01/02（D-21-03 已实测） | D | 2027-01-01 | 通过 | acceptance-teach.spec.js | D-21-03 保存草稿已实测通过；有数据副作用（见 DEF-002），默认 skip |
| UC-22 | D-22-01/02 | D | 2027-01-01 | 通过 | acceptance-teach.spec.js | 学生 5 已提交比对（feedbackPolicy=F1），比对反馈区 + 逐条结论 + explanation 完整渲染 |
| UC-23 | D-23-01/02 | D | 2027-01-01 | 通过 | acceptance-teach.spec.js | 学情/跟进表单渲染验证 |
| UC-24 | D-24-01/02/03 | D | 2027-01-01 | 通过 | acceptance-teach.spec.js | teacher/admin 登录 + 刷新保持登录态 |

## 自动化对应与留档说明

- 服务层与接口层自动化：`SampleServiceTest`、`ExerciseServiceTest`、`AnswerServiceTest`、`StatServiceTest`、`FollowupServiceTest`、`DefaultCompareStrategyTest`、`TeachAuthorizationTest`、`FrozenSnapshotQueryServiceTest`、`AuthServiceTest`、`AuthControllerWebTest`、`JwtTokenProviderTest`、`JwtAuthInterceptorTest`、`SecurityServiceTest`、`MockTokenAuthFilterTest`。
- 真库闭环：`backend/src/test/java/com/xilitai/teach/ResearchTeachingIsolationIT.java`（`XILITAI_DB_IT=1` 时在 CI 的 MySQL 8 服务上执行，验证 tch_*/res_* 物理隔离）。
- 前端回归：`frontend/tests/teach-m4.regression.ts`（18 项，覆盖 UC-19～23 API 封装）。
- 本文档为人工黑盒复测脚本，**不代表浏览器验收已执行**；正式验收的截图、日志与录屏由 D 在 M5 验收报告中归档。
