# A 角色 M5 待办收尾记录（2027-01-01）

> 主责：A（项目/契约负责人、任务域 Owner）
> 基线：`develop @ 27b25c0`（PR #89，CI #207 成功）；本轮不改契约、schema 或前端。
> 依据：`docs/decisions/2026-12-31-M5-acceptance-sprint.md`、`docs/decisions/2026-12-31-A-sprint-autonomy.md`、`docs/decisions/2026-12-31-M5-defect-list.md`（D 维护）、`tests/e2e/` 四域记录。

## 一、本轮范围与决策

1. 完成 A 独立可执行的待办：DEF-001 裁定与修复、A 观察项（OBS）处置结论、README 与数据字典口径收尾、Downloads 三份文档同步。
2. 不代写、不伪造 D 的 M5 验收报告、188 项基线和演示录屏；不修改 D 维护的 `2026-12-31-M5-acceptance-report.md` 与 `2026-12-31-M5-defect-list.md`（A 的处置写入本记录，供 D 引用）。
3. 文档保持现有版本号原地更新（Downloads 的 `交付物状态_2027-01-01.docx`、`项目设计说明书_v2.2.docx`、`项目分工与对接说明_v2.5.docx`；原件保留不动）；仓库 `README.md` 与 `docs/data-dictionary.md` 同步到 v2.5 / V2.2（2027-01-01）。
4. 直接提交并推送到 `develop`。验证以 DEF-001 定向测试、全后端 `mvn -B -Pcoverage test` 与 6 个静态校验脚本为准；前端无代码改动，本轮不重跑前端。

## 二、DEF-001 裁定与修复

- **裁定**：契约 `/teach/frozen-documents[/{docId}]` 为唯一事实源，属后端路由缺陷；由 A 直接修复后端，不改契约、不改前端、不交 D、不延期。
- **根因**：`backend/src/main/java/com/xilitai/teach/SampleController.java` 类级 `@RequestMapping("/teach/samples")`，两个冻结文书方法被挂到 `/teach/samples/frozen-documents...`；契约与前端 `frontend/src/api/teach.ts` 调用 `/teach/frozen-documents...`。
- **修复**：类级前缀改为 `@RequestMapping("/teach")`；原有样例端点映射统一补 `/samples` 前缀：`/samples`（list/create）、`/samples/from-freeze`（createFromFreeze）、`/samples/{sampleId}`（detail）、`/samples/{sampleId}/freeze`（freeze）；两个冻结文书方法保持 `@GetMapping("/frozen-documents")`、`@GetMapping("/frozen-documents/{docId}")`，完整路径即契约。未改构造函数、契约或前端。
- **回归**：新增 `backend/src/test/java/com/xilitai/teach/FrozenDocumentRouteTest.java`（5 个 standalone MockMvc 测试）：冻结文书列表 200、详情 200 且 `data.docId=1`；旧路径 `/teach/samples/frozen-documents` 返回 400 且不调用 `FrozenSnapshotQueryService`（旧断言 404 失败：该路径会匹配 `/teach/samples/{sampleId}` 后类型转换失败，遂改为断言 400 与无服务调用）；`GET /teach/samples/1` 仍 200 并调用 `SampleService#getSample(1L,4L)`；学生访问冻结文书返回 403/1002。
- **定向验证**：`cd backend && mvn -B -Dtest=FrozenDocumentRouteTest test` — Tests run: 5, Failures: 0, Errors: 0。
- **后续**：D 域复测 UC-19 D-19-04（from-freeze 派生）及缺陷清单状态更新仍归 D；A 不修改 D 的缺陷清单。

## 三、OBS 处置结论

| 编号 | 现象 / 影响 | 责任域 | 本轮处置 | 理由 |
| --- | --- | --- | --- | --- |
| DEF-B-01 | 有向边终点落在命题框内，箭头被遮挡 | B | 已修复关闭（B：`0d4857e`） | B 域记录已复测：几何与外框图验证通过 |
| OBS-B-01 | 旧版本提交预期 400/3001，服务端返回 409/3001 | B | 已修复关闭（B：`21ba71e` 修正预期） | 与 OpenAPI 一致；再次提交旧版本返回 409/3001，原提交有效 |
| OBS-B-02 | 已有裁定时仍显示禁用撤回按钮 | B | 已修复关闭（B：`0d4857e`） | 按可撤回提交 ID 控制入口；裁定后入口消失，直接请求返回 409/4002 |
| OBS-01 | 新建用户初始口令未写入 `sys_user_credential`，新用户不能真实登录 | A/D（认证落库属 D） | 延期，保留为已知限制 | 验收使用 seed 演示账号；认证落库需跨域改契约/回归，非阻塞，交 D 后续处理 |
| OBS-02 | `GET /tasks/mine/documents` 返回草稿任务中已分配且已确认的文书 | A | 延期，接受为文书级授权边界 | 页面不展示草稿任务，`claim` 对草稿返回 409/2002；不构成跨用户泄露，改动需同步契约/测试 |
| OBS-03 | 未确认文书领取 409/2005 在正常发布流程不可达 | A | 延期，不改代码 | 发布要求全部文书 CONFIRMED；保留 `TaskServiceTest` 覆盖与验收文档说明 |
| OBS-C-01 | 关系轮/冻结只读页的论证图示预览暂停展示 | C | 延期 | 导出产物中的 argument-diagram.svg/png/jpg 正常生成，属展示非阻塞问题 |
| OBS-C-02 | 导出 ZIP 未见单独 manifest 清单文件（导出中心文案称打包全量） | C | 延期 | 导出记录、文件与 sha256 可核对，功能可用，属非阻塞口径问题 |
| OBS-C-03 | 最终冻结后新会话只显示只读提示与导出入口，冻结元数据仅冻结会话可见 | C | 延期 | 数据已冻结且可导出，属元数据展示非阻塞问题 |
| OBS-C-04 | 质量统计无数据时返回 1 条 sampleSize=0 聚合项而非空 items | C | 延期 | 不改变统计数值，属空态展示非阻塞问题 |

处置口径：A 不修 B/C 域观察项；B 域已修复关闭项以 B 域 e2e/基线记录为准，C 域 4 项与 A 域 3 项由 A 裁定延期并登记于此，供 D 汇总统一缺陷/遗留清单时引用。

## 四、文档同步

- `README.md`：版本指针改为分工说明 v2.5 / 设计说明书 V2.2（2027-01-01）；本地校验补 `check_coverage.py`、`mvn -B -Pcoverage test`、前端 114 项；CI 口径改为 `mvn -B -Pcoverage test` 后执行 `check_db_it_executed.py` 与 `check_coverage.py`；当前仓库状态日期与基线更新为 2027-01-01 / `27b25c0`；补充 D 域 `teach-login.md` 已回填（UC-19 D-19-04 因 DEF-001 跳过、UC-22 阻塞）、M5 报告/缺陷清单草稿已落盘（D 维护，报告称 188 项 55/188 通过、135 条依赖数据项跳过）、C 域 UC-13～18 验收通过及 DEF-001 由 A 修复待 D 复测。
- `docs/data-dictionary.md`：只改版本指针为 `V2.2` / `2027-01-01` / `项目设计说明书_v2.2.docx`，正文与 39 表口径不动。
- Downloads 三份文档：原地更新 `交付物状态_2027-01-01.docx`（DLV-04/05/07/09/10 与基线、CI 状态）、`项目设计说明书_v2.2.docx`（版本依据基线、测试数字/覆盖率、2.2 修订说明、D 记录与 DEF-001 状态）、`项目分工与对接说明_v2.5.docx`（T0.R7 基线、T6.R4、T7.R6、P114 目录状态）；原件保留。

## 五、本轮验证

| 验证项 | 结果 |
| --- | --- |
| DEF-001 定向测试 | 5 tests / 0 fail / 0 error |
| 全后端 `mvn -B -Pcoverage test`（未设 `XILITAI_DB_IT`） | 54 个测试类 507 tests；0 failure / 0 error；45 skipped（462 执行）；8 个门控真库测试类未在本机执行，以 CI 的 MySQL 8 服务执行结果为准 |
| JaCoCo / `check_coverage.py` | 全后端行 5413/6172 = 87.70%，分支 2572/3529 = 72.88%；行覆盖率 ≥70% PASS |
| 静态校验（6 脚本） | `check_openapi.py` 58 paths / 72 operations / 72 unique / 732 refs；`check_error_codes.py` 52 码；`check_mapper_sql.py` 39 表 / 20 mapper / 180 语句 / 19 seed / 2 指南；`check_security.py` 通过；`check_db_it_executed.py` 识别 8 个门控类（未设 DB_IT，仅列举）；`check_coverage.py` PASS |
| 前端 | 本轮无前端代码改动，未重跑；沿用前次 114 项通过、`npm run build` 成功基线 |
| CI | 推送后由 GitHub Actions 在 `develop` 执行（本轮改动涉及后端与文档） |

说明：JDK 25 下 JaCoCo 0.8.12 对 Mockito mock 类产生 `Unsupported class file major version 69` 告警，报告仍正常生成，为既有非阻塞工具链现象。

## 六、遗留与边界

- D 仍需完成：UC-19 D-19-04 / UC-22 复测、188 项中 D 报告记录的 135 条依赖数据项仍为 skip（本记录不代 D 填写/执行）、演示录屏两段、M5 验收报告定稿、`tests/e2e/teach-login.md` 剩余阻塞项解除、缺陷清单统一关闭记录。
- B/C/D 审阅 `docs/user-guide.md` 待补；M5 验收会与 v1.0 标签由 A 在 D 产出齐备后主持/打标。
- 本记录不修改 D 的 M5 报告/缺陷清单，D 可据本记录回填 DEF-001 修复提交与 A 的 OBS 处置结论。
