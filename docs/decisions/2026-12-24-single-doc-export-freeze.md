# 2026-12-24 管理端导出按单篇文书冻结判定

## 背景

导出中心此前以 `res_task.status = FROZEN` 作为管理端导出前置条件，但冻结粒度本就是单篇文书：`adjudication.freeze` 为单篇文书写入 `res_freeze_snapshot` 并置 `res_document.finalized_at`，任务只有在全部文书冻结后才由 `TaskService#syncFrozenStatusByDocument` 汇总为 `FROZEN`。因此任务仍为 `ACTIVE` 时，已单独冻结的文书在管理端无法被导出，批量导出也被任务状态挡住。

## 决策

- 单篇文书是否可导出，以 `res_freeze_snapshot` 是否存在该 `doc_id` 的记录为准；不新增字段，不修改 schema。
- `res_document.finalized_at` 是提取确认时间，不是冻结时间，不能用它判断冻结；契约和 `DocumentVO` 新增 `frozen` / `frozenAt`，分别来自 `res_freeze_snapshot` 的 `EXISTS` 与 `frozen_at`。
- 管理端导出中心：`DOCUMENT` 范围允许任意任务下已冻结的单篇文书；未冻结文书不可提交/不可导出并给出明确提示。`TASK` 批量范围只打包任务下已冻结文书；若任务下没有已冻结文书则拒绝（4002），若仅部分冻结则提示批量范围只包含已冻结文书。
- 后端 `ExportService` 原本就是按单篇 `res_freeze_snapshot` 计数校验、任务批量也只筛已冻结文书，本次只补齐前端判定与 `DocumentVO` 的冻结状态透出。

## 变更

- 后端：`DocumentRecord`、`DocumentMapper.xml`、`DocumentVO` 透出单篇冻结状态；`TaskServiceTest` 增加映射单测。
- 契约：`contracts/openapi.yaml` 的 `DocumentVO` 增加 `frozen`、`frozenAt`。
- 前端：`frontend/src/api/admin.ts` 类型、`frontend/src/utils/adminExports.ts`（`isDocumentFrozen`、`canExportTaskBatch`）、`frontend/src/views/admin/ExportCenterView.vue` 按单篇文书冻结状态选择与校验。
- 前端 MSW：`frontend/src/mocks/exportHandlers.ts` 补充文书冻结字段、ACTIVE 任务下单篇已冻结示例（9103/9204），范围统计与批量导出只统计冻结文书。
- 测试：`frontend/tests/admin-m4.regression.ts` 更新断言并新增「单篇文书冻结即可导出」。

## 验证

- 后端：`mvn -B test`，318 tests，0 failures/errors，跳过 7 个门控真库测试类共 41 项（本地执行 277 项）。
- 前端：`npm test` 112 项全部通过；`npm run build` 成功。
- 契约：`check_openapi.py`（58 paths / 72 operations / 72 unique operationIds / 732 refs）、`check_error_codes.py`（52 codes）、`check_mapper_sql.py`（39 表 / 20 mapper 文件 / 180 语句）通过。
