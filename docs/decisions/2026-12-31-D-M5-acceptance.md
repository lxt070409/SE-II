# 2026-12-31 D 域 M5 回归与验收材料

## 背景

M5 出口为全量回归与验收（黑盒 24 用例逐条过、单测 ≥70%、188 项基线回归、演示录屏）。D 负责教学域 UC-19～23、登录域 UC-24，并横向担任质量负责人（测试计划、回归基线、验收）。本轮在不改动业务代码和契约的前提下，补齐 D 域黑盒验收脚本、集成说明与覆盖率归档，并汇总 M5 整体验收口径。

## 完成内容

- 新增 D 域黑盒验收脚本 `tests/e2e/teach-login.md`（UC-19～24，含正常/反例/边界与正式验收记录表），补齐 A/B/C 三域脚本（`admin-m5.md`、`annotation.md`、`adjudication-export.md`）之后的最后一块，使 `tests/e2e/` 覆盖 UC-01～24 全量。
- 新增 D 域集成说明 `tests/integration/teach.md`（测试清单、跨域交接、门控与本地限制），补齐 `tests/integration/` 的 D 域缺口（原仅 A 的 `admin-m5.md`、B 的 `annotation-draft.md`）。
- 归档 D 域单测覆盖率：`mvn -B -Pcoverage test` 全量重跑，行覆盖与分支覆盖均达标（见下文）。
- 本文件为 M5 整体验收的 D 域留档，与 A 域 `2026-12-30-A-M5-acceptance.md`、C 域 `2026-12-30-C-M5-acceptance.md` 并列。

## 决策与口径

- 不新增或更改业务接口、schema、错误码；本轮仅补测试与文档，契约仍为 58 paths / 72 operations / 52 error codes。
- 真库门控沿用 `XILITAI_DB_IT=1`；`ResearchTeachingIsolationIT` 纳入 CI 的 MySQL 8 服务执行与 `check_db_it_executed.py` 断言（当前共 8 个门控类）。
- 2026-12-31 本机未设 `XILITAI_DB_IT=1`（本机无可用 MySQL 客户端，未启用真库门控），`mvn -Pcoverage test` 的 45 项门控真库用例按设计整类跳过，真库通过结论以 CI 的 MySQL 8 服务执行结果为准。
- 188 项 CDP/原型交互基线与演示录屏本轮按 Master 决策跳过（属验收阶段真机浏览器/录屏工具产出，由 D 在正式验收时统一组织），不在仓库中伪造已通过记录。

## 验证结果

- 后端（`backend/`，JDK 25 编译 release=17）：`mvn -B -Pcoverage test` → **53 个测试类、502 tests、0 failures、0 errors、45 skipped**（本地执行 457 项，8 个门控真库测试类 45 项因未设/不可用数据库跳过）。
- 覆盖率（JaCoCo 0.8.12，`-Pcoverage`，2026-12-31 全量重跑，与 C 域 M5 分支快照口径一致但基于当前 develop 全量）：
  - **全后端行覆盖 5396/6173 = 87.4%**，分支 2572/3529 = 72.9%；
  - **D 域（teach + auth + security）行覆盖 1194/1413 = 84.5%**，分支 522/694 = 75.2%；
    - `com.xilitai.teach`：行 1039/1246 = 83.4%，分支 464/610 = 76.1%；
    - `com.xilitai.auth`：行 61/72 = 84.7%，分支 28/46 = 60.9%；
    - `com.xilitai.common.security`：行 94/95 = 98.9%，分支 30/38 = 78.9%。
  - 结论：D 域行覆盖 84.5%、全后端 87.4%，均远超 ≥70% 门槛，无需补单测。
- 前端（`frontend/`）：`npm test` → 113 项回归（含 `teach-m4.regression.ts` 18 项）；`npm run build`（`vue-tsc --noEmit && vite build`）成功。
- 静态校验：`check_openapi.py`（58 paths / 72 operations）、`check_error_codes.py`（52 codes）、`check_mapper_sql.py`、`check_security.py`、`check_db_it_executed.py` 均通过（未设 `XILITAI_DB_IT` 时识别到 8 个门控类，不做执行断言）。

### JaCoCo 与 JDK 25 的已知兼容性说明

`-Pcoverage` 在 JDK 25（class file major version 69）下运行时，JaCoCo 0.8.12 会对 Mockito 动态生成的 mock 类（如 `CompareStrategy$MockitoMock…`）抛 `Unsupported class file major version 69` 的插桩 IOException。该异常被 JaCoCo 捕获后跳过 mock 类继续分析真实业务类，**不影响覆盖率报告生成与数值正确性**（mock 类本就不属于被测业务代码）；`mvn -Pcoverage test` 仍 BUILD SUCCESS。若后续升级 JaCoCo 至支持 Java 25 的版本可消除该告警，非 M5 阻塞项。

## 变更文件

- 文档：`tests/e2e/teach-login.md`、`tests/integration/teach.md`、`docs/decisions/2026-12-31-D-M5-acceptance.md`。

## 未完成 / 后续（M5 正式验收，D 汇总）

- 24 用例逐条留档：四域 e2e 脚本已齐（UC-01～24），但浏览器实机复测需在集成环境按各域脚本执行并填写「正式验收记录」表。
- 188 项 CDP/原型交互基线：尚未落地，需按需求附录 C 反向索引逐 REQ 建立基线清单与跑器（本轮跳过）。
- 演示录屏：正式验收阶段产出（本轮跳过）。
- 覆盖率 CI 门禁：目前 CI 无覆盖率门禁，如需将 ≥70% 固化为门禁，需由 A 在 CI 中接入 `-Pcoverage` 与断言（横向跨域，非 D 单方面可完成）。
