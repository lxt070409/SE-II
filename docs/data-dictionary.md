# 数据字典

Owner：C（数据负责人·裁定成果域）

- 对应 DDL：`backend/src/main/resources/db/schema.sql`（schema v1，全库 39 张表：sys_ 4 张、res_ 22 张、tch_ 13 张，另含 1 个视图 `v_annotation_submission`）
- 设计依据：《项目设计说明书》第 3 章（表 3-2 全清单、3.3 详表、3.4 不变式、3.5 索引）；当前文档版本 V2.2（文件 `项目设计说明书_v2.2.docx`，2027-01-01），本节口径自 v1.2 起对齐
- 维护规则：新增/修改表必须先改 `schema.sql` 并重建本文件对应小节；服务层校验与数据库约束的分工见 §6

## 1. 总览

### 1.1 表清单（39 张）

| # | 表 | 域 | 职责 | 主键 |
|---|---|---|---|---|
| 1 | `sys_user` | 用户与权限 | 用户与身份 | user_id |
| 2 | `sys_user_role` | 用户与权限 | 多角色授权 | user_role_id |
| 3 | `sys_login_log` | 用户与权限 | 登录与失败留痕 | login_log_id |
| 4 | `res_task` | 任务与文书 | 任务与配置快照 | task_id |
| 5 | `res_label_config` | 任务与文书 | 任务级标签树快照 | label_config_id |
| 6 | `res_document` | 任务与文书 | 文书与正文快照 | doc_id |
| 7 | `res_assignment` | 任务与文书 | 标注与裁定分配 | assignment_id |
| 8 | `res_guide` | 任务与文书 | 指南版本与文件标识 | guide_id |
| 9 | `res_segment_version` | 标注域 | 统一切分版本 | segment_version_id |
| 10 | `res_segment` | 标注域 | 切分片段 | segment_id |
| 11 | `res_annotation_draft` | 标注域 | 标注工作草稿（共享 CAS 版本） | draft_id |
| 12 | `res_annotation_proposition` | 标注域 | 标注草稿命题与任务快照标签 | proposition_id |
| 13 | `res_annotation_relation` | 标注域 | 标注草稿关系 | relation_id |
| 14 | `res_annotation_submission` | 标注域 | 标注提交快照与轮次历史 | submission_id |
| 15 | `res_prop_set_version` | 标注域 | 裁定定稿命题集版本（命题轮/关系轮） | prop_set_version_id |
| 16 | `res_proposition` | 标注域 | 裁定定稿命题与两级标签 | prop_id |
| 17 | `res_relation` | 标注域 | 裁定定稿关系与形式化表达 | rel_id |
| 18 | `res_relation_layout` | 标注域 | 论证图示坐标 | layout_id |
| 19 | `res_adjudication` | 裁定与成果 | 逐条裁定结论 | adjudication_id |
| 20 | `res_freeze_snapshot` | 裁定与成果 | 定稿快照 | freeze_id |
| 21 | `res_export_log` | 裁定与成果 | 导出留痕 | export_id |
| 22 | `res_quality_stat` | 裁定与成果 | 一致率与统计时点 | stat_id |
| 23 | `res_audit_log` | 裁定与成果 | 跨域操作留痕 | audit_id |
| 24 | `tch_class` | 班级与成员 | 班级 | class_id |
| 25 | `tch_class_member` | 班级与成员 | 班级成员 | class_id + student_id（联合主键） |
| 26 | `tch_sample` | 教学域 | 教学样例外壳 | sample_id |
| 27 | `tch_sample_version` | 教学域 | 样例固化版本 | sample_version_id |
| 28 | `tch_sample_item` | 教学域 | 样例条目 | item_id |
| 29 | `tch_exercise` | 教学域 | 练习发布记录 | exercise_id |
| 30 | `tch_exercise_target` | 教学域 | 发布对象与结果 | target_id |
| 31 | `tch_answer` | 教学域 | 学生作答 | answer_id |
| 32 | `tch_answer_item` | 教学域 | 作答条目 | answer_item_id |
| 33 | `tch_comparison` | 教学域 | 比对汇总 | comparison_id |
| 34 | `tch_comparison_item` | 教学域 | 逐条比对结论 | cmp_item_id |
| 35 | `tch_followup` | 教学域 | 跟进练习与薄弱点 | followup_id |
| 36 | `tch_report` | 教学域 | 学情报表快照 | report_id |
| 37 | `sys_user_credential` | 用户与权限 | 用户凭证与登录锁定 | user_id |
| 38 | `res_export_part` | 裁定与成果 | 批量导出分片 | part_id |
| 39 | `res_quality_report` | 裁定与成果 | 质量统计历史报表快照 | report_id |

### 1.2 域与 Owner

| 域 | Owner | 表 |
|---|---|---|
| 用户与权限 | D | `sys_user`、`sys_user_role`、`sys_login_log`、`sys_user_credential` |
| 任务与文书 | A | `res_task`、`res_label_config`、`res_document`、`res_assignment`、`res_guide` |
| 班级与成员 | A | `tch_class`、`tch_class_member`（属用户/班级域，供教学域只读引用） |
| 标注域 | B | `res_segment_version`、`res_segment`、`res_annotation_draft`、`res_annotation_proposition`、`res_annotation_relation`、`res_annotation_submission`、`res_prop_set_version`、`res_proposition`、`res_relation`、`res_relation_layout` |
| 裁定与成果 | C | `res_adjudication`、`res_freeze_snapshot`、`res_export_log`、`res_quality_stat`、`res_export_part`、`res_quality_report`、`res_audit_log` |
| 教学域 | D | `tch_sample`、`tch_sample_version`、`tch_sample_item`、`tch_exercise`、`tch_exercise_target`、`tch_answer`、`tch_answer_item`、`tch_comparison`、`tch_comparison_item`、`tch_followup`、`tch_report` |

域划分对齐 SRS 附录 B 表 72 与分工文档：A 负责需求与用例、总体设计、接口契约、任务/文书域以及用户与班级（`tch_class`、`tch_class_member`，REQ-ADM-005）；B 负责标注核心（第 5/6 章）；C 负责裁定与成果域（第 7.1—7.8 节，含比对引擎、定稿冻结、导出与统计后端）；D 负责认证凭证（`sys_user_credential`）、教学业务表（第 8 章）与测试部署。

## 2. 通用约定

沿用仓库既有 8 张表（A 的 M0/M1 已合入）的约定，与设计说明书 §3.2 字面不同处见 §7：

- **主键**：`BIGINT NOT NULL AUTO_INCREMENT`，业务标识（如 `user_id`、`doc_id`）即主键；不使用 CHAR(32) UUID。
- **字符集/排序**：建表 `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci`，脚本首行 `SET NAMES utf8mb4`。
- **时间**：`DATETIME(3)`，默认 `CURRENT_TIMESTAMP(3)`，更新列带 `ON UPDATE CURRENT_TIMESTAMP(3)`；时区为东八区。
- **状态码与枚举**：一律用 `VARCHAR` 大写代码 + `CHECK` 约束（如 `ACTIVE/DISABLED/LOCKED`），便于阅读与追溯；不用数字状态码。
- **与 SRS 附录 B 的映射**：SRS 表使用 TINYINT 数字状态（如 `tch_exercise.status` 0–3、`tch_answer.status` 0–3），本 schema 统一落为 VARCHAR 大写代码，逐项映射见 §4；契约、后端与前端一律使用大写代码。
- **字符区间**：`char_start`/`char_end` 以 `res_document.text_snapshot` 为基准，0 基、左闭右开；单位是 Java `char`（UTF-16 码元）。
- **外键**：不建跨 owner 外键（`SET FOREIGN_KEY_CHECKS = 0` 包裹建表）；引用完整性由服务层校验。
- **删除**：不物理删除业务数据，用 `status`/`revoked_at`/`left_at`/`is_published` 等表达生命周期。
- **只追加表**：`sys_login_log`、`res_audit_log`、`res_freeze_snapshot`、`res_quality_stat`、`res_export_part`、`res_quality_report`、`tch_report` 仅插入，无更新路径。
- **JSON 列**：只用于快照/汇总（`segments_json`、`snapshot_json`、`member_refs`、`metric_snapshot`、`prop_counts`、`rel_counts`、`payload`、`detail`），不作为查询条件。

## 3. 逐表字段

### 3.1 `sys_user`（用户）

所属域：用户与权限（Owner：D）；职责：用户与身份。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `user_id` | BIGINT | 是 | AUTO_INCREMENT | 用户ID |
| `login_name` | VARCHAR(64) | 是 | — | 登录名，全局唯一 |
| `display_name` | VARCHAR(100) | 是 | — | 显示名 |
| `user_type` | CHAR(1) | 是 | — | A管理员 N标注员 J裁定者 T教师 S学生 |
| `status` | VARCHAR(20) | 是 | `'ACTIVE'` | ACTIVE/DISABLED/LOCKED |
| `email` | VARCHAR(128) | 否 | — | 邮箱 |
| `phone` | VARCHAR(32) | 否 | — | 手机号 |
| `last_login_at` | DATETIME(3) | 否 | — | 最近登录时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (user_id)`
- `UNIQUE KEY uk_sys_user_login_name (login_name)`
- `KEY idx_sys_user_status (status)`
- `CONSTRAINT ck_sys_user_type CHECK (user_type IN ('A','N','J','T','S'))`
- `CONSTRAINT ck_sys_user_status CHECK (status IN ('ACTIVE','DISABLED','LOCKED'))`

### 3.2 `sys_user_role`（用户角色）

所属域：用户与权限（Owner：D）；职责：多角色授权。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `user_role_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `user_id` | BIGINT | 是 | — | 用户 user_id |
| `role_code` | VARCHAR(20) | 是 | — | ADMIN/ANNOTATOR/ADJUDICATOR/TEACHER/STUDENT |
| `granted_by` | BIGINT | 否 | — | 授予人 user_id |
| `granted_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 授予时间 |
| `revoked_at` | DATETIME(3) | 否 | — | 撤销时间，空表示有效 |
| `scope_note` | VARCHAR(500) | 否 | — | 授权范围说明 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (user_role_id)`
- `UNIQUE KEY uk_sys_user_role (user_id, role_code)`
- `KEY idx_sys_user_role_code (role_code)`
- `CONSTRAINT ck_sys_user_role_code CHECK (role_code IN ('ADMIN','ANNOTATOR','ADJUDICATOR','TEACHER','STUDENT'))`

### 3.3 `sys_login_log`（登录与失败留痕）

所属域：用户与权限（Owner：D）；职责：登录与失败留痕。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `login_log_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `user_id` | BIGINT | 否 | — | 用户ID，未知用户为空 |
| `login_name` | VARCHAR(64) | 否 | — | 登录名 |
| `ip` | VARCHAR(64) | 否 | — | 客户端IP |
| `user_agent` | VARCHAR(255) | 否 | — | 客户端标识 |
| `result` | VARCHAR(16) | 是 | — | SUCCESS/FAIL |
| `fail_reason` | VARCHAR(200) | 否 | — | 失败原因 |
| `logged_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 发生时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |

索引与约束：

- `PRIMARY KEY (login_log_id)`
- `KEY idx_sys_login_log_user (user_id, logged_at)`
- `KEY idx_sys_login_log_time (logged_at)`
- `CONSTRAINT ck_sys_login_result CHECK (result IN ('SUCCESS','FAIL'))`

### 3.4 `res_task`（任务）

所属域：任务与文书（Owner：A）；职责：任务与配置快照。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `task_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `task_no` | VARCHAR(32) | 否 | — | TASK-YYYYMMDD-nn，草稿为空 |
| `title` | VARCHAR(200) | 是 | — | 标题 |
| `cause` | VARCHAR(200) | 是 | — | 案由 |
| `description` | VARCHAR(2000) | 否 | — | 任务说明 |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT/ACTIVE/FROZEN/ARCHIVED |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本 |
| `label_snapshot` | JSON | 否 | — | 任务开始时冻结的标签快照 |
| `start_at` | DATETIME(3) | 否 | — | start_at |
| `end_at` | DATETIME(3) | 否 | — | end_at |
| `published_at` | DATETIME(3) | 否 | — | 发布时间 |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (task_id)`
- `UNIQUE KEY uk_res_task_no (task_no)`
- `KEY idx_res_task_status (status)`
- `KEY idx_res_task_created_at (created_at)`
- `CONSTRAINT ck_res_task_status CHECK (status IN ('DRAFT','ACTIVE','FROZEN','ARCHIVED'))`
- `CONSTRAINT ck_res_task_time CHECK (start_at IS NULL OR end_at IS NULL OR end_at > start_at)`

### 3.5 `res_label_config`（任务标签配置）

所属域：任务与文书（Owner：A）；职责：任务级标签树快照。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `label_config_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `task_id` | BIGINT | 是 | — | 任务 res_task.task_id |
| `code` | VARCHAR(20) | 是 | — | SF/GF/SM/GM/SM-C/GM-L/IS/... |
| `display_name` | VARCHAR(100) | 是 | — | 显示名 |
| `level` | TINYINT | 是 | — | 1 一级，2 二级 |
| `parent_code` | VARCHAR(20) | 否 | — | 二级标签的父级 code |
| `category` | VARCHAR(20) | 是 | — | PROPOSITION/NON_PROPOSITION |
| `sort_no` | INT | 是 | `0` | 排序号 |
| `active` | TINYINT(1) | 是 | `1` | 是否启用 |
| `frozen_at` | DATETIME(3) | 否 | — | 任务开始后标签快照冻结时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (label_config_id)`
- `UNIQUE KEY uk_res_label_config (task_id, code)`
- `KEY idx_res_label_config_parent (task_id, parent_code)`
- `CONSTRAINT ck_res_label_config_level CHECK (level IN (1, 2))`
- `CONSTRAINT ck_res_label_config_category CHECK (category IN ('PROPOSITION','NON_PROPOSITION'))`

### 3.6 `res_document`（文书）

所属域：任务与文书（Owner：A）；职责：文书与正文快照。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `doc_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `task_id` | BIGINT | 是 | — | 任务 res_task.task_id |
| `source_doc_id` | BIGINT | 否 | — | 校正副本指向的原 res_document.doc_id；原件为空 |
| `case_no` | VARCHAR(100) | 否 | — | 案号 |
| `cause` | VARCHAR(200) | 否 | — | 案由 |
| `court` | VARCHAR(200) | 否 | — | 法院 |
| `doc_version` | VARCHAR(50) | 否 | — | 文书版本号 |
| `text_fingerprint` | CHAR(64) | 否 | — | text_snapshot SHA-256，防篡改 |
| `source_format` | VARCHAR(10) | 是 | — | PDF/DOCX/TXT/PASTE |
| `raw_file_name` | VARCHAR(255) | 否 | — | 原始文件名 |
| `raw_file_path` | VARCHAR(500) | 否 | — | 原始文件存储路径 |
| `file_size` | BIGINT | 否 | — | 字节数 |
| `text_snapshot` | LONGTEXT | 否 | — | 解析后的全文，字符索引基准 |
| `extract_status` | VARCHAR(20) | 是 | `'PENDING'` | PENDING/PARSED/CONFIRMED/FAILED |
| `char_start` | INT | 否 | — | 候选/确认起止，0 基、左闭右开 |
| `char_end` | INT | 否 | — | 字符区间终点，左闭右开 |
| `extract_confidence` | DECIMAL(5,4) | 否 | — | 提取把握度 0-1 |
| `extract_message` | VARCHAR(500) | 否 | — | 失败原因或兜底提示 |
| `finalized_at` | DATETIME(3) | 否 | — | 提取确认时间 |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (doc_id)`
- `UNIQUE KEY uk_res_document_case (task_id, case_no, doc_version)`
- `KEY idx_res_document_task (task_id)`
- `KEY idx_res_document_extract (task_id, extract_status)`
- `KEY idx_res_document_source (source_doc_id)`
- `CONSTRAINT ck_res_document_source CHECK (source_format IN ('PDF','DOCX','TXT','PASTE'))`
- `CONSTRAINT ck_res_document_extract CHECK (extract_status IN ('PENDING','PARSED','CONFIRMED','FAILED'))`
- `CONSTRAINT ck_res_document_range CHECK (char_start IS NULL OR char_end IS NULL OR char_end > char_start)`

### 3.7 `res_assignment`（文书分配）

所属域：任务与文书（Owner：A）；职责：标注与裁定分配。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `assignment_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `task_id` | BIGINT | 是 | — | 任务 res_task.task_id |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `assignee_id` | BIGINT | 是 | — | 标注员或裁定者 user_id |
| `assignment_role` | VARCHAR(20) | 是 | — | ANNOTATOR/ADJUDICATOR |
| `status` | VARCHAR(20) | 是 | `'ACTIVE'` | ACTIVE/REVOKED |
| `assigned_by` | BIGINT | 否 | — | 分配人 user_id |
| `assigned_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 分配时间 |
| `revoked_at` | DATETIME(3) | 否 | — | 撤销时间，空表示有效 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (assignment_id)`
- `UNIQUE KEY uk_res_assignment (doc_id, assignee_id, assignment_role)`
- `UNIQUE KEY uk_res_assignment_adjudicator ((CASE WHEN assignment_role = 'ADJUDICATOR' THEN doc_id ELSE NULL END))`
- `KEY idx_res_assignment_task (task_id)`
- `KEY idx_res_assignment_doc (doc_id)`
- `KEY idx_res_assignment_assignee (assignee_id)`
- `CONSTRAINT ck_res_assignment_role CHECK (assignment_role IN ('ANNOTATOR','ADJUDICATOR'))`
- `CONSTRAINT ck_res_assignment_status CHECK (status IN ('ACTIVE','REVOKED'))`

### 3.8 `res_guide`（标注指南版本）

所属域：任务与文书（Owner：A）；职责：指南版本与文件标识。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `guide_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本号 |
| `file_name` | VARCHAR(255) | 否 | — | 文件名 |
| `file_path` | VARCHAR(500) | 否 | — | 存储路径 |
| `file_hash` | CHAR(64) | 否 | — | 指南文件 SHA-256 |
| `note` | VARCHAR(500) | 否 | — | 版本说明 |
| `published_at` | DATETIME(3) | 否 | — | 发布时间 |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (guide_id)`
- `UNIQUE KEY uk_res_guide_version (guide_version)`

### 3.9 `res_segment_version`（统一切分版本）

所属域：标注域（Owner：B）；职责：统一切分版本。个人切分草稿不落本表，由 `res_annotation_draft.segments_json` 承载；裁定定稿后的命题/关系落 `res_prop_set_version` 系列表。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `segment_version_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本号 |
| `version_no` | INT | 是 | `1` | 同一文书的统一切分版本序号 |
| `is_published` | TINYINT(1) | 是 | `0` | 是否已发布 |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT/PUBLISHED |
| `published_at` | DATETIME(3) | 否 | — | 发布时间 |
| `published_by` | BIGINT | 否 | — | 发布人 user_id |
| `consistency` | DECIMAL(5,2) | 否 | — | 统一切分一致率(%)，0-100 |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (segment_version_id)`
- `UNIQUE KEY uk_res_segment_version (doc_id, version_no)`
- `UNIQUE KEY uk_res_segment_published ((CASE WHEN is_published = 1 THEN doc_id ELSE NULL END))`
- `KEY idx_res_segment_version_doc (doc_id)`
- `CONSTRAINT ck_res_segment_published CHECK (is_published IN (0, 1))`
- `CONSTRAINT ck_res_segment_status CHECK (status IN ('DRAFT','PUBLISHED'))`
- `CONSTRAINT ck_res_segment_status_published CHECK ((is_published = 1 AND status = 'PUBLISHED') OR (is_published = 0 AND status = 'DRAFT'))`

### 3.10 `res_segment`（统一切分片段）

所属域：标注域（Owner：B）；职责：统一切分片段。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `segment_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `segment_version_id` | BIGINT | 是 | — | 切分版本 res_segment_version.segment_version_id |
| `seq_no` | INT | 是 | — | 序号，版本内从 1 递增 |
| `char_start` | INT | 是 | — | 字符区间起点，0 基、左闭右开 |
| `char_end` | INT | 是 | — | 字符区间终点，左闭右开 |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (segment_id)`
- `UNIQUE KEY uk_res_segment_seq (segment_version_id, seq_no)`
- `KEY idx_res_segment_range (segment_version_id, char_start, char_end)`
- `CONSTRAINT ck_res_segment_range CHECK (char_end > char_start)`

### 3.11 `res_annotation_draft`（标注工作草稿）

所属域：标注域（Owner：B）；职责：每名标注员每份文书一份工作草稿；`version` 是切分、命题、关系三个集合共享的 CAS 版本。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `draft_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `task_id` | BIGINT | 是 | — | 任务 res_task.task_id |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `assignment_id` | BIGINT | 是 | — | 分配 res_assignment.assignment_id |
| `annotator_id` | BIGINT | 是 | — | 标注员 sys_user.user_id |
| `uniform_text_version` | VARCHAR(64) | 否 | — | 统一切分版本标识；颗粒度统一前为空 |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本号 |
| `round_type` | VARCHAR(16) | 是 | — | PROPOSITION 命题轮 / RELATION 关系轮 |
| `draft_status` | VARCHAR(16) | 是 | `'DRAFT'` | DRAFT/SUBMITTED/FROZEN |
| `version` | INT | 是 | `0` | 三个集合共享的 CAS 版本 |
| `segments_json` | JSON | 是 | — | 有序 `[{id,charStart,charEnd}]`；相对原文快照，UTF-16 左闭右开 |
| `created_by` | BIGINT | 是 | — | 创建人 user_id |
| `updated_by` | BIGINT | 是 | — | 最后更新人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (draft_id)`
- `UNIQUE KEY uk_res_annotation_draft_doc_annotator (doc_id, annotator_id)`
- `KEY idx_res_annotation_draft_assignment (assignment_id)`
- `KEY idx_res_annotation_draft_task (task_id)`
- `CONSTRAINT ck_res_annotation_draft_round CHECK (round_type IN ('PROPOSITION','RELATION'))`
- `CONSTRAINT ck_res_annotation_draft_status CHECK (draft_status IN ('DRAFT','SUBMITTED','FROZEN'))`
- `CONSTRAINT ck_res_annotation_draft_version CHECK (version >= 0)`
- `CONSTRAINT ck_res_annotation_draft_segments CHECK (JSON_TYPE(segments_json) = 'ARRAY')`

### 3.12 `res_annotation_proposition`（标注草稿命题）

所属域：标注域（Owner：B）；职责：标注工作草稿中的命题与任务快照标签；`stable_id` 为 API 稳定 ID，移除后保留行且不再分配给其他命题。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `proposition_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `draft_id` | BIGINT | 是 | — | 草稿 res_annotation_draft.draft_id |
| `stable_id` | VARCHAR(64) | 是 | — | API id（ascii_bin），删除后不分配给其他命题 |
| `code` | VARCHAR(32) | 是 | — | 命题代码 |
| `segment_ref` | VARCHAR(64) | 是 | — | 所属切分片段 ID（ascii_bin） |
| `proposition_text` | TEXT | 是 | — | 命题原文文本 |
| `label_code` | VARCHAR(8) | 否 | — | 一级标签代码 |
| `sub_label_code` | VARCHAR(8) | 否 | — | 二级标签代码 |
| `revoked_at` | DATETIME(3) | 否 | — | 从当前草稿移除的时间 |
| `active_segment_ref` | VARCHAR(64) | 否 | 生成列 STORED | `CASE WHEN revoked_at IS NULL THEN segment_ref END`，用于有效命题唯一约束 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (proposition_id)`
- `UNIQUE KEY uk_res_ann_prop_stable (draft_id, stable_id)`
- `UNIQUE KEY uk_res_ann_prop_segment (draft_id, active_segment_ref)`

### 3.13 `res_annotation_relation`（标注草稿关系）

所属域：标注域（Owner：B）；职责：标注工作草稿中的嵌套有向关系及同一关系。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `relation_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `draft_id` | BIGINT | 是 | — | 草稿 res_annotation_draft.draft_id |
| `stable_id` | VARCHAR(64) | 是 | — | API id（ascii_bin），删除后不分配给其他关系 |
| `code` | VARCHAR(32) | 是 | — | 关系代码 |
| `relation_type` | CHAR(1) | 是 | — | S/A/J/M/I（ascii_bin） |
| `from_kind` | VARCHAR(16) | 否 | — | 起点类型 PROPOSITION/RELATION；I 为空 |
| `from_ref_id` | VARCHAR(64) | 否 | — | 起点稳定 ID（ascii_bin）；I 为空 |
| `to_kind` | VARCHAR(16) | 否 | — | 终点类型 PROPOSITION/RELATION；I 为空 |
| `to_ref_id` | VARCHAR(64) | 否 | — | 终点稳定 ID（ascii_bin）；I 为空 |
| `member_refs` | JSON | 否 | — | I 的成员数组，每项 `{kind,id}`；服务层检查成员唯一、引用有效及无环 |
| `revoked_at` | DATETIME(3) | 否 | — | 从当前草稿移除的时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (relation_id)`
- `UNIQUE KEY uk_res_ann_relation_stable (draft_id, stable_id)`
- `CONSTRAINT ck_res_ann_relation_shape CHECK`：S/A/J/M 必须有 from/to、无 member_refs 且不得自环；I 无 from/to，`member_refs` 为长度至少 2 的 JSON 数组 |

### 3.14 `res_annotation_submission`（标注提交快照与轮次历史）

所属域：标注域（Owner：B）；职责：一次提交对应一个不可变版本；撤回保留原记录。另有视图 `v_annotation_submission` 仅暴露当前有效提交（`current_round IS NOT NULL`）。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `submission_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `draft_id` | BIGINT | 是 | — | 草稿 res_annotation_draft.draft_id |
| `task_id` | BIGINT | 是 | — | 任务 res_task.task_id |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `annotator_id` | BIGINT | 是 | — | 标注员 sys_user.user_id |
| `round_type` | VARCHAR(16) | 是 | — | PROPOSITION 命题轮 / RELATION 关系轮 |
| `version` | INT | 是 | — | 提交时的草稿版本 |
| `uniform_text_version` | VARCHAR(64) | 是 | — | 统一切分版本标识 |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本号 |
| `snapshot_json` | JSON | 是 | — | 提交时的 textSnapshot、charStart、charEnd、segments、propositions、relations |
| `status` | VARCHAR(16) | 是 | `'SUBMITTED'` | SUBMITTED/WITHDRAWN/IN_REVIEW/ADJUDICATED/SUPERSEDED |
| `submitted_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 提交时间 |
| `withdrawn_at` | DATETIME(3) | 否 | — | 撤回时间 |
| `current_round` | VARCHAR(16) | 否 | 生成列 STORED | 当 status 为 SUBMITTED/IN_REVIEW/ADJUDICATED 时取 round_type，否则空 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (submission_id)`
- `UNIQUE KEY uk_res_ann_submission_version (draft_id, version)`
- `UNIQUE KEY uk_res_ann_submission_current (doc_id, annotator_id, current_round)`
- `KEY idx_res_ann_submission_queue (task_id, doc_id, round_type, status)`
- `CONSTRAINT ck_res_ann_submission_round CHECK (round_type IN ('PROPOSITION','RELATION'))`
- `CONSTRAINT ck_res_ann_submission_version CHECK (version >= 0)`
- `CONSTRAINT ck_res_ann_submission_status CHECK (status IN ('SUBMITTED','WITHDRAWN','IN_REVIEW','ADJUDICATED','SUPERSEDED'))`
- `CONSTRAINT ck_res_ann_submission_withdrawal CHECK ((status = 'WITHDRAWN') = (withdrawn_at IS NOT NULL))`
- `CONSTRAINT ck_res_ann_submission_snapshot CHECK`：`snapshot_json` 为对象且包含 `$.textSnapshot`、`$.charStart`、`$.charEnd`、`$.segments`、`$.propositions`、`$.relations` |

### 3.15 `res_prop_set_version`（裁定定稿命题集版本）

所属域：标注域（Owner：B）；职责：裁定冻结后的规范结果，命题轮/关系轮共用；每轮仅一个定稿版本。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `prop_set_version_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `round` | TINYINT | 是 | — | 1 命题轮 2 关系轮 |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本号 |
| `is_final` | TINYINT(1) | 是 | `0` | 是否定稿轮次 |
| `frozen_by` | BIGINT | 否 | — | 定稿人 user_id |
| `frozen_at` | DATETIME(3) | 否 | — | 定稿/固化时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (prop_set_version_id)`
- `UNIQUE KEY uk_doc_round_final (doc_id, round, (CASE WHEN is_final = 1 THEN 1 ELSE NULL END))`
- `KEY idx_res_psv_doc (doc_id, round)`
- `CONSTRAINT ck_res_psv_round CHECK (round IN (1, 2))`
- `CONSTRAINT ck_res_psv_final CHECK (is_final IN (0, 1))`

### 3.16 `res_proposition`（裁定的命题）

所属域：标注域（Owner：B）；职责：裁定定稿结果中的命题与两级标签。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `prop_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `prop_set_version_id` | BIGINT | 是 | — | 命题集版本 res_prop_set_version.prop_set_version_id |
| `segment_id` | BIGINT | 否 | — | 所属片段 res_segment.segment_id |
| `seq_no` | INT | 是 | — | 命题序号，轮内从 1 递增 |
| `char_start` | INT | 是 | — | 字符区间起点，0 基、左闭右开 |
| `char_end` | INT | 是 | — | 字符区间终点，左闭右开 |
| `label_l1` | VARCHAR(8) | 是 | — | SF/GF/SM/GM/IS/AS/SS/JG/JD/Non-O |
| `label_l2` | VARCHAR(8) | 否 | — | GM 取 GM-L/GM-I/GM-U/GM-M/GM-O；SM 取 SM-C，其余为空 |
| `text_digest` | VARCHAR(64) | 否 | — | 命题文本摘要 |
| `source_annotator_id` | BIGINT | 否 | — | 首次标注人 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (prop_id)`
- `UNIQUE KEY idx_version_seq (prop_set_version_id, seq_no)`
- `KEY idx_version_label (prop_set_version_id, label_l1, label_l2)`
- `KEY idx_res_prop_segment (segment_id)`
- `CONSTRAINT ck_res_prop_l1 CHECK (label_l1 IN ('SF','GF','SM','GM','IS','AS','SS','JG','JD','Non-O'))`
- `CONSTRAINT ck_res_prop_range CHECK (char_end > char_start)`

### 3.17 `res_relation`（裁定的关系）

所属域：标注域（Owner：B）；职责：裁定定稿结果中的关系与形式化表达。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `rel_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `prop_set_version_id` | BIGINT | 是 | — | 命题集版本 res_prop_set_version.prop_set_version_id |
| `rel_type` | VARCHAR(2) | 是 | — | S 支持 / A 反对 / J 组合 / M 匹配 / I 同一 |
| `from_ref` | VARCHAR(32) | 是 | — | 起点：单节点 3、集合 {1,2}、嵌套 J(4,5) |
| `to_ref` | VARCHAR(32) | 是 | — | 终点，语法同 from_ref |
| `formal_expr` | VARCHAR(64) | 是 | — | 规范化表达式：S(1,2)、M(J(4,5),2)、S({1,2},3) |
| `is_nested` | TINYINT(1) | 是 | `0` | 端点是否含嵌套表达式 |
| `direction_locked` | TINYINT(1) | 是 | `0` | S/A/J 有向，M/I 无向 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (rel_id)`
- `KEY idx_version_type (prop_set_version_id, rel_type)`
- `CONSTRAINT ck_res_relation_type CHECK (rel_type IN ('S','A','J','M','I'))`

### 3.18 `res_relation_layout`（论证图示坐标）

所属域：标注域（Owner：B）；职责：论证图示坐标。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `layout_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `prop_set_version_id` | BIGINT | 是 | — | 命题集版本 res_prop_set_version.prop_set_version_id |
| `node_key` | VARCHAR(64) | 是 | — | 命题序号或关系表达式 |
| `x` | DECIMAL(10,3) | 是 | `0` | 归一化横坐标 0-1000 |
| `y` | DECIMAL(10,3) | 是 | `0` | 归一化纵坐标 0-1000 |
| `updated_by` | BIGINT | 否 | — | 最后拖动/布局人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (layout_id)`
- `UNIQUE KEY uk_res_layout_node (prop_set_version_id, node_key)`

### 3.19 `res_adjudication`（逐条裁定结论）

所属域：裁定与成果（Owner：C）；职责：逐条裁定结论。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `adjudication_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `round` | TINYINT | 是 | — | 轮次：1 命题轮、2 关系轮 |
| `item_type` | VARCHAR(16) | 是 | — | PROPOSITION/RELATION |
| `item_key` | VARCHAR(64) | 是 | — | 命题序号或关系表达式 |
| `decision` | VARCHAR(16) | 是 | — | SELECT_VERSION/MERGE/CREATE_NEW/EXCLUDE |
| `source_ref` | VARCHAR(64) | 否 | — | 被采纳的提交或原命题引用 |
| `merged_text` | VARCHAR(500) | 否 | — | 合并后的命题文本 |
| `label_code` | VARCHAR(8) | 否 | — | 重标/新建的标签 |
| `relation_type` | VARCHAR(2) | 否 | — | 关系类型 |
| `subject_key` | VARCHAR(32) | 否 | — | MERGE 时的起点表达式 |
| `object_key` | VARCHAR(32) | 否 | — | MERGE 时的终点表达式 |
| `member_keys` | VARCHAR(500) | 否 | — | I 类关系成员键 JSON 数组（至少 2 个、唯一、规范排序） |
| `comment` | VARCHAR(500) | 否 | — | 裁定说明 |
| `decided_by` | BIGINT | 是 | — | 裁定人 user_id |
| `decided_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 裁定时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (adjudication_id)`
- `UNIQUE KEY idx_doc_round_item (doc_id, round, item_type, item_key)`
- `CONSTRAINT ck_res_adj_item_type CHECK (item_type IN ('PROPOSITION','RELATION'))`
- `CONSTRAINT ck_res_adj_decision CHECK (decision IN ('SELECT_VERSION','MERGE','CREATE_NEW','EXCLUDE'))`
- `CONSTRAINT ck_res_adj_round CHECK (round IN (1, 2))`

### 3.20 `res_freeze_snapshot`（定稿快照）

所属域：裁定与成果（Owner：C）；职责：定稿快照。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `freeze_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `prop_version_ref` | VARCHAR(64) | 是 | — | 形如 1:v12,2:v9，记录两轮最终版本 |
| `payload_hash` | CHAR(64) | 是 | — | 命题集+关系集规范化后的哈希 |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本号 |
| `payload` | LONGTEXT | 否 | — | 冻结快照 JSON（命题集+关系集+序号+标签） |
| `frozen_by` | BIGINT | 是 | — | 定稿人 user_id |
| `frozen_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 定稿/固化时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |

索引与约束：

- `PRIMARY KEY (freeze_id)`
- `UNIQUE KEY uk_res_freeze_doc (doc_id)`

### 3.21 `res_export_log`（导出留痕）

所属域：裁定与成果（Owner：C）；职责：导出留痕。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `export_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `scope` | VARCHAR(20) | 是 | — | DOCUMENT/TASK/STAT |
| `task_id` | BIGINT | 否 | — | 任务 res_task.task_id |
| `doc_id` | BIGINT | 否 | — | 文书 res_document.doc_id |
| `formats` | VARCHAR(64) | 是 | — | 导出格式列表，逗号分隔：JSON/XLSX/SVG/PNG/JPG/ZIP |
| `guide_version` | VARCHAR(32) | 否 | — | 指南版本号 |
| `file_name` | VARCHAR(255) | 否 | — | 导出文件名 |
| `file_path` | VARCHAR(500) | 否 | — | 导出文件存储路径 |
| `file_size` | BIGINT | 否 | — | 文件字节数 |
| `sha256` | CHAR(64) | 否 | — | 文件 SHA-256 |
| `status` | VARCHAR(20) | 是 | `'PENDING'` | PENDING/RUNNING/DONE/FAILED |
| `failure_reason` | VARCHAR(500) | 否 | — | 失败原因 |
| `requested_by` | BIGINT | 否 | — | 申请人 user_id |
| `exported_at` | DATETIME(3) | 否 | — | 完成导出时间 |
| `expires_at` | DATETIME(3) | 否 | — | 下载过期时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (export_id)`
- `KEY idx_res_export_task_time (task_id, exported_at)`
- `KEY idx_res_export_doc (doc_id)`
- `CONSTRAINT ck_res_export_status CHECK (status IN ('PENDING','RUNNING','DONE','FAILED'))`
- `CONSTRAINT ck_res_export_scope CHECK (scope IN ('DOCUMENT','TASK','STAT'))`

### 3.22 `res_quality_stat`（一致率与统计时点）

所属域：裁定与成果（Owner：C）；职责：一致率与统计时点。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `stat_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `task_id` | BIGINT | 是 | — | 任务 res_task.task_id |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `round` | TINYINT | 否 | — | 轮次：1 命题轮、2 关系轮；空表示不区分 |
| `ok_count` | INT | 是 | `0` | 命题一致条目数 |
| `total_count` | INT | 是 | `0` | 命题比对总条目数 |
| `rel_ok_count` | INT | 是 | `0` | 关系一致条目数 |
| `rel_total_count` | INT | 是 | `0` | 关系比对总条目数 |
| `sample_size` | INT | 是 | `0` | 参与比对样本数 |
| `stat_time` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 统计时点 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |

索引与约束：

- `PRIMARY KEY (stat_id)`
- `KEY idx_task_time (task_id, stat_time)`
- `KEY idx_res_qstat_doc (doc_id, stat_time)`

### 3.23 `res_audit_log`（跨域操作留痕）

所属域：裁定与成果（Owner：C）；职责：跨域操作留痕。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `audit_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `actor_id` | BIGINT | 否 | — | 操作人 user_id |
| `action` | VARCHAR(64) | 是 | — | 动作 |
| `target_type` | VARCHAR(32) | 是 | — | 操作对象类型 |
| `target_id` | VARCHAR(64) | 是 | — | 操作对象标识 |
| `detail` | JSON | 否 | — | 操作详情 JSON |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |

索引与约束：

- `PRIMARY KEY (audit_id)`
- `KEY idx_res_audit_target (target_type, target_id)`
- `KEY idx_res_audit_actor (actor_id, created_at)`

### 3.24 `tch_class`（班级）

所属域：用户/班级域（Owner：A）；职责：班级；教学域只读引用。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `class_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `class_name` | VARCHAR(100) | 是 | — | class_name |
| `teacher_id` | BIGINT | 是 | — | 负责教师 user_id |
| `term` | VARCHAR(32) | 否 | — | 学期，如 2026-2027-1 |
| `description` | VARCHAR(500) | 否 | — | 任务说明 |
| `status` | VARCHAR(20) | 是 | `'ACTIVE'` | ACTIVE/ARCHIVED |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (class_id)`
- `KEY idx_tch_class_teacher (teacher_id)`
- `KEY idx_tch_class_status (status)`
- `CONSTRAINT ck_tch_class_status CHECK (status IN ('ACTIVE','ARCHIVED'))`

### 3.25 `tch_class_member`（班级成员）

所属域：用户/班级域（Owner：A）；职责：班级成员；教学域只读引用。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `member_id` | BIGINT | 是 | AUTO_INCREMENT | 稳定返回标识（唯一，非主键） |
| `class_id` | BIGINT | 是 | — | 班级 tch_class.class_id |
| `student_id` | BIGINT | 是 | — | 学生 user_id |
| `joined_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 加入时间 |
| `left_at` | DATETIME(3) | 否 | — | 退出时间，空表示在班 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (class_id, student_id)`
- `UNIQUE KEY uk_tch_class_member_id (member_id)`
- `KEY idx_tch_class_member_student (student_id)`

### 3.26 `tch_sample`（教学样例外壳）

所属域：教学域（Owner：D）；职责：教学样例外壳。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `sample_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `title` | VARCHAR(200) | 否 | — | 样例标题 |
| `source_type` | VARCHAR(8) | 是 | — | F 复制 / A 自编 |
| `source_doc_id` | BIGINT | 否 | — | 来源文书 res_document.doc_id |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT/PENDING_SOLIDIFY/SOLIDIFIED/ARCHIVED |
| `latest_version_no` | INT | 是 | `0` | 最新版本序号 |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (sample_id)`
- `KEY idx_tch_sample_status (status)`
- `CONSTRAINT ck_tch_sample_source CHECK (source_type IN ('F','A'))`
- `CONSTRAINT ck_tch_sample_status CHECK (status IN ('DRAFT','PENDING_SOLIDIFY','SOLIDIFIED','ARCHIVED'))`

### 3.27 `tch_sample_version`（样例固化版本）

所属域：教学域（Owner：D）；职责：样例固化版本。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `sample_version_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `sample_id` | BIGINT | 是 | — | 样例 tch_sample.sample_id |
| `version_no` | INT | 是 | — | 样例版本序号 |
| `guide_version` | VARCHAR(32) | 否 | — | 指南版本号 |
| `text_snapshot` | LONGTEXT | 是 | — | 复制时的正文副本 |
| `frozen_by` | BIGINT | 否 | — | 定稿人 user_id |
| `frozen_at` | DATETIME(3) | 否 | — | 定稿/固化时间 |
| `ref_count` | INT | 是 | `0` | 被练习引用次数 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (sample_version_id)`
- `UNIQUE KEY uk_tch_sample_version (sample_id, version_no)`

### 3.28 `tch_sample_item`（样例条目）

所属域：教学域（Owner：D）；职责：样例条目。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `item_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `sample_version_id` | BIGINT | 是 | — | 样例版本 tch_sample_version.sample_version_id |
| `item_type` | CHAR(1) | 是 | — | P 命题 / R 关系 |
| `seq_no` | INT | 是 | — | 样例条目序号：命题（P）与关系（R）各自按 `item_type` 从 1 连续编号；关系 `from_seq`/`to_seq` 引用同版本命题的 `seq_no` |
| `char_start` | INT | 否 | — | 字符区间起点，0 基、左闭右开 |
| `char_end` | INT | 否 | — | 字符区间终点，左闭右开 |
| `label_l1` | VARCHAR(8) | 否 | — | 一级标签代码 |
| `label_l2` | VARCHAR(8) | 否 | — | 二级标签代码 |
| `rel_type` | VARCHAR(2) | 否 | — | 关系类型 S/A/J/M/I |
| `from_seq` | VARCHAR(32) | 否 | — | 关系起点：单序号 1、集合 {1,2} 或嵌套表达式 J(4,5) |
| `to_seq` | VARCHAR(32) | 否 | — | 关系终点，语法同 from_seq |
| `explanation` | TEXT | 否 | — | 教师解释说明 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (item_id)`
- `KEY idx_tch_sample_item (sample_version_id, seq_no)`
- `CONSTRAINT ck_tch_sample_item_type CHECK (item_type IN ('P','R'))`

### 3.29 `tch_exercise`（练习发布记录）

所属域：教学域（Owner：D）；职责：练习发布记录。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `exercise_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `sample_version_id` | BIGINT | 是 | — | 样例版本 tch_sample_version.sample_version_id |
| `title` | VARCHAR(128) | 是 | — | 练习标题 |
| `open_at` | DATETIME(3) | 是 | — | 开放时间 |
| `close_at` | DATETIME(3) | 是 | — | 截止时间，须晚于 open_at |
| `max_attempts` | TINYINT | 是 | `1` | 可重作次数上限，1 表示只允许一次 |
| `feedback_policy` | CHAR(2) | 是 | `'N1'` | 第1位 N不开放/S仅统计/F完整；第2位 1提交后/2截止后 |
| `published_by` | BIGINT | 否 | — | 发布人 user_id；草稿为空 |
| `published_at` | DATETIME(3) | 否 | — | 发布时间；为空表示尚未发布 |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT草稿(0)/PUBLISHED已发布(1)/WITHDRAWN已撤回(2)/CLOSED已结束(3) |
| `source_exercise_id` | BIGINT | 否 | — | 针对性练习的来源练习 exercise_id |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (exercise_id)`
- `KEY idx_tch_exercise_sample (sample_version_id)`
- `KEY idx_tch_exercise_source (source_exercise_id)`
- `CONSTRAINT ck_tch_exercise_policy CHECK (feedback_policy IN ('N1','N2','S1','S2','F1','F2'))`
- `CONSTRAINT ck_tch_exercise_status CHECK (status IN ('DRAFT','PUBLISHED','WITHDRAWN','CLOSED'))`
- `CONSTRAINT ck_tch_exercise_time CHECK (close_at > open_at)`
- `CONSTRAINT ck_tch_exercise_attempts CHECK (max_attempts >= 1)`

### 3.30 `tch_exercise_target`（发布对象与结果）

所属域：教学域（Owner：D）；职责：发布对象与结果。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `target_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `exercise_id` | BIGINT | 是 | — | 练习 tch_exercise.exercise_id |
| `target_type` | CHAR(1) | 是 | — | C 班级 / S 学生 |
| `class_id` | BIGINT | 否 | — | 班级 tch_class.class_id |
| `student_id` | BIGINT | 否 | — | 学生 user_id |
| `status` | VARCHAR(20) | 是 | `'PENDING'` | PENDING/SUBMITTED/CLOSED/FAILED |
| `fail_reason` | VARCHAR(200) | 否 | — | 失败原因 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (target_id)`
- `KEY idx_tch_target_exercise (exercise_id)`
- `KEY idx_tch_target_class (class_id)`
- `CONSTRAINT ck_tch_target_type CHECK (target_type IN ('C','S'))`
- `CONSTRAINT ck_tch_target_status CHECK (status IN ('PENDING','SUBMITTED','CLOSED','FAILED'))`

### 3.31 `tch_answer`（学生作答）

所属域：教学域（Owner：D）；职责：学生作答。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `answer_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `exercise_id` | BIGINT | 是 | — | 练习 tch_exercise.exercise_id |
| `student_id` | BIGINT | 是 | — | 学生 user_id |
| `attempt_no` | INT | 是 | `1` | 作答轮次，从 1 递增 |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT草稿(0)/SUBMITTED已提交(1)/TIMEOUT超时(2)/LOCKED已锁定(3) |
| `completeness` | DECIMAL(5,2) | 否 | — | 完整度(%)，0-100 |
| `submitted_at` | DATETIME(3) | 否 | — | 提交时间 |
| `view_count` | INT | 是 | `0` | 查看比对结果次数 |
| `last_viewed_at` | DATETIME(3) | 否 | — | 最近一次查看比对结果时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (answer_id)`
- `UNIQUE KEY uk_ex_stu_attempt (exercise_id, student_id, attempt_no)`
- `CONSTRAINT ck_tch_answer_status CHECK (status IN ('DRAFT','SUBMITTED','TIMEOUT','LOCKED'))`

### 3.32 `tch_answer_item`（作答条目）

所属域：教学域（Owner：D）；职责：作答条目。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `answer_item_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `answer_id` | BIGINT | 是 | — | 作答 tch_answer.answer_id |
| `item_type` | CHAR(1) | 是 | — | P 命题 / R 关系 |
| `seq_no` | INT | 是 | — | 学生自编序号：按 `item_type` 独立编号（P 与 R 各自从 1 连续），同一作答内同类型唯一；关系 `from_seq`/`to_seq` 引用本作答命题的 `seq_no` |
| `char_start` | INT | 否 | — | 字符区间起点，0 基、左闭右开 |
| `char_end` | INT | 否 | — | 字符区间终点，左闭右开 |
| `label_l1` | VARCHAR(8) | 否 | — | 一级标签代码 |
| `label_l2` | VARCHAR(8) | 否 | — | 二级标签代码 |
| `rel_type` | CHAR(1) | 否 | — | 关系类型 S/A/J/M/I |
| `from_seq` | VARCHAR(32) | 否 | — | 关系起点：单序号 1、集合 {1,2} 或嵌套表达式 J(4,5) |
| `to_seq` | VARCHAR(32) | 否 | — | 关系终点，语法同 from_seq |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (answer_item_id)`
- `UNIQUE KEY uk_tch_answer_item (answer_id, item_type, seq_no)`
- `CONSTRAINT ck_tch_answer_item_type CHECK (item_type IN ('P','R'))`

### 3.33 `tch_comparison`（比对汇总）

所属域：教学域（Owner：D）；职责：比对汇总。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `comparison_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `answer_id` | BIGINT | 是 | — | 作答 tch_answer.answer_id |
| `sample_version_id` | BIGINT | 否 | — | 样例版本 tch_sample_version.sample_version_id |
| `prop_counts` | JSON | 否 | — | {OK,MI,MU,LD,RD} |
| `rel_counts` | JSON | 否 | — | {RM,RX,RT,RR} |
| `computed_at` | DATETIME(3) | 否 | — | 比对计算时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (comparison_id)`
- `UNIQUE KEY uk_tch_comparison_answer (answer_id)`

### 3.34 `tch_comparison_item`（逐条比对结论）

所属域：教学域（Owner：D）；职责：逐条比对结论。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `cmp_item_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `comparison_id` | BIGINT | 是 | — | 比对 tch_comparison.comparison_id |
| `item_type` | CHAR(1) | 是 | — | P 命题 / R 关系 |
| `answer_ref` | VARCHAR(64) | 否 | — | 作答条目引用 |
| `key_ref` | VARCHAR(64) | 否 | — | 标准答案条目引用 |
| `conclusion` | VARCHAR(8) | 是 | — | OK/MI/MU/LD/RD/RM/RX/RT/RR |
| `explanation_ref` | VARCHAR(64) | 否 | — | 样例解释引用，空表示无解释 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (cmp_item_id)`
- `KEY idx_tch_cmp_item (comparison_id, item_type)`
- `CONSTRAINT ck_tch_cmp_type CHECK (item_type IN ('P','R'))`
- `CONSTRAINT ck_tch_cmp_conclusion CHECK (conclusion IN ('OK','MI','MU','LD','RD','RM','RX','RT','RR'))`

### 3.35 `tch_followup`（跟进练习与薄弱点）

所属域：教学域（Owner：D）；职责：跟进练习与薄弱点。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `followup_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `source_exercise_id` | BIGINT | 是 | — | 来源练习 tch_exercise.exercise_id |
| `new_exercise_id` | BIGINT | 是 | — | 由此派生的针对性练习 tch_exercise.exercise_id |
| `weak_point_type` | CHAR(1) | 是 | — | L 标签 / R 关系类型 |
| `weak_point_code` | VARCHAR(16) | 是 | — | 薄弱点代码，如 SM-C 或 M |
| `target_scope` | VARCHAR(256) | 否 | — | 目标对象摘要，便于列表显示 |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (followup_id)`
- `KEY idx_tch_followup_source (source_exercise_id)`
- `KEY idx_tch_followup_new (new_exercise_id)`
- `CONSTRAINT ck_tch_followup_weak_type CHECK (weak_point_type IN ('L','R'))`

### 3.36 `tch_report`（班级学情报表快照）

所属域：教学域（Owner：D）；职责：学情报表快照。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `report_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `class_id` | BIGINT | 是 | — | 班级 tch_class.class_id |
| `exercise_scope` | VARCHAR(200) | 否 | — | 统计范围说明 |
| `stat_time` | DATETIME(3) | 是 | — | 统计时点 |
| `metric_snapshot` | JSON | 否 | — | 冻结统计时点的口径与数值 |
| `generated_by` | BIGINT | 否 | — | 生成人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |

索引与约束：

- `PRIMARY KEY (report_id)`
- `KEY idx_tch_report_class (class_id, stat_time)`

### 3.37 `sys_user_credential`（用户凭证与登录锁定）

所属域：用户与权限（Owner：D）；职责：认证凭证与连续失败锁定，与 `sys_user` 1:1，不进入用户列表查询；对应 SRS REQ-ADM-0805/0806 与 UC-24。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `user_id` | BIGINT | 是 | — | 用户ID，对应 sys_user.user_id |
| `password_hash` | VARCHAR(255) | 是 | — | 口令不可逆哈希 |
| `hash_algorithm` | VARCHAR(20) | 是 | `'BCrypt'` | 哈希算法标识 |
| `failed_login_attempts` | INT | 是 | `0` | 连续登录失败次数 |
| `locked_until` | DATETIME(3) | 否 | — | 锁定截止时间，空表示未锁定 |
| `must_change_password` | TINYINT(1) | 是 | `0` | 是否要求首次登录改密 |
| `password_changed_at` | DATETIME(3) | 否 | — | 最近改密时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (user_id)`
- `CONSTRAINT ck_sys_user_credential_attempts CHECK (failed_login_attempts >= 0)`
- `CONSTRAINT ck_sys_user_credential_change CHECK (must_change_password IN (0,1))`

### 3.38 `res_export_part`（批量导出分片）

所属域：裁定与成果（Owner：C）；职责：批量 ZIP 超过 500MB 时按分片落盘，只追加。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `part_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `export_id` | BIGINT | 是 | — | 导出记录 res_export_log.export_id |
| `part_no` | INT | 是 | — | 分片序号，从 1 开始 |
| `file_name` | VARCHAR(255) | 是 | — | 分片文件名 |
| `file_path` | VARCHAR(500) | 是 | — | 分片存储路径 |
| `file_size` | BIGINT | 是 | `0` | 分片字节数 |
| `sha256` | CHAR(64) | 否 | — | 分片 SHA-256 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |

索引与约束：

- `PRIMARY KEY (part_id)`
- `UNIQUE KEY uk_res_export_part_no (export_id, part_no)`

### 3.39 `res_quality_report`（质量统计历史报表）

所属域：裁定与成果（Owner：C）；职责：每次 quality.stats 查询计算的时点快照，历史报表只读、不被后续数据覆盖。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `report_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `dimension` | VARCHAR(16) | 是 | — | DOC / TASK / ANNOTATOR |
| `task_id` | BIGINT | 否 | — | 任务筛选/taskId |
| `from_date` | DATE | 否 | — | 统计起始日期 |
| `to_date` | DATE | 否 | — | 统计截止日期 |
| `annotator_id` | BIGINT | 否 | — | 标注员筛选 |
| `stat_time` | DATETIME(3) | 是 | — | 统计时点 |
| `frozen_doc_count` | INT | 是 | `0` | 参与统计冻结文书数 |
| `completely_consistent_doc_count` | INT | 是 | `0` | 完全一致文书数 |
| `metric_snapshot` | LONGTEXT | 是 | — | QualityStatsVO 结果 JSON 快照 |
| `generated_by` | BIGINT | 是 | — | 触发查询的用户 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |

索引与约束：

- `PRIMARY KEY (report_id)`
- `KEY idx_res_qreport_scope (task_id, stat_time)`
- `KEY idx_res_qreport_generator (generated_by, stat_time)`
- `CONSTRAINT ck_res_qreport_dim CHECK (dimension IN ('DOC','TASK','ANNOTATOR'))`

## 4. 代码表

| 代码表 | 取值 | 约束 / 说明 |
|---|---|---|
| `user_type` | A 管理员、N 标注员、J 裁定者、T 教师、S 学生 | 与 `sys_user_role.role_code` 并存，登录后确定主身份 |
| `role_code` | ADMIN / ANNOTATOR / ADJUDICATOR / TEACHER / STUDENT | 一人可多角色；`sys_user_role` 唯一键 (user_id, role_code) |
| `sys_user.status` | ACTIVE / DISABLED / LOCKED | 停用不删除，历史数据保留 |
| `label_l1` | SF 个别事实判断、GF 一般事实判断、SM 实质理由、GM 形式理由、IS 争议焦点、AS 主张、SS 支持性陈述、JG 裁判结论、JD 裁判理由说明、Non-O 其他非论证单元 | 一个命题仅一个一级标签；IS/AS/SS/JG/JD/Non-O 不作为关系端点（SRS 附录 B 表 93 / 用例 BR-B06） |
| `label_l2` | GM-L 法律条文、GM-I 法律解释、GM-U 习惯与行业惯例、GM-M 道德与价值观念、GM-O 其他、SM-C 合同及合同解释 | GM 必选其一，SM 可选 SM-C，其余为空；**不建 CHECK**，由服务层 LabelValidator 按 label_l1 校验（设计说明书 §3.3.3 要求，指南升级可能新增二级代码） |
| `rel_type` | S 支持、A 反对、J 组合、M 匹配、I 同一 | 固定五类，关系轮不新增类型 |
| `round` | 1 命题轮、2 关系轮 | 顺序不可颠倒（INV-07） |
| `res_document.extract_status` | PENDING / PARSED / CONFIRMED / FAILED | 对应设计表的 0/1/2/3 |
| `res_annotation_draft.draft_status` | DRAFT / SUBMITTED / FROZEN | 工作草稿状态；FROZEN 后只读，提交快照另存 `res_annotation_submission` |
| `res_annotation_submission.status` | SUBMITTED / WITHDRAWN / IN_REVIEW / ADJUDICATED / SUPERSEDED | 有效提交由生成列 `current_round` 识别（SUBMITTED/IN_REVIEW/ADJUDICATED）；撤回保留快照 |
| `res_segment_version.status` | DRAFT / PUBLISHED | 统一切分版本状态；与 `is_published` 联动：`is_published=1` 时必须为 PUBLISHED，见 `ck_res_segment_status_published` |
| `res_adjudication.item_type` | PROPOSITION / RELATION | 与契约 `AdjudicationRequest.itemType` 一致 |
| `res_adjudication.decision` | SELECT_VERSION / MERGE / CREATE_NEW / EXCLUDE | 与契约 `AdjudicationDecisionItem.decision` 一致 |
| `res_export_log.scope` | DOCUMENT / TASK / STAT | 单文书 / 任务批量 / 统计报表，默认 DOCUMENT；导出格式集合 JSON/XLSX/SVG/PNG/JPG/ZIP |
| `res_export_log.status` | PENDING / RUNNING / DONE / FAILED | 异步导出状态机 |
| `res_quality_report.dimension` | DOC / TASK / ANNOTATOR | 质量统计维度（文书/任务/标注员） |
| `tch_sample.source_type` | F 复制、A 自编 | 复制自 `res_document` 或教师自编 |
| `tch_sample.status` | DRAFT / PENDING_SOLIDIFY / SOLIDIFIED / ARCHIVED | 对应设计表的 0/1/2/3 |
| `tch_sample_item.item_type` | P 命题、R 关系 | — |
| `tch_exercise.feedback_policy` | 第1位 N 不开放 / S 仅统计 / F 完整；第2位 1 提交后 / 2 截止后；组合 N1/N2/S1/S2/F1/F2，默认 N1 | 正交语义：N 不开放比对（1 提交后、2 截止后），S 仅显示统计结果，F 显示逐条差异与解释说明（SRS 附录 B 代码表 / REQ-TCH） |
| `tch_exercise.status` | DRAFT / PUBLISHED / WITHDRAWN / CLOSED | 对应 SRS 表 0 草稿/1 已发布/2 已撤回/3 已结束 |
| `tch_exercise_target.target_type` | C 班级、S 学生 | — |
| `tch_exercise_target.status` | PENDING / SUBMITTED / CLOSED / FAILED | 对应设计表的 0/1/2/3，失败必须写 `fail_reason` |
| `tch_answer.status` | DRAFT / SUBMITTED / TIMEOUT / LOCKED | 对应设计表的 0/1/2/3 |
| `tch_followup.weak_point_type` | L 标签 / R 关系类型 | 配合 `weak_point_code` 与 `new_exercise_id` 记录依据学情再练 |
| 命题结论码 | OK 一致、MI 漏标、MU 多标、LD 标签不一致、RD 范围不一致 | 五类互斥，按优先级判定 |
| 关系结论码 | RM 缺失、RX 多余、RT 类型不同、RR 方向相反 | S/A/J 才判定方向 |

## 5. 索引清单

| 表 | 索引 | 支撑的查询 |
|---|---|---|
| `sys_user` | `UNIQUE uk_sys_user_login_name` | 登录名唯一 |
| `sys_user` | `idx_sys_user_status` | 按状态筛选用户 |
| `sys_user_role` | `UNIQUE uk_sys_user_role` | 同一用户同一角色唯一 |
| `sys_user_role` | `idx_sys_user_role_code` | 按角色查用户 |
| `sys_login_log` | `idx_sys_login_log_user` | 按用户查登录历史 |
| `sys_login_log` | `idx_sys_login_log_time` | 按时间清理/审计登录流水 |
| `sys_user_credential` | `PRIMARY KEY (user_id)` | 与 sys_user 1:1 取凭证与锁定状态 |
| `res_task` | `UNIQUE uk_res_task_no` | 任务号唯一 |
| `res_task` | `idx_res_task_status` | 任务列表按状态筛选 |
| `res_task` | `idx_res_task_created_at` | 任务列表按时间排序 |
| `res_label_config` | `UNIQUE uk_res_label_config` | 任务标签 code 唯一 |
| `res_label_config` | `idx_res_label_config_parent` | 按父级取二级标签 |
| `res_document` | `UNIQUE uk_res_document_case` | 同一任务内案号+版本唯一 |
| `res_document` | `idx_res_document_task` | 任务下的文书列表 |
| `res_document` | `idx_res_document_extract` | 任务下的文书导入进度 |
| `res_document` | `idx_res_document_source` | 由校正副本反查原件文书 |
| `res_assignment` | `UNIQUE uk_res_assignment` | 同一文书同一人同一角色唯一 |
| `res_assignment` | `UNIQUE uk_res_assignment_adjudicator` | 每份文书仅一名裁定责任人 |
| `res_assignment` | `idx_res_assignment_task` | 任务分配列表 |
| `res_assignment` | `idx_res_assignment_doc` | 文书分配列表 |
| `res_assignment` | `idx_res_assignment_assignee` | 按人查分配 |
| `res_guide` | `UNIQUE uk_res_guide_version` | 指南版本唯一（启动校验） |
| `res_segment_version` | `UNIQUE uk_res_segment_version` | 同一文书的统一切分版本号唯一 |
| `res_segment_version` | `UNIQUE uk_res_segment_published` | 每份文书至多一个已发布切分版本 |
| `res_segment_version` | `idx_res_segment_version_doc` | 按文书取切分版本 |
| `res_segment` | `UNIQUE uk_res_segment_seq` | 版本内片段序号唯一 |
| `res_segment` | `idx_res_segment_range` | 按区间定位片段 |
| `res_annotation_draft` | `UNIQUE uk_res_annotation_draft_doc_annotator` | 每名标注员每份文书一份工作草稿；CAS 定位 |
| `res_annotation_draft` | `idx_res_annotation_draft_assignment` | 按分配取草稿 |
| `res_annotation_draft` | `idx_res_annotation_draft_task` | 按任务取草稿 |
| `res_annotation_proposition` | `UNIQUE uk_res_ann_prop_stable` | 草稿内稳定 ID 唯一（删除后不回收） |
| `res_annotation_proposition` | `UNIQUE uk_res_ann_prop_segment` | 同一草稿内有效命题的片段引用唯一 |
| `res_annotation_relation` | `UNIQUE uk_res_ann_relation_stable` | 草稿内稳定 ID 唯一（删除后不回收） |
| `res_annotation_submission` | `UNIQUE uk_res_ann_submission_version` | 同一草稿提交版本唯一，保留全部历史 |
| `res_annotation_submission` | `UNIQUE uk_res_ann_submission_current` | 同一 (doc, annotator, round) 至多一个有效提交 |
| `res_annotation_submission` | `idx_res_ann_submission_queue` | 待裁定队列按任务/文书/轮次/状态查询 |
| `res_prop_set_version` | `UNIQUE uk_doc_round_final` | 每轮至多一个定稿版本（INV-01） |
| `res_prop_set_version` | `idx_res_psv_doc` | 按文书取版本 |
| `res_proposition` | `UNIQUE idx_version_seq` | 按序号取全部命题（工作台一次加载） |
| `res_proposition` | `idx_version_label` | 按标签统计与筛选 |
| `res_proposition` | `idx_res_prop_segment` | 按片段取命题 |
| `res_relation` | `idx_version_type` | 关系矩阵与图示 |
| `res_relation_layout` | `UNIQUE uk_res_layout_node` | 版本内节点坐标唯一 |
| `res_adjudication` | `UNIQUE idx_doc_round_item` | 判定某条目是否已裁定（唯一，一条目一结论） |
| `res_freeze_snapshot` | `UNIQUE uk_res_freeze_doc` | 一份文书至多一次定稿（INV-02） |
| `res_export_log` | `idx_res_export_task_time` | 任务导出记录按时间倒序 |
| `res_export_log` | `idx_res_export_doc` | 文书导出记录 |
| `res_quality_stat` | `idx_task_time` | 统计报表按时间倒序 |
| `res_quality_stat` | `idx_res_qstat_doc` | 按文书查统计 |
| `res_export_part` | `UNIQUE uk_res_export_part_no` | 同一导出记录分片序号唯一 |
| `res_quality_report` | `idx_res_qreport_scope` | 历史报表按任务与统计时点查询 |
| `res_quality_report` | `idx_res_qreport_generator` | 按生成人查历史报表 |
| `res_audit_log` | `idx_res_audit_target` | 按对象查操作留痕 |
| `res_audit_log` | `idx_res_audit_actor` | 按操作人查留痕 |
| `tch_class` | `idx_tch_class_teacher` | 教师名下班级 |
| `tch_class` | `idx_tch_class_status` | 班级列表按状态筛选 |
| `tch_class_member` | `UNIQUE uk_tch_class_member_id` | 成员稳定返回标识 |
| `tch_class_member` | `idx_tch_class_member_student` | 学生所在班级 |
| `tch_sample` | `idx_tch_sample_status` | 样例按状态筛选 |
| `tch_sample_version` | `UNIQUE uk_tch_sample_version` | 样例版本号唯一 |
| `tch_sample_item` | `idx_tch_sample_item` | 按版本取样例条目（`sample_version_id, seq_no`） |
| `tch_exercise` | `idx_tch_exercise_sample` | 按样例版本取练习 |
| `tch_exercise` | `idx_tch_exercise_source` | 按来源练习取针对性练习 |
| `tch_exercise_target` | `idx_tch_target_exercise` | 练习发布对象 |
| `tch_exercise_target` | `idx_tch_target_class` | 按班级取发布对象 |
| `tch_answer` | `UNIQUE uk_ex_stu_attempt` | 同一学生同一练习轮次唯一（取最新作答） |
| `tch_answer_item` | `UNIQUE uk_tch_answer_item` | 同一作答内同类型条目序号唯一（`answer_id, item_type, seq_no`） |
| `tch_comparison` | `UNIQUE uk_tch_comparison_answer` | 一次作答一条比对汇总 |
| `tch_comparison_item` | `idx_tch_cmp_item` | 按比对取条目结论 |
| `tch_followup` | `idx_tch_followup_source` | 按来源练习取跟进记录 |
| `tch_followup` | `idx_tch_followup_new` | 按派生练习反查跟进记录 |
| `tch_report` | `idx_tch_report_class` | 班级报表按时间倒序 |

## 6. 数据不变式与落地方式

| 编号 | 不变式 | 落地方式（数据库 / 服务层） |
|---|---|---|
| INV-01 | 同一 (doc_id, round) 至多一个 is_final=1 的命题集版本 | 数据库：`res_prop_set_version` 函数唯一索引 `uk_doc_round_final` |
| INV-02 | 同一文书至多一条冻结快照 | 数据库：`res_freeze_snapshot` 唯一键 `uk_res_freeze_doc` |
| INV-03 | 命题区间落在所属片段内，片段不重叠 | 服务层：写入时区间校验 + 单测 |
| INV-04 | 片段覆盖全文且不遗漏 | 服务层：统一切分发布时覆盖校验 |
| INV-05 | 关系端点必须存在于同一命题集版本内 | 服务层：保存时校验 + 删除命题时提示引用数 |
| INV-06 | 关系不得自环/成环，同型重复关系拒绝 | 服务层：保存前图算法检测 |
| INV-07 | round=2 只能在 round=1 冻结后创建 | 服务层：`AdjudicationFlow` 前置校验 |
| INV-08 | 已定稿文书的写接口返回业务码 4002 | 服务层：拦截器统一断言 |
| INV-09 | `tch_answer.attempt_no` 单调递增且不超过 `max_attempts` | 数据库：唯一键 `uk_ex_stu_attempt`；服务层：提交时校验 |
| INV-10 | 统计与报表必须记录 stat_time，且只读 | 表结构强制（`res_quality_stat`、`tch_report`）；无更新接口 |
| INV-11 | 统一切分版本状态与发布标记一致：已发布即 PUBLISHED，未发布只能是 DRAFT；每份文书至多一个已发布版本 | 数据库：`ck_res_segment_status_published`、`uk_res_segment_published` |
| INV-12 | 用户凭证与用户 1:1，凭证不随用户列表泄漏 | 数据库：`sys_user_credential` PK=user_id；服务层：用户查询不联表返回 password_hash |
| INV-13 | 练习时间窗合法、可重作次数至少 1；发布/撤回仅改状态与 published_* | 数据库：`ck_tch_exercise_time`、`ck_tch_exercise_attempts`；服务层校验状态迁移（DRAFT→PUBLISHED→WITHDRAWN/CLOSED） |
| INV-14 | 每名标注员每份文书一份工作草稿，切分/命题/关系共享同一个 CAS 版本 | 数据库：`uk_res_annotation_draft_doc_annotator`；服务层：`advanceVersion` 原子递增，冲突返回 3003 |
| INV-15 | 一次提交对应一个不可变版本；同一 (doc, annotator, round) 至多一个有效提交，撤回保留历史 | 数据库：`uk_res_ann_submission_version`、`uk_res_ann_submission_current`、`ck_res_ann_submission_snapshot`；`v_annotation_submission` 只读有效提交 |
| INV-16 | 草稿命题/关系稳定 ID 在草稿内唯一且删除后不回收；有效命题的片段引用唯一 | 数据库：`uk_res_ann_prop_stable`、`uk_res_ann_prop_segment`、`uk_res_ann_relation_stable` |
| INV-17 | 关系形态合法：S/A/J/M 非自环有向或有端点，I 无端点且成员至少 2 个；成员唯一、引用有效、无环 | 数据库：`ck_res_ann_relation_shape`；服务层校验 |

## 7. 与设计说明书的口径同步说明

《项目设计说明书 v1.1》第 3 章曾写 CHAR(32) UUID 主键与 TINYINT 状态码；仓库既有表（A 的 M0/M1 已合入并被后端代码与契约依赖）是 BIGINT AUTO_INCREMENT 与 VARCHAR 大写代码。设计说明书 v1.2 已按本 schema 同步主键、状态代码、DATETIME(3)、表数（当时 34 张）、标签显示名、feedback_policy 正交语义、教学字段与 res_document.source_doc_id；本轮为合并 B 标注模型新增 4 张 `res_annotation_*` 表（另将 `res_segment_version` 收敛为统一切分、删除旧 `res_submission`，净增 3 张），仓库现为 39 张表（M4 缺口修复新增 `res_export_part`、`res_quality_report` 两张成果域表），设计说明书 V1.2 起已同步为 37 张表 + 1 视图与最终表名，V2.1 起已同步为 39 张表（含 `res_export_part`、`res_quality_report`；个人切分口径在 V1.3 补齐，当前文档版本 V2.2）。v1.1 与本 schema 的原始差异及处理记录如下（未逐列展开的扩展列仍以 schema 与本字典为准）：

| 项 | 设计说明书 v1.1（v1.2 已修正） | 本 schema / 仓库现状 | 处理 |
|---|---|---|---|
| 主键类型 | CHAR(32) UUID 去连字符 | BIGINT AUTO_INCREMENT（A 的 M0/M1 表已如此） | 沿用仓库约定；全部 39 张表统一 BIGINT（`tch_class_member` 主键为 (class_id, student_id)，`sys_user_credential` 为 user_id）；设计 v1.2 已同步，annotation 4 张新表同批并入 |
| 状态/枚举 | TINYINT 数字码（extract_status 0-3、submission.status 0-3 等） | VARCHAR 大写代码 + CHECK（res_task.status 等已是字符串） | 沿用仓库约定，映射见 §4 代码表；设计 v1.2 已同步为大写状态代码 |
| 指南版本长度 | VARCHAR(16) | `res_task.guide_version` 为 VARCHAR(32) | 新增表统一 VARCHAR(32)；设计 v1.2 已同步 |
| 字段命名 | `task_name`、`real_name`、`file_hash`、`cause` 等 | `res_task.title`、`sys_user.display_name`、`res_document.text_fingerprint`、`res_document.cause` | 保持已合入代码不动；设计 v1.2 已同步为 title/display_name/text_fingerprint/cause |
| label_l2 约束 | 不建 CHECK，由 LabelValidator 校验 | 同：仅 CHECK label_l1，label_l2 靠服务层 | 一致 |
| 重复导入索引 | 表 3-11 曾列 `uk_filehash(file_hash)` | 仓库列名 `text_fingerprint` 且未建唯一索引；跨任务复用同一文书不应被全局唯一拦截 | v1.2 改为 `uk_res_document_case` + `idx_res_document_source`；指纹重复由服务层按 (task_id, text_fingerprint) 判定 |
| idx_doc_round_item | 表 3-11 曾列普通索引 | 建为 UNIQUE KEY（一条目一条结论，裁定结论按条目 upsert） | 唯一化，避免重复裁定行；设计 v1.2 已改注为 UNIQUE |
| res_adjudication 扩展列 | 表 3-7 仅列到 decided_by/decided_at | 增补 merged_text、label_code、relation_type、subject_key、object_key、member_keys、comment，对应裁定 API 的 MERGE/CREATE_NEW 载荷与 I 关系成员键 | 设计 v1.2 已补行同步；M3 修复新增 member_keys（VARCHAR(500) NULL，存 I 关系成员键 JSON 数组） |
| res_freeze_snapshot 扩展列 | 表 3-4 未列 payload | 增补 payload（冻结快照 JSON） | 冻结内容必须可复现导出与统计 |
| res_export_log 扩展列 | 表 3-2 仅列 export_id、scope、formats、guide_version、file_name、exported_at | 增补 task_id/doc_id/file_path/file_size/sha256/status/failure_reason/requested_by/expires_at | 支撑异步导出与审计 |
| res_quality_stat 列 | 表 3-2 列 ok_count/total_count 等 | 按设计列实现，另加 rel_* 与 sample_size 以支撑关系一致率与样本下界提示 | 扩展 |
| res_export_part / res_quality_report | 设计 v2.0 未列两表 | M4 缺口修复新增：批量导出分片与质量统计历史报表快照（每次 stats 查询归档，支持按 reportId 导出与回读） | 新增两表，计入 39 张 |
| res_audit_log 列 | 表 3-2 列 audit_id、actor_id、action、target_type、target_id、detail | 同设计，另加 created_at/索引 | 一致 |
| tch_followup 列 | 表 3-2 仅列 followup_id、source_exercise_id、weak_point_code | 按 SRS 表 88 补齐 new_exercise_id、weak_point_type、weak_point_code VARCHAR(16)、target_scope、created_by | 支撑“依据学情再练”派生练习与薄弱点类型 |
| 教学表字段 | SRS 附录 B 表 85/87/88/91 | tch_exercise 补齐 title/published_by/published_at/source_exercise_id 与时间/次数约束；tch_answer 补 view_count/last_viewed_at；tch_answer_item 补 item_type 并把 item_seq 改名 seq_no；from_seq/to_seq 全部 VARCHAR(32) 支持集合/嵌套表达式 | 逐项对齐 SRS 与契约；设计 v1.2 已同步 tch_exercise/tch_answer/tch_answer_item/tch_followup 摘要 |
| 教学状态值 | SRS 为数字状态 0–3 | 沿用 VARCHAR 大写：tch_exercise 增加 WITHDRAWN（2）；tch_sample 保持 DRAFT/PENDING_SOLIDIFY/SOLIDIFIED/ARCHIVED | 映射见 §4，服务层按映射输出/接收 |
| feedback_policy | SRS 正交：第1位 N/S/F、第2位 1/2 | schema CHAR(2)，取值 N1/N2/S1/S2/F1/F2；默认 N1 | schema、字典与设计 v1.2 同步修正 |
| 教学 seq_no 规则 | SRS 表 85/87/88/91 与设计 v1.2 教学域约定 | 样例条目 `tch_sample_item.seq_no` 与作答条目 `tch_answer_item.seq_no` 均按 `item_type` 独立编号：命题（P）与关系（R）各自从 1 连续；`tch_answer_item` 唯一键为 `(answer_id, item_type, seq_no)`，允许同一作答内 P1 与 R1 共存；关系的 `from_seq`/`to_seq` 始终引用命题的 `seq_no` | schema、数据字典与前端生成序号一致，避免命题与关系序号互相挤占 |
| 标签显示名 | SRS 表 93 + 用例 BR-B06 | seed、TaskService、前端指南、本字典统一为：SF 个别事实判断 / GF 一般事实判断 / SM 实质理由 / SM-C 合同及合同解释 / GM 形式理由 / GM-L 法律条文 / GM-I 法律解释 / GM-U 习惯与行业惯例 / GM-M 道德与价值观念 / GM-O 其他 / IS 争议焦点 / AS 主张 / SS 支持性陈述 / JG 裁判结论 / JD 裁判理由说明 / Non-O 其他非论证单元 | seed、TaskService、前端指南、字典与设计 v1.2 统一，消除多套命名 |
| 班级与凭证归属 | SRS 表 72：tch_class/tch_class_member 属 SYS（REQ-ADM-005 班级归 A）；认证凭证属 D | tch_class/tch_class_member 归 A，联合主键保留 member_id UNIQUE；新增 sys_user_credential 归 D | 与分工文档和 SRS 一致 |
| 个人切分 | UC-07/BR-B01～B04 要求各标注员独立切分并可提交 | 个人切分草稿存 `res_annotation_draft.segments_json`（共享 CAS）；`res_segment_version` 仅保留统一切分；提交快照存 `res_annotation_submission` | 采用 B 草案的工作草稿 + 不可变提交快照模型，已合入 schema；设计 v1.2 仍写个人切分在 res_segment_version，V1.3 已改为存 res_annotation_draft.segments_json |
| 流水表/成果扩展 | 设计 v1.1 为 33 张 = 业务 31 + 流水 2 | `sys_login_log` 与 `res_audit_log` 作为流水表，均只追加；设计 v1.2 为 34 张（业务 32 + 流水 2），本轮新增 `res_annotation_draft`、`res_annotation_proposition`、`res_annotation_relation`、`res_annotation_submission` 并删除 `res_submission` 后为 37 张；M4 缺口修复新增 `res_export_part`（分片）与 `res_quality_report`（历史报表快照）后为 39 张 | 设计说明书 V1.2 起已写为 37 张表 + 1 视图；M4 新增两表已在设计口径中同步为 39 张 |

以下与设计说明书一致、无需改动：表前缀（sys_/res_/tch_）、无跨 owner 外键、不物理删除、CHAR 索引基准 `char_start/char_end` 0 基左闭右开、JSON 仅快照不查询、比例用 DECIMAL(5,2)、`res_freeze_snapshot` 一文书一条、`res_annotation_submission` 同轮可多次提交并保留全部历史（唯一键 `uk_res_ann_submission_version`），当前有效提交由唯一键 `uk_res_ann_submission_current` 与视图 `v_annotation_submission` 限定。
