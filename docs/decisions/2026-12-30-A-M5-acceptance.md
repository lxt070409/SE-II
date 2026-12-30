# 2026-12-30 A 域 M5 回归与验收材料

## 背景

M5 出口为全量回归与验收（黑盒 24 用例、单测 ≥70%、188 项基线回归、演示录屏）。A 负责任务域 UC-01～06、管理端前端与解析模块，并横向维护契约、CI、里程碑；本轮在不改动业务代码和契约的前提下补齐 A 域测试缺口、真库门控用例与验收脚本。

## 完成内容

- 新增 `backend/src/test/java/com/xilitai/parse/ParserTest.java`（7 项）：TXT/DOCX/PDF 正常与损坏解析、`ParserFactory` 异常包装与缺解析器分支。
- 新增 `backend/src/test/java/com/xilitai/user/service/UserServiceTest.java`（12 项）：用户列表、创建、角色/登录名校验、停用/启用与禁止停用本人。
- 新增 `backend/src/test/java/com/xilitai/classes/service/ClassServiceTest.java`（14 项）：班级创建与教师校验、成员添加、状态变更、成员列表分页与退出成员过滤。
- 扩展 `backend/src/test/java/com/xilitai/task/service/TaskServiceTest.java` 至 47 项：草稿创建/更新、文件与文本导入、提取确认与指纹、标签规范化与冻结、发布前四类配置校验、任务号、领取鉴权与「我的任务/文书」。
- 扩展 `backend/src/test/java/com/xilitai/task/service/AssignmentServiceTest.java` 至 37 项：分配批次校验、更新/撤销、唯一裁定人、标注员 2～5、角色有效性及标注/裁定读写范围校验。
- 新增真库门控集成 `backend/src/test/java/com/xilitai/task/AdminTaskFlowIT.java`（2 项，`@EnabledIfEnvironmentVariable(named="XILITAI_DB_IT", matches="1")`、`@Transactional`）：UC-01～06 从草稿创建→默认标签→标签保存→文本导入解析→提取确认→分配→发布→领取的主链，以及 UC-05 用户/班级维护。
- 新增管理端黑盒验收脚本 `tests/e2e/admin-m5.md`（UC-01～06，含正常/反例/边界与正式验收记录表）与集成说明 `tests/integration/admin-m5.md`（测试清单、跨域交接、门控与本地限制）。

## 决策与口径

- 不新增或更改业务接口、schema、错误码；本轮仅补测试与文档，契约仍为 58 paths / 72 operations / 52 error codes。
- 真实 MySQL 真库测试沿用既有 `XILITAI_DB_IT=1` 门控；`AdminTaskFlowIT` 纳入 CI 的 MySQL 8 服务执行与 `check_db_it_executed.py` 断言（当前共 8 个门控类）。
- 2026-12-30 本地 MySQL 8 root 口令非默认（root/root 返回 ERROR 1045），Docker daemon 未启动；按既有演示账号基线约定不猜测/修改本机数据库口令，因此本地真库门控整类跳过，真库通过结论必须以 CI 执行结果为准。
- 浏览器黑盒、188 项 CDP/原型基线、24 用例汇总验收与演示录屏归 D 统一组织；A 提供可复测脚本，不在仓库中伪造已通过记录。单测覆盖率 ≥70% 仍由 D 在验收阶段归档，本轮不虚报覆盖率；后续 C 已引入 `coverage` profile 并在其 M5 分支（46 类 370 tests）测得全后端行覆盖 78.0%，该快照未在合并后的当前 develop 重跑，CI 仍无覆盖率门禁。

## 验证结果

- 后端（`backend/`，JDK 25 编译 release=17）：`mvn -B test` → **47 个测试类、416 tests、0 failures、0 errors、43 skipped**；本地执行 373 项，8 个门控真库测试类 43 项因未设/不可用数据库而跳过。（以上为 A 域 M5 分支提交时快照；合并 B/C M5 后当前 develop 全量为 53 类 502 tests，本地执行 457、门控跳过 45，见 README「测试与验收」。）
- 前端（`frontend/`）：`npm test` → **112 pass / 0 fail**；`npm run build`（`vue-tsc --noEmit && vite build`）成功。
- 静态校验：`check_openapi.py`（58 paths / 72 operations / 72 unique operationIds / 732 refs）、`check_error_codes.py`（52 codes）、`check_mapper_sql.py`（39 表 / 20 mapper 文件 / 180 语句）、`check_security.py`（607 files 安全基线通过）均通过；`check_db_it_executed.py` 在未设 `XILITAI_DB_IT` 时识别到 8 个门控类（含 `AdminTaskFlowIT`），不做执行断言。

## 变更文件

- 测试：`ParserTest.java`、`UserServiceTest.java`、`ClassServiceTest.java`、`TaskServiceTest.java`、`AssignmentServiceTest.java`、`AdminTaskFlowIT.java`。
- 文档：`tests/e2e/admin-m5.md`、`tests/integration/admin-m5.md`、`docs/decisions/2026-12-30-A-M5-acceptance.md`、`README.md`。

## 未完成 / 后续

- M5 整体验收（24 用例逐条留档、188 项基线、单测覆盖率门禁、演示录屏）由 D 汇总；A 域 6 个 UC 的浏览器复测需按 `tests/e2e/admin-m5.md` 在集成环境执行并填写记录。
- 如 CI 未执行 `AdminTaskFlowIT` 或真库门控失败，需在 M5 验收前修复；本地 373 项通过不等价于真库测试通过。
