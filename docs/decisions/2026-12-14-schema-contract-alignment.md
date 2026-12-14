# 2026-12-14 Schema、契约与字典冲突对齐修复

## 背景

成员 C 合并全库 schema 后，`contracts/openapi.yaml`、`backend/src/main/resources/db/schema.sql`、`docs/data-dictionary.md`、种子/前后端标签显示名以及《项目设计说明书_v1.1.docx》之间出现以下口径冲突：

- `feedback_policy` 旧语义（N1 不反馈/F1 仅教师可见等）与 SRS 正交语义（第 1 位 N/S/F、第 2 位 1/2）不一致；
- 标签一级/二级显示名与 SRS、用例文档不一致；
- 契约与 schema 的 scope、category、字段长度和导出格式不一致（导出格式是否包含 TXT、是否支持 JPG 存在分歧）；
- 教学表缺少字段或列名/类型不一致；
- schema 缺少 `sys_user_credential`；独立切分版本缺少 `annotator_id/status`；
- 设计说明书仍使用 `CHAR(32)` 主键、数字状态、旧字段名和 33 张表口径。

## 决定

1. **导出契约统一**：`ExportCreateRequest.formats` 与导出记录格式枚举为 `JSON/XLSX/SVG/PNG/JPG/ZIP`（移除 TXT、补 JPG）；`ExportCreateRequest.scope` 为 `DOCUMENT/TASK/STAT`，默认 `DOCUMENT`，对应 `res_export_log.scope`。
2. **标签配置与长度对齐**：`res_label_config.category` 统一为 `PROPOSITION/NON_PROPOSITION`；`LabelConfigItem` 长度 `code VARCHAR(20)`、`displayName VARCHAR(100)`、`parentCode VARCHAR(20)`；命题/裁定条目中的 `labelCode` 最长 8，`subjectKey/objectKey` 最长 32。
3. **标签显示名统一（全链路）**：一级标签为 SF 个别事实判断、GF 一般事实判断、SM 实质理由、GM 形式理由、IS 争议焦点、AS 主张、SS 支持性陈述、JG 裁判结论、JD 裁判理由说明、Non-O 其他非论证单元；二级标签 GM-L 法律条文 / GM-I 法律解释 / GM-U 习惯与行业惯例 / GM-M 道德与价值观念 / GM-O 其他 / SM-C 合同及合同解释。seed、TaskService 与前端 GuideDrawer/工作台占位页同步，不建 `label_l2` CHECK，由服务层按 `label_l1` 校验。
4. **feedback_policy 正交语义**：`CHAR(2)` 默认 `N1`；第 1 位 `N` 不开放（不展示比对）/ `S` 仅统计（只展示汇总）/ `F` 完整（逐条差异与解释），第 2 位 `1` 提交后 / `2` 截止后；合法组合 `N1/N2/S1/S2/F1/F2`。字典、设计说明书表 8-4 与代码表同步。
5. **独立切分模型**：`res_segment_version` 增加 `annotator_id`、`status (DRAFT/SUBMITTED/WITHDRAWN/PUBLISHED)`、`submitted_at`；唯一键改 `(doc_id, annotator_id, version_no)`；`is_published=1` 时必须为 `PUBLISHED` 且同文书仅一个已发布版本（CHECK + 唯一索引）。
6. **教学表对齐**：`tch_exercise` 补 `title/open_at/close_at/max_attempts/published_by/published_at/status/source_exercise_id` 及约束/索引；`tch_answer` 补 `view_count/last_viewed_at`；`tch_answer_item` 以 `item_type/seq_no` 替代 `item_seq`，`from_seq/to_seq` 扩为 `VARCHAR(32)`；`tch_class_member` 以 `(class_id, student_id)` 为联合主键并保留唯一 `member_id` 与 `joined_at/left_at`；`tch_followup` 改为 `new_exercise_id NOT NULL + weak_point_type + target_scope`。
7. **凭证表与归属**：新增 `sys_user_credential`（Owner D，与 `sys_user` 1:1，含 `password_hash/hash_algorithm/failed_login_attempts/locked_until/must_change_password`），全库共 34 张表；`tch_class`、`tch_class_member` 的 schema Owner 明确为 A（与分工文档一致）。
8. **校正副本字段**：`res_document` 增加 `source_doc_id BIGINT NULL` 与 `idx_res_document_source`，使设计说明书中的校正副本机制有 schema 支撑。
9. **设计说明书同步**：外部《项目设计说明书_v1.1.docx》更新为 34 张表（业务 32 + 流水 2）、`BIGINT AUTO_INCREMENT` 主键、大写状态代码、`DATETIME(3)`、新标签/反馈语义、教学字段与 `source_doc_id`，并在文档修订记录追加 1.2 行；文档改动不纳入 Git。

## 验证

- `python tests/contract/check_openapi.py`：通过（37 paths，51 operations，51 unique operationIds，483 refs resolved）。
- 后端 `mvn test`（IDEA JBR 25，编译 release 17）：通过。
- 前端 `npm run build`（含 openapi 生成与 vue-tsc）：通过。
- 更新后的设计说明书经 python-docx 重新打开并 dump 复核：表清单 34 张与 schema 一致，无遗留旧字段名/旧状态口径。

## 修订文件

- `contracts/openapi.yaml`
- `backend/src/main/resources/db/schema.sql`
- `backend/src/main/resources/db/seed.sql`
- `backend/src/main/java/com/xilitai/task/service/TaskService.java`
- `frontend/src/components/GuideDrawer.vue`
- `frontend/src/views/workbench/WorkbenchPlaceholderView.vue`
- `docs/data-dictionary.md`
- 外部文档：`C:/Users/24569/Desktop/大二/软件工程与计算II/项目设计说明书_v1.1.docx`（未纳入 Git）