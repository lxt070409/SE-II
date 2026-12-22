# M4 验收缺口处理决策记录（2026-12-23）

## 背景与目标

M4 阶段验收（见 `2026-12-22-M4-acceptance.md`）确认导出与质量统计主链路已打通，但存在以下缺口：仅支持 `DOCUMENT` 范围导出；统计报表归档与批量导出无契约；JSON 无布局坐标；图示未覆盖固定图元/嵌套关系节点；XLSX 产物与文档表口径不一致；统计缺标注员过滤、裁定完成率、平均耗时与历史报表归档；样本阈值口径不一致。本轮对上述缺口做契约、后端、schema、前端与测试的同步收口，不改变现有 `export.create`（DOCUMENT）与 `quality.stats` 的兼容语义。

## 决策

### 1. 导出范围与批量导出（C 域，UC-17）

- 契约新增 5 个端点，C 域端点由 8 个增至 13 个，总契约 53 paths/67 operations → 58 paths/72 operations/72 unique operationIds/732 refs，错误码仍为 52 个：
  - `export.createBatch`（`POST /exports/batch`）：`scope=TASK` 时按 `taskId` 导出任务下全部已冻结文书并打包 ZIP；`scope=STAT` 时导出质量统计报表，仅接受 `XLSX/JSON/ZIP`；支持 `taskId/from/to/dimension/annotatorId` 或 `reportId`。同步完成返回 `DONE`，超过阈值（默认 50 份）返回 `PENDING` 后轮询 `export.get`。无冻结文书返回 400/4002。
  - `export.scopeSummary`（`GET /exports/scope-summary`）：按 `docId` 或 `taskId`（可带 `from/to`）返回文书数、命题数、关系数、总计数与指南版本；`docId` 与 `taskId` 必须且只能提供一个，否则 400/9002。
  - `export.downloadPart`（`GET /exports/{exportId}/parts/{partNo}`）：下载批量导出超过 500MB 时的分片，需 Bearer 鉴权；调用方按 `export.get` 返回的 `parts[].fileUrl` 或 `partNo` 下载。
  - `quality.listReports`（`GET /quality/reports`）：分页查询已归档的只读历史统计报表，按生成时点倒序，筛选条件与 `quality.stats` 一致。
  - `quality.getReport`（`GET /quality/reports/{reportId}`）：回读历史报表归档时的完整统计快照，不受后续数据变化影响；不存在返回 404/9003，越权返回 403/1002。
- `export.create`（DOCUMENT）语义不变：同步渲染返回 `DONE`；显式 `SVG/PNG/JPG` 与 ZIP 尊重 `includeRelationDiagram`；`guideVersion` 若提供必须与冻结快照一致（不一致 400/9002）。
- 导出产物口径统一：
  - JSON 增加 `layout`（与 `propositions`、`relations` 并列），提供图示布局坐标，满足「布局坐标与关系数据分离」且可复现。
  - 图示固定图元：`S` 实心圆、`A` 空心圆、`J`、`M` 加号圆、`I` 框内斜线；方框只显示序号，支持嵌套关系节点。
  - XLSX 输出四表：命题列表、标签明细、关系矩阵、关系列表；文档旧「三表」口径以本轮实现为准并已同步契约用例。

### 2. 质量统计口径与历史报表（C 域，UC-18）

- `quality.stats` 新增查询参数 `annotatorId`；响应 `QualityStatsVO` 增加 `reportId` 与 `comparableThreshold`（默认 5，可配置）；`QualityStatItemVO` 增加 `adjudicationCompletionRate`（已裁定冲突数/冲突总数，无冲突为 1）与 `averageProcessingMinutes`（最早提交时间到冻结时间的平均分钟数）。
- 样本阈值：默认 `comparableThreshold=5`；样本量低于阈值时 `comparable=false` 但百分比数值仍返回，前端标「样本不足」，不再隐藏百分比或返回 null（修正旧 `sample<10` 隐藏口径）。
- 每次 `quality.stats` 查询在计算完成后把结果快照写入新表 `res_quality_report` 并返回 `reportId`；归档失败不阻断统计响应（`reportId=null`，仅告警）；历史报表只读追加，不被后续查询覆盖。
- 维度 `DOC/TASK/ANNOTATOR`、时间筛选 `from/to`（按定稿时间左闭右开，`from>to` 返回 400/9002）、教学数据排除与 `ADJUDICATOR` 仅可见其负责文书的权限语义保持不变。

### 3. Schema 增量（C 维护，39 表 + 1 视图）

- 新增 `res_export_part`：`part_id` 主键、`export_id`、`part_no`、`file_name`、`file_path`、`file_size`、`sha256`、`created_at`，唯一键 `uk_res_export_part_no(export_id, part_no)`，用于批量导出超过 500MB 的分片。
- 新增 `res_quality_report`：`report_id` 主键、`dimension`、`task_id`、`from_date`、`to_date`、`annotator_id`、`stat_time`、`frozen_doc_count`、`completely_consistent_doc_count`、`metric_snapshot` LONGTEXT、`generated_by`、`created_at`，约束 `ck_res_qreport_dim`；用于只读历史统计报表快照。
- `docs/data-dictionary.md` 已同步为 39 张表（`sys_` 4、`res_` 22、`tch_` 13）+ 1 视图，并补字段定义、索引、代码表与差异说明。

### 4. 前端与契约同步（A 管理端消费方）

- 导出中心 `/admin/exports` 支持 `DOCUMENT`/`TASK`/`STAT` 三种范围：展示 `export.scopeSummary` 范围计数；任务批量调用 `export.createBatch`；统计报表支持按归档报表编号或筛选条件导出；分片时列出分片并通过 `export.downloadPart` 下载。
- 质量统计页 `/admin/statistics` 增加标注员 ID 筛选、裁定完成率、平均耗时列；低样本仍展示百分比并标「样本不足」；展示归档信息并提供历史报表回看与一键导出入口。
- MSW `exportHandlers.ts` 与前端回归 `admin-m4.regression.ts` 同步新行为（97 项通过，其中 admin-m4 17 项）；`frontend/src/api/generated` 由 `npm run api:generate` 生成。

### 5. 测试补充

- 后端 `ExportServiceTest` 重写为 21 项，覆盖 DOCUMENT/TASK/STAT 导出、阈值异步与分片、scope-summary、报表导出、布局与多分片下载、权限与错误码。
- 后端 `QualityStatServiceTest` 重写为 13 项，覆盖三维度聚合、低样本可比标记、分歧分布、裁定完成率与平均耗时、历史报表归档/回读/越权。
- `ResearchTeachingIsolationIT` 的科研表数量断言随 schema 更新为 22 张（新增两张成果域表）。
- 契约用例 `tests/contract/adjudication-export-cases.md` 的 UC-17/UC-18 与错误码表同步更新（EX-01~13、QS-01~10；错误码继续使用 9002/9003/4002，不新增 40xx）。

## 验证结果

- 后端（临时 MySQL 8，`XILITAI_DB_IT=1`）：43 个测试类 317 tests，0 failures / 0 errors / 0 skipped，BUILD SUCCESS（本地无门控 276 项、7 个门控真库类 41 项全部执行）。
- 前端：`npm test` 97 项通过（annotation-m1 22、workbench-m2 19、adjudication-m3 21、admin-m4 17、teach-m4 18）；`npm run build` 成功（503 modules）。
- 契约静态校验：`check_openapi.py` 58 paths/72 operations/72 unique operationIds/732 refs；`check_error_codes.py` 52 codes；`check_mapper_sql.py` 39 表、20 mapper 文件/180 语句、seed 19、指南 2；`check_security.py` 通过。

## 备注

- 统计样本阈值口径由团队最终确认前，以配置 `comparableThreshold` 默认 5、低样本仅标记不隐藏数值为准；如需调整只改配置与用例。
- 设计说明书/分工说明本次未同步新版本号，文档侧仅同步仓库 README 与数据字典；若需更新 Box 文档，由后续文档同步任务处理。
- 既有未跟踪文件 `docs/decisions/2026-12-17-design-defense-decisions.md` 与 `docs/defense/` 不属于本轮改动。
