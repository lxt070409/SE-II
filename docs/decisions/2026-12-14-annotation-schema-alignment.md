# 2026-12-14 标注域数据模型合并（B 草案并入 schema）

## 背景

M1 合并后标注域存在两套模型：

- `backend/src/main/resources/db/drafts/annotation-m1.sql`（B 负责人草案）：工作草稿 + 不可变提交快照 + 共享 CAS 版本；
- `backend/src/main/resources/db/schema.sql` / `docs/data-dictionary.md`：`res_segment_version` 带个人切分、`res_prop_set_version/res_proposition/res_relation` 直接承载草稿与定稿、`res_submission` 为提交版本。

`contracts/openapi.yaml` 的标注 schemas、`backend/src/main/java/com/xilitai/annotation/` 的 DTO/校验/测试均按 B 草案实现，两套模型会阻塞 M2 标注工作台。

## 决定

1. 采用 B 草案的"工作草稿 + 不可变提交快照 + 共享 CAS 版本"作为标注操作模型，合入 `schema.sql` 并统一使用 `res_annotation_*` 前缀：`res_annotation_draft`、`res_annotation_proposition`、`res_annotation_relation`、`res_annotation_submission`；并提供只读视图 `v_annotation_submission`（仅当前有效提交）。删除独立草案文件 `backend/src/main/resources/db/drafts/annotation-m1.sql`。
2. `res_segment_version` 收敛为统一切分版本：移除 `annotator_id/submitted_at`，唯一键改为 `(doc_id, version_no)`，状态仅 `DRAFT/PUBLISHED`；个人切分草稿存 `res_annotation_draft.segments_json`。
3. 保留规范化定稿表 `res_prop_set_version/res_proposition/res_relation/res_relation_layout` 作为裁定冻结后的规范结果；删除旧 `res_submission`，提交历史由 `res_annotation_submission` 承担。
4. 本决定取代 `docs/decisions/2026-12-14-schema-contract-alignment.md` 决定 5（独立切分模型）与其中 `res_submission` 相关口径。
5. 命题/裁定条目 `labelCode/subLabelCode` 最大长度统一为 8（契约、DTO、schema；`res_annotation_proposition.label_code/sub_label_code VARCHAR(8)`）。

## 影响面

- 全库 37 张表（sys_ 4 + res_ 20 + tch_ 13）+ 1 个视图；Owner B 表变为 10 张：`res_segment_version`、`res_segment`、`res_annotation_draft`、`res_annotation_proposition`、`res_annotation_relation`、`res_annotation_submission`、`res_prop_set_version`、`res_proposition`、`res_relation`、`res_relation_layout`。
- 标注实现方（B）后续 SQL/DAO 按 `res_annotation_*` 表名实现；`AnnotationController` 的占位实现不变。
- 裁定与导出（C）读取草稿提交时使用 `v_annotation_submission` 或 `res_annotation_submission` 的 `current_round IS NOT NULL` 过滤。
- 外部《项目设计说明书_v1.1.docx》仍写 34 张表与旧个人切分模型，待 A/C 同步为 37 张及最终表名（不纳入 Git）。
- `docs/data-dictionary.md` 已同步为 37 张表及新字段/约束/索引/不变式。

## 修订文件

- `backend/src/main/resources/db/schema.sql`
- `backend/src/main/resources/db/drafts/annotation-m1.sql`（删除）
- `contracts/openapi.yaml`
- `backend/src/main/java/com/xilitai/annotation/dto/AnnotationRequests.java`
- `tests/contract/annotation-m1-cases.md`
- `docs/data-dictionary.md`
- `docs/decisions/2026-12-14-annotation-schema-alignment.md`（本文件）
