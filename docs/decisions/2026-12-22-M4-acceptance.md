# M4 阶段验收记录（导出与统计，PR #67）

- 日期：2026-12-22
- 验收人：A（项目负责人/契约 owner）；基线：`develop` @ `b5fd028`（含 PR #67 `feat-c-uc17-18-export-stats`，代码提交 `a1006bc`）
- 范围：UC-17 导出、UC-18 质量统计，以及 A 侧管理端导出中心/质量统计页面与契约一致性

## 结论

核心链路通过：`export.create` → `export.get` → `export.download` 可用，六格式产物可生成并鉴权下载；`quality.stats` 支持 DOC/TASK/ANNOTATOR 三维度，新增完全一致文书数、分歧分布与标注员采纳率后，满足 UC-17/UC-18 的主体目标。仍遗留批量导出、统计报表归档/导出、JSON 布局坐标与图示固定图元等缺口，详见下文。

## 本轮修复（A 验收期间提交）

1. `export.create`：自定义 `guideVersion` 必须与冻结快照一致，否则 `400 / 9002`（「指南版本与冻结版本不一致」），产物与记录统一使用冻结快照版本。
2. 显式 `SVG/PNG/JPG` 尊重 `includeRelationDiagram`；`false` 时输出占位说明，不再强制生成关系图。
3. `quality.stats` 补齐字段：`submittedVersionCount`、`completelyConsistent`、`adjudicationStatus`、`conflictByLabel`（按一级标签聚合）、`conflictByRelationType`（按关系类型聚合）、`annotationCount`、`adoptedCount`、`adoptionRate`；顶层增加 `frozenDocCount`、`completelyConsistentDocCount`。DOC/TASK/ANNOTATOR 行分别给出对应值。
4. `res_quality_stat` 由 `countQualityStat==0` 才插入改为每次统计调用写入快照（失败仅告警不阻断查询）；单测验证连续两次调用写入两次。
5. 前端 `QualityStatsView` 增加冻结文书/完全一致文书、已提交版本、完全一致列、标注量与采纳率，以及命题/关系分歧分布列表；同步 MSW mock 与 `admin-m4.regression.ts` 断言。
6. 契约 `contracts/openapi.yaml` 同步上述字段及导出 `scope`/`guideVersion`/`includeRelationDiagram` 语义。

## 验证结果

- 契约：`check_openapi.py` OK（53 paths / 67 operations / 67 unique operationIds / 692 refs）；`check_error_codes.py` OK（52 码）；`check_mapper_sql.py` OK（37 表、20 mapper/171 语句、seed 19、guide 2）；`check_security.py` OK（578 files）。
- 后端：临时 MySQL 8（127.0.0.1:33307，导入 schema+seed）+ `XILITAI_DB_IT=1` 执行 `mvn -B clean test`：43 个测试类 301 tests，0 failures / 0 errors / 0 skipped，BUILD SUCCESS；7 个门控真库类 41 项全部真实执行。未启用门控时本地执行 260 项、跳过 41 项。
- 前端：`npm test` 93 项通过（annotation-m1 22、workbench-m2 19、adjudication-m3 21、admin-m4 13、teach-m4 18）；`npm run build` 成功（vue-tsc + vite build）。

## 遗留缺口（需要 C / 团队后续处理）

1. 导出 `scope` 当前仅实现 `DOCUMENT`；`TASK` 批量导出与 `STAT` 统计报表导出返回 `400 / 9002`，导出阈值与批量异步打包待补契约与实现。
2. 导出前范围计数（文书/命题/关系数确认）尚未提供契约与页面展示。
3. 导出产物：JSON 不含布局坐标；SVG/PNG/JPG 图示仅命题框+连线，未覆盖 S/A/J/M/I 固定图元与嵌套关系节点，复合引用编号需核对；XLSX 当前 4 表（命题列表/标签明细/关系矩阵/关系列表）与设计说明书「至少三表」口径需统一。
4. 质量控制：统计未支持 `annotatorId` 过滤、裁定完成率、平均耗时；无 `res_report` 报表归档与 XLSX 导出，`res_quality_stat` 是统计快照记录但尚无历史报表查询接口。
5. 样本口径冲突：当前实现 `sampleSize<10` 时 `comparable=false` 且隐藏百分比；设计说明书 V2.0 口径为「不设自动阈值、样本=参与文书数」，SRS 为「阈值默认 5 且数字照常显示」，需团队统一后在契约与测试中固化。
6. 前端管理端导出中心/质量统计仍通过 MSW mock 进行离线回归，真实后端联调待后续补 e2e。
