# A 域管理与任务后端集成说明（M5）

## 范围

覆盖 A 负责的 UC-01～06 任务域、用户管理、班级成员、解析模块，以及 A 实现的跨域边界：B 域标注工作台的分配鉴权、C 域冻结到 A 域任务状态的联动。浏览器级黑盒脚本见 `tests/e2e/admin-m5.md`。

## 本地执行方式

```powershell
# 后端（backend/；JDK 25，编译 release=17）
$env:JAVA_HOME='<JDK 路径>'
mvn -B test

# 若本机 MySQL 8 可用：先建库并导入 schema.sql + seed.sql，再开启真库门控
$env:XILITAI_DB_IT='1'
$env:DB_URL='jdbc:mysql://127.0.0.1:3306/xilitai?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai'
$env:DB_USERNAME='root'
$env:DB_PASSWORD='<本机口令>'
mvn -B test

# 静态契约/SQL/安全检查（仓库根目录）
python tests/contract/check_openapi.py
python tests/contract/check_error_codes.py
python tests/contract/check_mapper_sql.py
python tests/contract/check_security.py
python tests/contract/check_db_it_executed.py
```

`backend/src/test/resources/application-test.yml` 默认连接 `127.0.0.1:3306/xilitai`（root/root，可用 `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` 覆盖），与 CI 的 MySQL 8 服务一致。`AdminTaskFlowIT` 使用 `@Transactional`，测试结束回滚，不污染测试库。

## A 域自动化测试清单

| 测试类 | 项数 | 门控 | 覆盖内容 |
| --- | --- | --- | --- |
| `backend/src/test/java/com/xilitai/task/service/TaskServiceTest.java` | 47 | 无 | UC-01～06 服务层：创建、更新草稿、导入文件/文本与解析失败、确认提取范围与指纹、标签规范与冻结、发布前四类配置校验、任务号生成、领取鉴权、我的任务/文书、冻结联动 |
| `backend/src/test/java/com/xilitai/task/service/AssignmentServiceTest.java` | 37 | 无 | 分配读写：分配唯一裁定人、标注员 2～5、角色有效性、更新撤回、释放/拦截、标注与裁定写权限、`requireAnnotationDocument` 的 taskId 推导与锁 |
| `backend/src/test/java/com/xilitai/user/service/UserServiceTest.java` | 12 | 无 | 用户列表筛选、创建口令/角色校验、重复登录名、停用/启用、禁止停用本人 |
| `backend/src/test/java/com/xilitai/classes/service/ClassServiceTest.java` | 14 | 无 | 班级创建、教师角色校验、成员添加、状态变更、成员列表分页与包含退出成员 |
| `backend/src/test/java/com/xilitai/parse/ParserTest.java` | 7 | 无 | TXT/DOCX/PDF 解析正常与损坏、ParserFactory 包装异常与缺解析器 |
| `backend/src/test/java/com/xilitai/parse/CandidateExtractorTest.java` | 8 | 无 | 候选范围提取、标记置信度、回退全文、工厂格式识别 |
| `backend/src/test/java/com/xilitai/task/controller/AdminRoleConvergenceTest.java` | 5 | 无 | 管理端控制器激活角色收敛（ADMIN 角色门禁） |
| `backend/src/test/java/com/xilitai/task/AdminTaskFlowIT.java` | 2 | `XILITAI_DB_IT=1` | 真库 UC-01～06 主链：任务创建→默认标签→标签保存→文本导入解析→提取确认→草稿领取拒绝→分配→发布→领取成功/未分配拒绝→标签冻结；用户创建→班级创建→成员添加/退出→用户停用 |
| `backend/src/test/java/com/xilitai/task/service/TaskFreezeLinkageIT.java` | 2 | `XILITAI_DB_IT=1` | C 域冻结后任务状态联动与并发幂等（A↔C） |

## 跨域集成点

| 交接 | 入口 | 验证 |
| --- | --- | --- |
| A→D 认证 | 管理端 Controller 均调用 `securityService.requireRole(context, "ADMIN")`；任务发布后标注员以 `ANNOTATOR` 激活角色调用 `task.claimDocument` | `AdminRoleConvergenceTest`、`MockTokenActiveRoleChainTest`、`AdminTaskFlowIT` |
| A→B 标注 | 发布后 `res_task.status=ACTIVE`、文书 `CONFIRMED`、分配为 `ACTIVE`；B 域工作台通过 `AssignmentService#requireAnnotationDocument` 校验 taskId/assignmentId | `AssignmentServiceTest` 全部 `requireAnnotationDocument`/`requireActiveAssignment` 用例；B 域 `AnnotationWorkspaceDatabaseTest` 等真库测试 |
| C→A 冻结 | C 域 `adjudication.freeze` 调用 `TaskService#syncFrozenStatusByDocument(docId)`，同一事务写快照后任务全文书定稿则 `ACTIVE→FROZEN`，已 FROZEN 幂等 | `TaskFreezeLinkageIT`（真库门控）、`TaskServiceTest` 联动单测 |
| A→C 导出/统计 | A 管理端 `/admin/exports`、`/admin/statistics` 消费 C 的 `export.*`、`quality.stats`、`quality.listReports`，按单篇文书冻结状态判定可导出 | 契约校验 + `frontend/tests/admin-m4.regression.ts`/`export-m4.regression.ts`/`quality-m4.regression.ts`（前端 113 项回归的一部分） |

## CI 执行与本地限制

- `.github/workflows/ci.yml` 的 Backend job 启动 MySQL 8 服务（root/root，库 `xilitai`），导入 `schema.sql` + `seed.sql`，设置 `XILITAI_DB_IT=1` 后执行 `mvn -B test`；随后运行 `tests/contract/check_db_it_executed.py`，要求每个门控测试类都有 surefire 报告且 `tests>0 / skipped=0 / failures=0`，共 8 个门控类（含 `AdminTaskFlowIT`）。
- 2026-12-30 本地环境：MySQL 8 服务在运行但 root 口令非默认（`root/root` 报 ERROR 1045），Docker daemon 未启动，按项目约定不猜测/修改本机数据库口令；因此本地只能执行无库测试（当时 373 项，8 个门控类 43 项跳过），真库门控由 CI 的 MySQL 服务执行。
- A 分支提交时本地已执行：`mvn -B test` = **47 个测试类、416 tests、0 failures、0 errors、43 skipped**；合并 B/C M5 后当前 develop 全量为 **53 个测试类、502 tests**（本地执行 457、门控跳过 45），见 README；当时 `npm test` = **112 pass**；`npm run build` 成功；5 个契约/静态校验脚本通过。
- 未在本地执行：浏览器黑盒脚本（`tests/e2e/admin-m5.md`）与 188 项 CDP/原型基线；这些属于 M5 统一验收材料，由 D 汇总，不在本地伪造通过记录。

## 已知边界

- 管理端浏览器验收和截图/录屏需在集成环境按 `tests/e2e/admin-m5.md` 复测并填写记录。
- 真库门控用例在本地未运行，结论以 CI 执行结果为准；如 CI 未运行，不能将本地 `Skipped=43` 表述为真库通过。
- 单元测试覆盖率 ≥70% 尚未接入 CI 门禁；A 分支提交时的质量证据为 47 类 416 项测试与业务分支覆盖清单。后续 C 已引入 `coverage` profile，在其 M5 分支（46 类 370 tests）测得全后端行覆盖 78.0%，该快照未在合并后的当前 develop（53 类 502 tests）重跑，覆盖率统计重跑/门禁仍由 D 在验收阶段落地。
