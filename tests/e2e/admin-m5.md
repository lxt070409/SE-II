# A 域 UC-01～06 黑盒验收脚本（M5）

> 编写人：A（任务域 Owner，横向职责：契约 / CI / 里程碑）
> 依据：《项目设计说明书》V2.1、《项目分工与对接说明》v2.4、`contracts/openapi.yaml`（58 paths / 72 operations）
> 覆盖用例：UC-01 创建任务、UC-02 导入文书、UC-03 配置标签、UC-04 分配、UC-05 维护用户与班级、UC-06 领取
> 方法：等价类 / 边界值 / 判定表；接口错误码以 `ErrorCode.java` 为准
> 浏览器自动化：`tests/e2e/admin-m5.playwright.cjs`（Playwright + 本机 Edge，真实 JWT 后端 + 真实接口前端）；截图与运行日志在 `tests/e2e/evidence/admin-m5/`

## 复测环境与准备

1. MySQL 8 独立测试库依次导入 `backend/src/main/resources/db/schema.sql`、`backend/src/main/resources/db/seed.sql`。
2. 启动后端：`cd backend && mvn spring-boot:run`（默认 `http://localhost:8080/api/v1`）；真实登录验收使用 prod profile（`SPRING_PROFILES_ACTIVE=prod`，关闭 mock token）。
3. 启动前端真实接口模式：`cd frontend && VITE_USE_MOCK=false npm run dev`（`http://localhost:5173`，`/api` 代理到 8080）。
4. 演示账号（seed）：`admin/admin123`（ADMIN+ANNOTATOR，未指定角色时默认进入 ADMIN）、`annotator/annotator123`、`annotator2/annotator2pass`、`adjudicator/adjudicator123`、`teacher/teacher123`、`student/student123`。
5. 标签默认 16 项：SF、GF、SM、SM-C、GM、GM-L、GM-I、GM-U、GM-M、GM-O、IS、AS、SS、JG、JD、Non-O；关系固定 S/A/J/M/I。
6. 未特别说明时每个用例独立执行；含 `admin` 的操作默认以激活角色 `ADMIN` 登录（现行登录页无登录时角色选择器）。若浏览器验收使用初始数据，请避免复用已存在的「案号 + 文书版本」组合。
7. 浏览器自动化运行（PowerShell）：`$env:NODE_PATH = (npm root -g); node tests/e2e/admin-m5.playwright.cjs`。脚本使用 `fixtures/admin-m5/` 下 TXT/DOCX/PDF 样例，自动在独立验收库准备唯一时间戳数据并输出截图与 `run-log.json`；运行前请重置验仓库。
8. 数据库方仅在本机环境变量中注入凭据，不写入脚本、日志、截图或文档。

## UC-01 创建任务

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-01-01 | `/admin/tasks/new` 填写标题、案由、指南版本等，提交「保存草稿并进入配置」。预期：跳转任务详情，状态「草稿（未占号）」，暂无正式任务号；管理端任务列表可见该草稿；基本信息可继续修改并「保存基本信息」。 | 标题或案由留空：前端拦截；结束时间早于开始时间：后端返回 `400/9002`；标题为空白：`400`。 | `TaskServiceTest#create*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-01-02 | 草稿任务进入任务详情，依次打开「文书与提取确认」「标签配置」「人员分配」「发布」页签。预期：四类未齐备前「发布任务」禁用并列出缺失项，不生成任务号。 | 直接调用 `POST /tasks/{taskId}/publish`：四类配置任一项缺失返回 `400/2003 TASK_CONFIG_INCOMPLETE`。 | `TaskServiceTest#publish*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-01-03 | 草稿任务在管理端任务列表与详情中可见，标注员 `/my-tasks` 不出现草稿任务；任务创建后默认带 16 项标签配置。 | 未登记的指南版本不可用于配置：`POST /tasks` 与 `PUT /tasks/{id}/labels` 返回 `400/2003`；任务发布后 `PUT /tasks/{id}/labels` 返回 `409/2020 LABEL_CONFIG_FROZEN`。 | `TaskServiceTest#setLabels*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |

## UC-02 导入文书并确认提取范围

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-02-01 | 详情「文书与提取确认」页签点击「纯文本粘贴导入」，粘贴含「本院认为，……」的文书正文并点「保存纯文本文书」。预期：生成文书记录，提取状态 `PARSED`，候选范围为「本院认为」起的区间，置信度 98%（0.98）；任务仍可继续配置。 | 空白正文：前端提示「请粘贴文书正文」，直接 API 被请求校验拦截（`400/9002`）；相同「案号 + 文书版本」再次导入：`409/2016 DUPLICATE_DOCUMENT`。 | `TaskServiceTest#importText*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-02-02 | 在文书列表点「确认提取范围」，查看候选起止与原文；调整起止为合法区间后确认。预期：状态变 `CONFIRMED`，记录确认时间与 64 位 SHA-256 文本指纹；确认前不进入分配与标注。 | 起止越界、起点不小于终点：前端拦截；直接 API 返回 `400/2006 EXTRACT_RANGE_INVALID`；未确认文书尝试分配：`409/2005 EXTRACT_NOT_CONFIRMED`；尝试发布：`400/2003 TASK_CONFIG_INCOMPLETE`。 | `TaskServiceTest#confirmExtract*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-02-03 | 上传 TXT / DOCX / PDF 文件（≤20MB），系统解析并展示候选范围；源文件与原文快照不被改写。 | 不支持后缀：`400/2014 UNSUPPORTED_FILE_TYPE`；空文件：`422/2012 DOCUMENT_PARSE_FAILED`；损坏 PDF：保存为状态 `FAILED` 并展示可读兜底提示（仍可在列表查看）；超过 20MB：`413/2015 FILE_TOO_LARGE`。 | `ParserTest`、`CandidateExtractorTest`、`TaskServiceTest#importFile*`、`admin-m5.playwright.cjs` |

## UC-03 配置标签体系

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-03-01 | 详情「标签配置」页签显示默认 16 项标签（SF/GF/SM/SM-C/GM 及 GM 五个二级、非命题集）；选择指南版本（如 `GUIDE-2026.1`）后修改显示名、排序，点击「保存标签配置」。预期：保存成功并回显；发布前可反复保存，发布后整页只读并显示「已冻结（只读）」。 | 指南版本为空或超过 32 字符：请求校验 `400/9002`；标签项为空：`400/9002`；未登记版本：`400/2003`；标签编码重复：`400/2007`；发布后保存：`409/2020`。 | `TaskServiceTest#setLabels*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-03-02 | 标签树保持：命题一级仅 SF/GF/SM/GM，非命题一级仅 IS/AS/SS/JG/JD/Non-O；GM 必挂二级 GM-L/I/U/M/O；SM 下允许 SM-C。 | 标签项为空：`400/9002`；编码或显示名为空、编码重复、分类非法、一级标签带父级、二级标签无父级、GM 缺二级、SM 下非 SM-C、GM 下非法二级：业务校验返回 `400/2007 LABEL_CONFIG_INVALID`（部分被请求校验提前拦截的为 `400/9002`）。 | `TaskServiceTest#setLabels*`、`admin-m5.playwright.cjs` |

## UC-04 分配标注员与裁定责任人

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-04-01 | 详情「人员分配」页签为某份已确认文书选择 2～5 名标注员（如 annotator、annotator2）和 1 名独立裁定人（adjudicator），点「保存该文书分配」。预期：保存成功并提示新增项数；「当前生效分配」列出 2 标注员 + 1 裁定人；发布前可调整单条分配。 | 标注员仅 1 人（前端拦截）；超过 5 人：请求校验 `400/9002`；标注员重复、裁定人同时被列为标注员、同一文书批次重复：`400/2008 ASSIGNMENT_INVALID`；被分配人无对应角色：`400/2018`；文书不存在：`404/2004`。 | `AssignmentServiceTest#assign*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-04-02 | 在「当前生效分配」中选择替换对象并点「替换」；例如把文书 4 的一名标注员替换为系统管理员。预期：旧分配被撤销（保留历史记录），新分配生效，标注员总数仍为 2～5、裁定人仍唯一。 | 改后标注员数量越界、同人同角色重复、将裁定人直接改成标注员、被分配人停用或无对应角色（如学生）：`400/2008` / `400/2018`；分配记录不存在：`404/2024`。 | `AssignmentServiceTest#update*`、`admin-m5.playwright.cjs` |
| A-04-03 | 发布前查看每份文书的分配；发布后再尝试调整分配。预期：发布后「人员分配」只读（无调整入口/无保存按钮），任务详情显示生效分配条数；发布前生成的分配随发布生效。 | 发布后调用 `POST /tasks/{id}/assignments` 或 `PUT /tasks/{id}/assignments/{assignmentId}`：`409/2002 TASK_STATUS_INVALID`。 | `AssignmentServiceTest`、`TaskServiceTest#publish*`、`admin-m5.playwright.cjs` |

## UC-05 维护用户与班级

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-05-01 | `/admin/users` 点击「新建用户」，填写登录名、显示名、用户类型，多选角色（可兼选），提交「创建用户」。预期：新用户出现在列表，状态「正常」，角色标签完整；可按角色/状态/关键字筛选。 | 登录名重复：`409/2011 DUPLICATE_LOGIN_NAME`；角色为空：`400/9002`；包含非法角色码：`400/2017 ROLE_INVALID`；登录名过短：`400/9002`。新建用户暂存可选初始口令但未接认证落库（见观察项 OBS-01）。 | `UserServiceTest#create*`、`admin-m5.playwright.cjs` |
| A-05-02 | 在用户列表对某用户点「停用」并确认。预期：状态变「已停用」，历史数据保留；停用用户不可登录、不可被新分配。再点「恢复启用」可恢复登录。 | 管理员停用自己：`403/1002 FORBIDDEN`；对不存在用户操作：`404/2009 USER_NOT_FOUND`。 | `UserServiceTest#updateStatus*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-05-03 | `/admin/classes` 点「新建班级」，选择启用且具有教师角色的账号作为教师，填写班级名与学期；进入「管理成员」添加启用学生。预期：班级与成员列表正确展示；成员可「标记退出」（`LEFT`），勾选「显示已退出成员」后可见并「恢复在班」；班级成员关系不产生正式任务分配。 | 教师不存在/停用/无 TEACHER 角色：`400/2022 CLASS_TEACHER_INVALID`；添加停用、无 STUDENT 角色或不存在学生：`400/2023 CLASS_MEMBER_ROLE_INVALID`；成员不存在：`404/2019 CLASS_MEMBER_NOT_FOUND`。 | `ClassServiceTest`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |

## UC-06 领取文书并打开工作台

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-06-01 | 完成 UC-01～04 后，在详情「发布」页签点击「发布任务」并确认「确认发布」。预期：生成任务号 `TASK-YYYYMMDD-nn`（例如 `TASK-20261231-01`），状态 `ACTIVE`，标签配置冻结，文书与分配只读。 | 文书未全部确认、任一份文书分配不满足 2～5 标注员 + 1 独立裁定人、或标签为空：`400/2003 TASK_CONFIG_INCOMPLETE`；任务号日序冲突由后端重试/报 `500/2013 TASK_NO_GENERATE_FAILED`，不生成重复任务号。 | `TaskServiceTest#publish*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-06-02 | 以 `annotator` 登录（激活 `ANNOTATOR`）打开 `/my-tasks`：可见已发布任务，点「查看我的文书」可见分配给本人的已确认文书。点「领取并进入工作台」：进入 `/workbench/documents/{docId}`，页面不加载他人草稿/未裁定结果。 | 未分配用户（如 `admin` 以 ANNOTATOR 身份领取非其分配文书）：`403/1002 FORBIDDEN`；草稿任务：`409/2002 TASK_STATUS_INVALID`；未确认文书：`409/2005 EXTRACT_NOT_CONFIRMED`（正常发布流程下不可达，由单元测试覆盖）；文书不存在：`404/2004`。 | `AssignmentServiceTest#requireActiveAssignment*`、`AdminTaskFlowIT`、`admin-m5.playwright.cjs` |
| A-06-03 | 领取后返回 `/my-tasks` 再进入同一文书；`GET /tasks/mine` 只返回已发布（ACTIVE/FROZEN/ARCHIVED）且本人参与的任务；`GET /tasks/mine/documents` 只返回分配给本人的已确认文书；未分配文书不出现在列表。 | 未登录访问管理端页面/接口返回 `401/1001 UNAUTHORIZED`；以非 ADMIN 激活角色访问 `/admin/tasks` 被路由守卫拦回；标注员不能看到草稿任务或他人未分配文书。 | `TaskServiceTest#listMine*`、`AssignmentServiceTest`、`AdminRoleConvergenceTest`、`admin-m5.playwright.cjs` |

## 跨域提示（不属于本表执行，但验收时需联调确认）

- UC-06 领取后工作台切分、命题、关系、提交（B 域）与 UC-13～16 裁定冻结（C 域）见 `tests/contract/adjudication-export-cases.md` 与 `tests/integration/annotation-draft.md`；冻结后 A 的 `TaskService#syncFrozenStatusByDocument` 将任务汇总为 `FROZEN`（`TaskFreezeLinkageIT`，真库门控）。
- 管理端导出中心 `/admin/exports`、质量统计 `/admin/statistics` 属于 A 实现的管理端页面，消费 C 的 `export.*` 与 `quality.stats` 契约；导出/统计黑盒脚本见 C 域用例表与 `frontend/tests/admin-m4.regression.ts`，不在本表重复。
- 真实浏览器中的图表绘制（188 项原型基线）、CDP 回归与 24 用例汇总验收由 D 在 M5 统一组织留档；本表提供 A 域 6 个 UC 的可复测步骤。

## 正式验收记录（由验收人填写，未执行不勾选）

| UC | 执行用例编号 | 执行人 | 执行日期 | 结果（通过 / 阻塞） | 证据（截图 / 日志 / 记录） | 备注 |
| --- | --- | --- | --- | --- | --- | --- |
| UC-01 | A-01-01～A-01-03 | A（本地执行，Playwright + Edge 自动化） | 2026-12-31 | 通过 | `tests/e2e/evidence/admin-m5/uc01-task-draft.png`、`uc01-publish-blocked.png`、`uc01-admin-task-list.png`、`run-log.json` | 执行代码提交 `5f80d88`；0 阻塞缺陷 |
| UC-02 | A-02-01～A-02-03 | A（本地执行，Playwright + Edge 自动化） | 2026-12-31 | 通过 | `tests/e2e/evidence/admin-m5/uc02-text-imported.png`、`uc02-extract-panel.png`、`uc02-confirmed.png`、`uc02-upload-txt.png`、`uc02-upload-docx.png`、`uc02-upload-pdf.png`、`run-log.json` | TXT/DOCX/PDF 均实测；损坏 PDF 兜底为 API 负例 |
| UC-03 | A-03-01、A-03-02 | A（本地执行，Playwright + Edge 自动化） | 2026-12-31 | 通过 | `tests/e2e/evidence/admin-m5/uc03-labels.png`、`uc03-labels-saved.png`、`uc06-labels-frozen.png`、`run-log.json` | 16 项默认标签、两级树与冻结实测 |
| UC-04 | A-04-01～A-04-03 | A（本地执行，Playwright + Edge 自动化） | 2026-12-31 | 通过 | `tests/e2e/evidence/admin-m5/uc04-assignments.png`、`uc04-reassigned.png`、`run-log.json` | 4 份文书共 12 条生效分配；替换标注员后旧记录撤销 |
| UC-05 | A-05-01～A-05-03 | A（本地执行，Playwright + Edge 自动化） | 2026-12-31 | 通过 | `tests/e2e/evidence/admin-m5/uc05-users-created.png`、`uc05-classes.png`、`uc05-classes-left.png`、`run-log.json` | 含停用/恢复、班级退出/恢复；见观察项 OBS-01 |
| UC-06 | A-06-01～A-06-03 | A（本地执行，Playwright + Edge 自动化） | 2026-12-31 | 通过 | `tests/e2e/evidence/admin-m5/uc06-ready-to-publish.png`、`uc06-published.png`、`uc06-my-tasks.png`、`uc06-workbench.png`、`uc06-annotator-admin-denied.png`、`run-log.json` | 真实领取进入工作台；非 ADMIN 路由守卫拦截 |

## 浏览器自动化执行记录（2026-12-31）

- 分支与基线：`feat/a-m5-sprint`；被测应用代码执行时提交 `5f80d88`（验收脚本、证据与本记录随后提交，不改变应用代码）。
- 环境：Windows；Node v26.15.0；JDK 25.0.2（编译 `release=17`）；Maven 3.9.16；MySQL 8.0.44；Microsoft Edge 159.0.4402.78；Playwright 1.60.0。
- 启动方式：后端 `SPRING_PROFILES_ACTIVE=prod`（真实 JWT、`mock-token-enabled=false`）监听 8080 `/api/v1`；前端 `VITE_USE_MOCK=false` 监听 5173。验收库由 `schema.sql` + `seed.sql` 重置后初始化（39 张基础表 + 1 视图，seed 6 用户/2 指南/1 任务）。
- 命令：PowerShell 下 `$env:NODE_PATH = (npm root -g); node tests/e2e/admin-m5.playwright.cjs`。
- 结果：`ADMIN-M5 PLAYWRIGHT ACCEPTANCE: PASS`；17/17 用例（A-01-01～A-06-03）通过；167/167 检查项通过；截图 22 张；0 页面脚本错误；`run-log.json` 记录 1 条控制台 404 错误（未指明具体资源，未影响任何断言）。
- 证据：`tests/e2e/evidence/admin-m5/run-log.json`（运行时间、分支/提交、环境、逐项检查、截图清单、观察项）及 22 张 `uc*.png` 截图。
- 复跑前注意：请重置独立验收库；脚本使用唯一时间戳生成任务名/案号，若在已有数据上重复运行需避免复用「案号 + 版本」。

### 观察项与已知限制（非阻塞，交 A/D 在缺陷清单中裁定）

- OBS-01（跨域）：UC-05 新建用户表单有可选「初始口令」，但 `UserService` 当前未写入 `sys_user_credential`，新建用户暂不能用于真实登录；本轮验收使用 seed 账号登录，未将新建用户登录纳入用例，建议后续由 A/D 确认接口归属并补齐。
- OBS-02（边界）：`GET /tasks/mine/documents` 按「分配给本人 + 已确认」返回文书；若草稿任务已提前分配并确认文书，该接口会包含其文书，但 `/my-tasks` 仅展示已发布任务且 `claim` 对草稿任务返回 `409/2002`，因此不构成 UI 泄露；是否进一步按任务状态收紧由 A 裁定。
- OBS-03（路径可达性）：未确认文书的领取 `409/2005` 在正常发布流程下不可达（发布要求全部文书 `CONFIRMED`），已由 `TaskServiceTest` 单元测试覆盖，本表保留为接口语义说明。

## 自动化对应与留档说明

- 服务层与接口层自动化：`TaskServiceTest`（47 项）、`AssignmentServiceTest`（37 项）、`UserServiceTest`（12 项）、`ClassServiceTest`（14 项）、`ParserTest`（7 项）、`CandidateExtractorTest`（8 项）、`AdminRoleConvergenceTest` 等。
- 真库闭环：`backend/src/test/java/com/xilitai/task/AdminTaskFlowIT.java`（2 项，`XILITAI_DB_IT=1` 时在 CI 的 MySQL 8 服务上执行，覆盖 UC-01～06 的任务创建→导入确认→标签→分配→发布→领取及用户/班级维护）。
- 浏览器闭环：`tests/e2e/admin-m5.playwright.cjs` 于 2026-12-31 在本机真实前后端环境执行通过（见上节），证据随仓库留存；D 的 M5 验收报告引用本记录与证据即可，无需重复人工点测同一路径；如界面变更，重跑脚本并更新本节记录。
