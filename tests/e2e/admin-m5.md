# A 域 UC-01～06 黑盒验收脚本（M5）

> 编写人：A（任务域 Owner，横向职责：契约 / CI / 里程碑）
> 依据：《项目设计说明书》V2.0、《项目分工与对接说明》v2.3、`contracts/openapi.yaml`（58 paths / 72 operations）
> 覆盖用例：UC-01 创建任务、UC-02 导入文书、UC-03 配置标签、UC-04 分配、UC-05 维护用户与班级、UC-06 领取
> 方法：等价类 / 边界值 / 判定表；接口错误码以 `ErrorCode.java` 为准

## 复测环境与准备

1. MySQL 8 独立测试库依次导入 `backend/src/main/resources/db/schema.sql`、`backend/src/main/resources/db/seed.sql`。
2. 启动后端：`cd backend && mvn spring-boot:run`（默认 `http://localhost:8080/api/v1`）。
3. 启动前端真实接口模式：`cd frontend && VITE_USE_MOCK=false npm run dev`（`http://localhost:5173`，`/api` 代理到 8080）。
4. 演示账号（seed）：`admin/admin123`（ADMIN+ANNOTATOR，登录时选「管理员」）、`annotator/annotator123`、`annotator2/annotator2pass`、`adjudicator/adjudicator123`、`teacher/teacher123`、`student/student123`。
5. 标签默认 16 项：SF、GF、SM、SM-C、GM、GM-L、GM-I、GM-U、GM-M、GM-O、IS、AS、SS、JG、JD、Non-O；关系固定 S/A/J/M/I。
6. 未特别说明时每个用例独立执行；含 `admin` 的操作均以激活角色 `ADMIN` 登录。若浏览器验收使用初始数据，请避免复用已存在的「案号 + 文书版本」组合。

## UC-01 创建任务

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-01-01 | `/admin/tasks/new` 填写标题、案由、起止时间，提交「创建任务」。预期：跳转任务详情，状态「草稿」，暂无正式任务号；「我的任务」列表可见该草稿；基本信息可继续修改后保存。 | 标题或案由留空、起止时间缺失或结束早于开始：前端校验拦截或后端返回参数错误，不新增任务。 | `TaskServiceTest#create*`、`AdminTaskFlowIT#adminTaskLifecycleFromDraftToClaim` |
| A-01-02 | 草稿任务进入任务详情，依次打开「文书」「标签配置」「人员分配」「发布」页签。预期：四类未齐备前「发布任务」不可用并列出缺失项，不生成任务号。 | 直接调用 `POST /tasks/{taskId}/publish`：四类配置任一项缺失返回 `400/2003 TASK_CONFIG_INCOMPLETE`。 | `TaskServiceTest#publish*` |
| A-01-03 | 草稿任务在任务列表与详情中可见，标注员 `/my-tasks` 不出现草稿任务；任务创建后默认带 16 项标签配置。 | 未登记的指南版本不可用于后续配置；任务发布后 `PUT /tasks/{id}/labels` 返回 `409/2020 LABEL_CONFIG_FROZEN`。 | `TaskServiceTest#setLabels*`、`AdminTaskFlowIT` |

## UC-02 导入文书并确认提取范围

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-02-01 | 详情「文书」页签点击「粘贴文本」或「显示纯文本导入」，粘贴含「本院认为，……」的文书正文并保存。预期：生成文书记录，提取状态 `PARSED`，候选范围为「本院认为」起的区间及置信度（主标记 0.98）；任务仍可继续配置。 | 空白正文：`400/2021 EXTRACT_TEXT_EMPTY`，不生成文书。相同「案号 + 文书版本」再次导入：`409/2016 DUPLICATE_DOCUMENT`。 | `TaskServiceTest#importText*`、`AdminTaskFlowIT` |
| A-02-02 | 在文书列表点「确认提取」，查看候选起止与原文；调整起止为合法区间后确认。预期：状态变 `CONFIRMED`，记录确认时间与 64 位 SHA-256 文本指纹；确认前不进入分配与标注。 | 起止越界、起点不小于终点：`400/2006 EXTRACT_RANGE_INVALID`；未确认文书尝试发布或分配：`400/2005 EXTRACT_NOT_CONFIRMED`。 | `TaskServiceTest#confirmExtract*`、`AdminTaskFlowIT` |
| A-02-03 | 上传 TXT / DOCX / PDF 文件（≤20MB），系统解析并展示候选范围；源文件与原文快照不被改写。 | 不支持后缀：`400/2014 UNSUPPORTED_FILE_TYPE`；空文件或解析失败：`400/2012 DOCUMENT_PARSE_FAILED`；损坏 PDF：状态 `FAILED` 并展示可读提示，可改用粘贴文本导入或人工校正；超过 20MB：`400/2015 FILE_TOO_LARGE`。 | `ParserTest`（DOCX/TXT/PDF 正常与损坏、工厂包装异常）、`CandidateExtractorTest`、`TaskServiceTest#importFile*` |

## UC-03 配置标签体系

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-03-01 | 详情「标签配置」页签显示默认 16 项标签（SF/GF/SM/SM-C/GM 及 GM 五个二级、非命题集）；选择指南版本（如 `GUIDE-2026.1`）后修改显示名、排序，点击「保存标签配置」。预期：保存成功并回显；发布前可反复保存，发布后整页只读并显示「已冻结（只读）」。 | 指南版本为空或超过 32 字符：`400/2007 LABEL_CONFIG_INVALID`；未登记版本：`400/2003 TASK_CONFIG_INCOMPLETE`；发布后保存：`409/2020 LABEL_CONFIG_FROZEN`。 | `TaskServiceTest#setLabels*`、`AdminTaskFlowIT` |
| A-03-02 | 标签树保持：命题一级仅 SF/GF/SM/GM，非命题一级仅 IS/AS/SS/JG/JD/Non-O；GM 必挂二级 GM-L/I/U/M/O；SM 下允许 SM-C。 | 标签项为空、编码或显示名为空、编码重复、分类非法、一级标签带父级、二级标签无父级、GM 缺二级、SM 下非 SM-C、GM 下非法二级：均返回 `400/2007 LABEL_CONFIG_INVALID`。 | `TaskServiceTest#setLabels*` |

## UC-04 分配标注员与裁定责任人

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-04-01 | 详情「人员分配」页签为某份已确认文书选择 2～5 名标注员（如 annotator、annotator2）和 1 名独立裁定人（adjudicator），点「保存该文书分配」。预期：保存成功，提示新增项数；「当前生效分配」列出 2 标注员 + 1 裁定人；发布前可调整单条分配。 | 标注员仅 1 人、超过 5 人、标注员重复、裁定人同时被列为标注员：`400/2008 ASSIGNMENT_INVALID`；同一文书批次重复：`400/2008`；文书不存在：`404/2004`。 | `AssignmentServiceTest#assign*`、`AdminTaskFlowIT` |
| A-04-02 | 在「当前生效分配」中调整被分配人；把原裁定人改为另一位合法裁定人，或替换一名标注员。预期：旧分配被撤销（保留历史记录），新分配生效，标注员总数仍为 2～5、裁定人仍唯一。 | 改后标注员数量越界、同人同角色重复、将裁定人直接改成标注员、被分配人停用或无对应角色（如学生）：`400/2008` / `400/2018 ASSIGNMENT_ROLE_MISMATCH`。 | `AssignmentServiceTest#update*` |
| A-04-03 | 发布前查看每份文书的分配；发布后再尝试调整分配。预期：发布后「人员分配」只读（无调整入口），任务详情显示生效分配条数；发布前生成的分配随发布生效。 | 发布后调用 `POST /tasks/{id}/assignments` 或更新分配：`409/2002 TASK_STATUS_INVALID`。 | `AssignmentServiceTest`、`TaskServiceTest#publish*` |

## UC-05 维护用户与班级

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-05-01 | `/admin/users` 点击「新建用户」，填写登录名、显示名、用户类型，多选角色（可兼选），提交「创建用户」。预期：新用户出现在列表，状态「启用」，角色标签完整；可按角色/状态/关键字筛选。 | 登录名重复：`409/2011 DUPLICATE_LOGIN_NAME`；角色为空、包含非法角色码、登录名过短：`400/2017 ROLE_INVALID` 或参数错误。 | `UserServiceTest#create*` |
| A-05-02 | 在用户列表对某用户点「停用」并确认。预期：状态变「停用」，历史数据保留；停用用户不可登录、不可被新分配。再点「恢复启用」可恢复。 | 管理员停用自己：`403/1002 FORBIDDEN`；对不存在用户操作：`404/2009 USER_NOT_FOUND`。 | `UserServiceTest#updateStatus*`、`AdminTaskFlowIT#userAndClassMaintenance` |
| A-05-03 | `/admin/classes` 点「新建班级」，选择启用且具有教师角色的账号作为教师，填写班级名与学期；进入「管理成员」添加启用学生。预期：班级与成员列表正确展示；成员可标记退出（`LEFT`），列表可按条件过滤。 | 教师不存在/停用/无 TEACHER 角色：`400/2022 CLASS_TEACHER_INVALID`；添加停用、无 STUDENT 角色或不存在学生：`400/2023 CLASS_MEMBER_ROLE_INVALID`；成员不存在：`404/2019 CLASS_MEMBER_NOT_FOUND`。班级成员关系不产生任何正式任务分配。 | `ClassServiceTest`、`AdminTaskFlowIT#userAndClassMaintenance` |

## UC-06 领取文书并打开工作台

| 编号 | 正常操作与预期 | 反例与边界 | 对应自动化 |
| --- | --- | --- | --- |
| A-06-01 | 完成 UC-01～04 后，在详情「发布」页签点击「发布任务」并确认发布。预期：生成任务号 `TASK-YYYYMMDD-nn`（例如 `TASK-20261230-01`），状态 `ACTIVE`，标签配置冻结，文书与分配只读。 | 文书未全部确认、任一份文书分配不满足 2～5 标注员 + 1 独立裁定人、或标签为空：`400/2003 TASK_CONFIG_INCOMPLETE`；任务号日序冲突由后端重试/报 `409/2013 TASK_NO_GENERATE_FAILED`，不生成重复任务号。 | `TaskServiceTest#publish*`、`AdminTaskFlowIT` |
| A-06-02 | 以 `annotator` 登录（激活 `ANNOTATOR`）打开 `/my-tasks`：可见已发布任务，点「查看我的文书」可见分配给本人的已确认文书。点「领取」：进入 `/workbench/documents/{docId}`，提示领取成功；页面不加载他人草稿/未裁定结果。 | 未分配用户（如 `admin` 以 ANNOTATOR 身份领取标注任务，或未分配的标注员）调用 `POST /tasks/{taskId}/documents/{docId}/claim`：`403/1002 FORBIDDEN`；草稿任务：`409/2002 TASK_STATUS_INVALID`；未确认文书：`400/2005 EXTRACT_NOT_CONFIRMED`；文书不存在：`404/2004 DOCUMENT_NOT_FOUND`。 | `AssignmentServiceTest#requireActiveAssignment*`、`AdminTaskFlowIT` |
| A-06-03 | 领取后返回 `/my-tasks` 再进入同一文书；`GET /tasks/mine` 只返回已发布（ACTIVE/FROZEN/ARCHIVED）且本人参与的任务；`GET /tasks/mine/documents` 只返回分配给本人的已确认文书。 | 未登录访问管理端页面/接口返回 `401/1001 UNAUTHORIZED`；以非 ADMIN 激活角色访问 `/admin/tasks` 被路由守卫拦回首页；标注员不能看到草稿任务或他人未分配文书。 | `TaskServiceTest#listMine*`、`AssignmentServiceTest`、`AdminRoleConvergenceTest` |

## 跨域提示（不属于本表执行，但验收时需联调确认）

- UC-06 领取后工作台切分、命题、关系、提交（B 域）与 UC-13～16 裁定冻结（C 域）见 `tests/contract/adjudication-export-cases.md` 与 `tests/integration/annotation-draft.md`；冻结后 A 的 `TaskService#syncFrozenStatusByDocument` 将任务汇总为 `FROZEN`（`TaskFreezeLinkageIT`，真库门控）。
- 管理端导出中心 `/admin/exports`、质量统计 `/admin/statistics` 属于 A 实现的管理端页面，消费 C 的 `export.*` 与 `quality.stats` 契约；导出/统计黑盒脚本见 C 域用例表与 `frontend/tests/admin-m4.regression.ts`，不在本表重复。
- 真实浏览器中的图表绘制（188 项原型基线）、CDP 回归与 24 用例汇总验收由 D 在 M5 统一组织留档；本表提供 A 域 6 个 UC 的可复测步骤。

## 正式验收记录（由验收人填写，未执行不勾选）

| UC | 执行用例编号 | 执行人 | 执行日期 | 结果（通过 / 阻塞） | 证据（截图 / 日志 / 记录） | 备注 |
| --- | --- | --- | --- | --- | --- | --- |
| UC-01 | 待填 |  |  |  |  |  |
| UC-02 | 待填 |  |  |  |  |  |
| UC-03 | 待填 |  |  |  |  |  |
| UC-04 | 待填 |  |  |  |  |  |
| UC-05 | 待填 |  |  |  |  |  |
| UC-06 | 待填 |  |  |  |  |  |

## 自动化对应与留档说明

- 服务层与接口层自动化：`TaskServiceTest`（47 项）、`AssignmentServiceTest`（37 项）、`UserServiceTest`（12 项）、`ClassServiceTest`（14 项）、`ParserTest`（7 项）、`CandidateExtractorTest`（8 项）、`AdminRoleConvergenceTest` 等。
- 真库闭环：`backend/src/test/java/com/xilitai/task/AdminTaskFlowIT.java`（2 项，`XILITAI_DB_IT=1` 时在 CI 的 MySQL 8 服务上执行，覆盖 UC-01～06 的任务创建→导入确认→标签→分配→发布→领取及用户/班级维护）。
- 本文档为人工黑盒复测脚本，**不代表浏览器验收已执行**；正式验收的截图、日志与录屏由 D 在 M5 验收报告中归档。
