# 数据字典

Owner：C（数据负责人·裁定成果域）

- 对应 DDL：`backend/src/main/resources/db/schema.sql`（schema v1，全库 33 张表：sys_ 3 张、res_ 17 张、tch_ 13 张）
- 设计依据：《项目设计说明书 v1.1》第 3 章（表 3-2 全清单、3.3 详表、3.4 不变式、3.5 索引）
- 维护规则：新增/修改表必须先改 `schema.sql` 并重建本文件对应小节；服务层校验与数据库约束的分工见 §6

## 1. 总览

### 1.1 表清单（33 张）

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
| 11 | `res_prop_set_version` | 标注域 | 命题集版本（命题轮/关系轮） | prop_set_version_id |
| 12 | `res_proposition` | 标注域 | 命题与两级标签 | prop_id |
| 13 | `res_relation` | 标注域 | 关系与形式化表达 | rel_id |
| 14 | `res_relation_layout` | 标注域 | 论证图示坐标 | layout_id |
| 15 | `res_submission` | 标注域 | 提交版本 | submission_id |
| 16 | `res_adjudication` | 裁定与成果 | 逐条裁定结论 | adjudication_id |
| 17 | `res_freeze_snapshot` | 裁定与成果 | 定稿快照 | freeze_id |
| 18 | `res_export_log` | 裁定与成果 | 导出留痕 | export_id |
| 19 | `res_quality_stat` | 裁定与成果 | 一致率与统计时点 | stat_id |
| 20 | `res_audit_log` | 裁定与成果 | 跨域操作留痕 | audit_id |
| 21 | `tch_class` | 教学域 | 班级 | class_id |
| 22 | `tch_class_member` | 教学域 | 班级成员 | member_id |
| 23 | `tch_sample` | 教学域 | 教学样例外壳 | sample_id |
| 24 | `tch_sample_version` | 教学域 | 样例固化版本 | sample_version_id |
| 25 | `tch_sample_item` | 教学域 | 样例条目 | item_id |
| 26 | `tch_exercise` | 教学域 | 练习发布记录 | exercise_id |
| 27 | `tch_exercise_target` | 教学域 | 发布对象与结果 | target_id |
| 28 | `tch_answer` | 教学域 | 学生作答 | answer_id |
| 29 | `tch_answer_item` | 教学域 | 作答条目 | answer_item_id |
| 30 | `tch_comparison` | 教学域 | 比对汇总 | comparison_id |
| 31 | `tch_comparison_item` | 教学域 | 逐条比对结论 | cmp_item_id |
| 32 | `tch_followup` | 教学域 | 跟进练习与薄弱点 | followup_id |
| 33 | `tch_report` | 教学域 | 学情报表快照 | report_id |

### 1.2 域与 Owner

| 域 | Owner | 表 |
|---|---|---|
| 用户与权限 | D | `sys_user`、`sys_user_role`、`sys_login_log` |
| 任务与文书 | A | `res_task`、`res_label_config`、`res_document`、`res_assignment`、`res_guide` |
| 标注域 | B | `res_segment_version`、`res_segment`、`res_prop_set_version`、`res_proposition`、`res_relation`、`res_relation_layout`、`res_submission` |
| 裁定与成果 | C | `res_adjudication`、`res_freeze_snapshot`、`res_export_log`、`res_quality_stat`、`res_audit_log` |
| 教学域 | D | `tch_class`、`tch_class_member`、`tch_sample`、`tch_sample_version`、`tch_sample_item`、`tch_exercise`、`tch_exercise_target`、`tch_answer`、`tch_answer_item`、`tch_comparison`、`tch_comparison_item`、`tch_followup`、`tch_report` |

域划分与《项目设计说明书 v1.1》14.2 分工一致：A 负责需求与用例、总体设计、接口契约与任务/文书域；B 负责标注核心（第 5/6 章）；C 负责裁定与成果域（第 7.1—7.8 节，含比对引擎、定稿冻结、导出与统计后端）；D 负责账号班级与教学域（第 8 章、测试与部署）。

## 2. 通用约定

沿用仓库既有 8 张表（A 的 M0/M1 已合入）的约定，与设计说明书 §3.2 字面不同处见 §7：

- **主键**：`BIGINT NOT NULL AUTO_INCREMENT`，业务标识（如 `user_id`、`doc_id`）即主键；不使用 CHAR(32) UUID。
- **字符集/排序**：建表 `ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci`，脚本首行 `SET NAMES utf8mb4`。
- **时间**：`DATETIME(3)`，默认 `CURRENT_TIMESTAMP(3)`，更新列带 `ON UPDATE CURRENT_TIMESTAMP(3)`；时区为东八区。
- **状态码与枚举**：一律用 `VARCHAR` 大写代码 + `CHECK` 约束（如 `ACTIVE/DISABLED/LOCKED`），便于阅读与追溯；不用数字状态码。
- **字符区间**：`char_start`/`char_end` 以 `res_document.text_snapshot` 为基准，0 基、左闭右开；单位是 Java `char`（UTF-16 码元）。
- **外键**：不建跨 owner 外键（`SET FOREIGN_KEY_CHECKS = 0` 包裹建表）；引用完整性由服务层校验。
- **删除**：不物理删除业务数据，用 `status`/`revoked_at`/`left_at`/`is_published` 等表达生命周期。
- **只追加表**：`sys_login_log`、`res_audit_log`、`res_freeze_snapshot`、`res_quality_stat`、`tch_report` 仅插入，无更新路径。
- **JSON 列**：只用于快照/汇总（`metric_snapshot`、`prop_counts`、`rel_counts`、`payload`、`detail`），不作为查询条件。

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
| `category` | VARCHAR(20) | 是 | — | PROPOSITION/NON_PROPOSITION/RELATION |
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
- `CONSTRAINT ck_res_label_config_category CHECK (category IN ('PROPOSITION','NON_PROPOSITION','RELATION'))`

### 3.6 `res_document`（文书）

所属域：任务与文书（Owner：A）；职责：文书与正文快照。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `doc_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `task_id` | BIGINT | 是 | — | 任务 res_task.task_id |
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

所属域：标注域（Owner：B）；职责：统一切分版本。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `segment_version_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `guide_version` | VARCHAR(32) | 是 | — | 指南版本号 |
| `version_no` | INT | 是 | `1` | 同一文书的切分版本序号 |
| `is_published` | TINYINT(1) | 是 | `0` | 是否已发布 |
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

### 3.10 `res_segment`（切分片段）

所属域：标注域（Owner：B）；职责：切分片段。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `segment_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `segment_version_id` | BIGINT | 是 | — | 切分版本 res_segment_version.segment_version_id |
| `seq_no` | INT | 是 | — | 序号，轮内/版本内从 1 递增 |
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

### 3.11 `res_prop_set_version`（命题集版本（命题轮/关系轮））

所属域：标注域（Owner：B）；职责：命题集版本（命题轮/关系轮）。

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

### 3.12 `res_proposition`（命题）

所属域：标注域（Owner：B）；职责：命题与两级标签。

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

### 3.13 `res_relation`（关系）

所属域：标注域（Owner：B）；职责：关系与形式化表达。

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

### 3.14 `res_relation_layout`（论证图示坐标）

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

### 3.15 `res_submission`（提交版本）

所属域：标注域（Owner：B）；职责：提交版本。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `submission_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `doc_id` | BIGINT | 是 | — | 文书 res_document.doc_id |
| `annotator_id` | BIGINT | 是 | — | 标注员 user_id |
| `round` | TINYINT | 是 | — | 1 命题轮 2 关系轮 |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT/SUBMITTED/WITHDRAWN/ADOPTED |
| `payload_ref` | BIGINT | 否 | — | prop_set_version_id 快照 |
| `submitted_at` | DATETIME(3) | 否 | — | 提交时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (submission_id)`
- `KEY idx_doc_anno_round_time (doc_id, annotator_id, round, submitted_at)`
- `CONSTRAINT ck_res_submission_round CHECK (round IN (1, 2))`
- `CONSTRAINT ck_res_submission_status CHECK (status IN ('DRAFT','SUBMITTED','WITHDRAWN','ADOPTED'))`

### 3.16 `res_adjudication`（逐条裁定结论）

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

### 3.17 `res_freeze_snapshot`（定稿快照）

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

### 3.18 `res_export_log`（导出留痕）

所属域：裁定与成果（Owner：C）；职责：导出留痕。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `export_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `scope` | VARCHAR(20) | 是 | — | DOCUMENT/TASK/STAT |
| `task_id` | BIGINT | 否 | — | 任务 res_task.task_id |
| `doc_id` | BIGINT | 否 | — | 文书 res_document.doc_id |
| `formats` | VARCHAR(64) | 是 | — | 导出格式列表，逗号分隔 |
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

### 3.19 `res_quality_stat`（一致率与统计时点）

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

### 3.20 `res_audit_log`（跨域操作留痕）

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

### 3.21 `tch_class`（班级）

所属域：教学域（Owner：D）；职责：班级。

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

### 3.22 `tch_class_member`（班级成员）

所属域：教学域（Owner：D）；职责：班级成员。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `member_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `class_id` | BIGINT | 是 | — | 班级 tch_class.class_id |
| `student_id` | BIGINT | 是 | — | 学生 user_id |
| `joined_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 加入时间 |
| `left_at` | DATETIME(3) | 否 | — | 退出时间，空表示在班 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (member_id)`
- `UNIQUE KEY uk_tch_class_member (class_id, student_id)`
- `KEY idx_tch_class_member_student (student_id)`

### 3.23 `tch_sample`（教学样例外壳）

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

### 3.24 `tch_sample_version`（样例固化版本）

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

### 3.25 `tch_sample_item`（样例条目）

所属域：教学域（Owner：D）；职责：样例条目。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `item_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `sample_version_id` | BIGINT | 是 | — | 样例版本 tch_sample_version.sample_version_id |
| `item_type` | CHAR(1) | 是 | — | P 命题 / R 关系 |
| `seq_no` | INT | 是 | — | 样例条目序号 |
| `char_start` | INT | 否 | — | 字符区间起点，0 基、左闭右开 |
| `char_end` | INT | 否 | — | 字符区间终点，左闭右开 |
| `label_l1` | VARCHAR(8) | 否 | — | 一级标签代码 |
| `label_l2` | VARCHAR(8) | 否 | — | 二级标签代码 |
| `rel_type` | VARCHAR(2) | 否 | — | 关系类型 S/A/J/M/I |
| `from_seq` | INT | 否 | — | 关系起点序号 |
| `to_seq` | INT | 否 | — | 关系终点序号 |
| `explanation` | TEXT | 否 | — | 教师解释说明 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (item_id)`
- `KEY idx_tch_sample_item (sample_version_id, seq_no)`
- `CONSTRAINT ck_tch_sample_item_type CHECK (item_type IN ('P','R'))`

### 3.26 `tch_exercise`（练习发布记录）

所属域：教学域（Owner：D）；职责：练习发布记录。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `exercise_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `sample_version_id` | BIGINT | 是 | — | 样例版本 tch_sample_version.sample_version_id |
| `open_at` | DATETIME(3) | 否 | — | 开放时间 |
| `close_at` | DATETIME(3) | 否 | — | 截止时间 |
| `max_attempts` | INT | 是 | `1` | 最大作答轮次 |
| `feedback_policy` | VARCHAR(8) | 是 | `'N1'` | N1/N2/S1/S2/F1/F2 |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT/PUBLISHED/CLOSED/ARCHIVED |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (exercise_id)`
- `KEY idx_tch_exercise_sample (sample_version_id)`
- `CONSTRAINT ck_tch_exercise_policy CHECK (feedback_policy IN ('N1','N2','S1','S2','F1','F2'))`
- `CONSTRAINT ck_tch_exercise_status CHECK (status IN ('DRAFT','PUBLISHED','CLOSED','ARCHIVED'))`

### 3.27 `tch_exercise_target`（发布对象与结果）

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

### 3.28 `tch_answer`（学生作答）

所属域：教学域（Owner：D）；职责：学生作答。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `answer_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `exercise_id` | BIGINT | 是 | — | 练习 tch_exercise.exercise_id |
| `student_id` | BIGINT | 是 | — | 学生 user_id |
| `attempt_no` | INT | 是 | `1` | 作答轮次，从 1 递增 |
| `status` | VARCHAR(20) | 是 | `'DRAFT'` | DRAFT/SUBMITTED/TIMEOUT/LOCKED |
| `completeness` | DECIMAL(5,2) | 否 | — | 完整度(%)，0-100 |
| `submitted_at` | DATETIME(3) | 否 | — | 提交时间 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (answer_id)`
- `UNIQUE KEY uk_ex_stu_attempt (exercise_id, student_id, attempt_no)`
- `CONSTRAINT ck_tch_answer_status CHECK (status IN ('DRAFT','SUBMITTED','TIMEOUT','LOCKED'))`

### 3.29 `tch_answer_item`（作答条目）

所属域：教学域（Owner：D）；职责：作答条目。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `answer_item_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `answer_id` | BIGINT | 是 | — | 作答 tch_answer.answer_id |
| `item_seq` | INT | 是 | — | 作答条目序号 |
| `char_start` | INT | 否 | — | 字符区间起点，0 基、左闭右开 |
| `char_end` | INT | 否 | — | 字符区间终点，左闭右开 |
| `label_l1` | VARCHAR(8) | 否 | — | 一级标签代码 |
| `label_l2` | VARCHAR(8) | 否 | — | 二级标签代码 |
| `rel_type` | VARCHAR(2) | 否 | — | 关系类型 S/A/J/M/I |
| `from_seq` | INT | 否 | — | 关系起点序号 |
| `to_seq` | INT | 否 | — | 关系终点序号 |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (answer_item_id)`
- `KEY idx_tch_answer_item (answer_id, item_seq)`

### 3.30 `tch_comparison`（比对汇总）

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

### 3.31 `tch_comparison_item`（逐条比对结论）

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

### 3.32 `tch_followup`（跟进练习与薄弱点）

所属域：教学域（Owner：D）；职责：跟进练习与薄弱点。

| 字段 | 类型 | 非空 | 默认 | 说明 |
|---|---|---|---|---|
| `followup_id` | BIGINT | 是 | AUTO_INCREMENT | 主键 |
| `source_exercise_id` | BIGINT | 是 | — | 来源练习 tch_exercise.exercise_id |
| `weak_point_code` | VARCHAR(32) | 是 | — | 薄弱点标签/关系类型代码 |
| `target_class_id` | BIGINT | 否 | — | 目标班级 tch_class.class_id |
| `target_student_id` | BIGINT | 否 | — | 目标学生 user_id |
| `status` | VARCHAR(20) | 是 | `'OPEN'` | OPEN/CLOSED |
| `created_by` | BIGINT | 否 | — | 创建人 user_id |
| `created_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 创建时间，插入时自动写入 |
| `updated_at` | DATETIME(3) | 是 | `CURRENT_TIMESTAMP(3)` | 更新时间，行更新时自动刷新 |

索引与约束：

- `PRIMARY KEY (followup_id)`
- `KEY idx_tch_followup_source (source_exercise_id)`
- `CONSTRAINT ck_tch_followup_status CHECK (status IN ('OPEN','CLOSED'))`

### 3.33 `tch_report`（班级学情报表快照）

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

## 4. 代码表

| 代码表 | 取值 | 约束 / 说明 |
|---|---|---|
| `user_type` | A 管理员、N 标注员、J 裁定者、T 教师、S 学生 | 与 `sys_user_role.role_code` 并存，登录后确定主身份 |
| `role_code` | ADMIN / ANNOTATOR / ADJUDICATOR / TEACHER / STUDENT | 一人可多角色；`sys_user_role` 唯一键 (user_id, role_code) |
| `sys_user.status` | ACTIVE / DISABLED / LOCKED | 停用不删除，历史数据保留 |
| `label_l1` | SF 事实命题、GF 规范命题、SM 规范—事实混合、GM 一般规范、IS 背景信息、AS 假设、SS 来源说明、JG 价值判断、JD 司法认知、Non-O 其他 | 一个命题仅一个一级标签；IS/AS/SS/JG/JD/Non-O 不作为关系端点 |
| `label_l2` | GM-L 法律条文、GM-I 制度目的、GM-U 通常做法、GM-M 主流学说、GM-O 其他、SM-C 合同及合同解释 | GM 必选其一，SM 可选 SM-C，其余为空；**不建 CHECK**，由服务层 LabelValidator 按 label_l1 校验（设计说明书 §3.3.3 要求，指南升级可能新增二级代码） |
| `rel_type` | S 支持、A 反对、J 组合、M 匹配、I 同一 | 固定五类，关系轮不新增类型 |
| `round` | 1 命题轮、2 关系轮 | 顺序不可颠倒（INV-07） |
| `res_document.extract_status` | PENDING / PARSED / CONFIRMED / FAILED | 对应设计表的 0/1/2/3 |
| `res_submission.status` | DRAFT / SUBMITTED / WITHDRAWN / ADOPTED | 对应设计表的 0 草稿/1 已提交/2 已撤回/3 被采纳 |
| `res_adjudication.item_type` | PROPOSITION / RELATION | 与契约 `AdjudicationRequest.itemType` 一致 |
| `res_adjudication.decision` | SELECT_VERSION / MERGE / CREATE_NEW / EXCLUDE | 与契约 `AdjudicationDecisionItem.decision` 一致 |
| `res_export_log.scope` | DOCUMENT / TASK / STAT | 单文书 / 任务批量 / 统计报表 |
| `res_export_log.status` | PENDING / RUNNING / DONE / FAILED | 异步导出状态机 |
| `tch_sample.source_type` | F 复制、A 自编 | 复制自 `res_document` 或教师自编 |
| `tch_sample.status` | DRAFT / PENDING_SOLIDIFY / SOLIDIFIED / ARCHIVED | 对应设计表的 0/1/2/3 |
| `tch_sample_item.item_type` | P 命题、R 关系 | — |
| `tch_exercise.feedback_policy` | N1 不反馈、N2 截止后反馈、S1 提交后立即反馈、S2 提交后次日反馈、F1 仅教师可见、F2 仅统计 | 决定学生端可见范围 |
| `tch_exercise.status` | DRAFT / PUBLISHED / CLOSED / ARCHIVED | — |
| `tch_exercise_target.target_type` | C 班级、S 学生 | — |
| `tch_exercise_target.status` | PENDING / SUBMITTED / CLOSED / FAILED | 对应设计表的 0/1/2/3，失败必须写 `fail_reason` |
| `tch_answer.status` | DRAFT / SUBMITTED / TIMEOUT / LOCKED | 对应设计表的 0/1/2/3 |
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
| `res_task` | `UNIQUE uk_res_task_no` | 任务号唯一 |
| `res_task` | `idx_res_task_status` | 任务列表按状态筛选 |
| `res_task` | `idx_res_task_created_at` | 任务列表按时间排序 |
| `res_label_config` | `UNIQUE uk_res_label_config` | 任务标签 code 唯一 |
| `res_label_config` | `idx_res_label_config_parent` | 按父级取二级标签 |
| `res_document` | `UNIQUE uk_res_document_case` | 同一任务内案号+版本唯一 |
| `res_document` | `idx_res_document_task` | 任务下的文书列表 |
| `res_document` | `idx_res_document_extract` | 任务下的文书导入进度 |
| `res_assignment` | `UNIQUE uk_res_assignment` | 同一文书同一人同一角色唯一 |
| `res_assignment` | `UNIQUE uk_res_assignment_adjudicator` | 每份文书仅一名裁定责任人 |
| `res_assignment` | `idx_res_assignment_task` | 任务分配列表 |
| `res_assignment` | `idx_res_assignment_doc` | 文书分配列表 |
| `res_assignment` | `idx_res_assignment_assignee` | 按人查分配 |
| `res_guide` | `UNIQUE uk_res_guide_version` | 指南版本唯一（启动校验） |
| `res_segment_version` | `UNIQUE uk_res_segment_version` | 文书内切分版本号唯一 |
| `res_segment_version` | `UNIQUE uk_res_segment_published` | 每份文书至多一个已发布切分版本 |
| `res_segment_version` | `idx_res_segment_version_doc` | 按文书取切分版本 |
| `res_segment` | `UNIQUE uk_res_segment_seq` | 版本内片段序号唯一 |
| `res_segment` | `idx_res_segment_range` | 按区间定位片段 |
| `res_prop_set_version` | `UNIQUE uk_doc_round_final` | 每轮至多一个定稿版本（INV-01） |
| `res_prop_set_version` | `idx_res_psv_doc` | 按文书取版本 |
| `res_proposition` | `UNIQUE idx_version_seq` | 按序号取全部命题（工作台一次加载） |
| `res_proposition` | `idx_version_label` | 按标签统计与筛选 |
| `res_proposition` | `idx_res_prop_segment` | 按片段取命题 |
| `res_relation` | `idx_version_type` | 关系矩阵与图示 |
| `res_relation_layout` | `UNIQUE uk_res_layout_node` | 版本内节点坐标唯一 |
| `res_submission` | `idx_doc_anno_round_time` | 提交历史与最新版本查询（不唯一，同轮可多次提交） |
| `res_adjudication` | `UNIQUE idx_doc_round_item` | 判定某条目是否已裁定（唯一，一条目一结论） |
| `res_freeze_snapshot` | `UNIQUE uk_res_freeze_doc` | 一份文书至多一次定稿（INV-02） |
| `res_export_log` | `idx_res_export_task_time` | 任务导出记录按时间倒序 |
| `res_export_log` | `idx_res_export_doc` | 文书导出记录 |
| `res_quality_stat` | `idx_task_time` | 统计报表按时间倒序 |
| `res_quality_stat` | `idx_res_qstat_doc` | 按文书查统计 |
| `res_audit_log` | `idx_res_audit_target` | 按对象查操作留痕 |
| `res_audit_log` | `idx_res_audit_actor` | 按操作人查留痕 |
| `tch_class` | `idx_tch_class_teacher` | 教师名下班级 |
| `tch_class` | `idx_tch_class_status` | 班级列表按状态筛选 |
| `tch_class_member` | `UNIQUE uk_tch_class_member` | 班级成员唯一 |
| `tch_class_member` | `idx_tch_class_member_student` | 学生所在班级 |
| `tch_sample` | `idx_tch_sample_status` | 样例按状态筛选 |
| `tch_sample_version` | `UNIQUE uk_tch_sample_version` | 样例版本号唯一 |
| `tch_sample_item` | `idx_tch_sample_item` | 按版本取样例条目 |
| `tch_exercise` | `idx_tch_exercise_sample` | 按样例版本取练习 |
| `tch_exercise_target` | `idx_tch_target_exercise` | 练习发布对象 |
| `tch_exercise_target` | `idx_tch_target_class` | 按班级取发布对象 |
| `tch_answer` | `UNIQUE uk_ex_stu_attempt` | 同一学生同一练习轮次唯一（取最新作答） |
| `tch_answer_item` | `idx_tch_answer_item` | 按作答取条目 |
| `tch_comparison` | `UNIQUE uk_tch_comparison_answer` | 一次作答一条比对汇总 |
| `tch_comparison_item` | `idx_tch_cmp_item` | 按比对取条目结论 |
| `tch_followup` | `idx_tch_followup_source` | 按来源练习取跟进记录 |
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

## 7. 与设计说明书 v1.1 的差异说明

《项目设计说明书 v1.1》第 3 章 §3.2 写的是 CHAR(32) UUID 主键与 TINYINT 状态码；仓库既有 8 张表（A 的 M0/M1 已合入并被后端代码与契约依赖）是 BIGINT AUTO_INCREMENT 与 VARCHAR 大写代码。为避免破坏已合入代码，本 schema 统一沿用仓库既有约定，待 A 在下一版设计说明书中同步口径。逐项差异如下：

| 项 | 设计说明书 v1.1 | 本 schema / 仓库现状 | 处理 |
|---|---|---|---|
| 主键类型 | CHAR(32) UUID 去连字符 | BIGINT AUTO_INCREMENT（A 的 8 张表已如此） | 沿用仓库约定；全部 33 张表统一 BIGINT |
| 状态/枚举 | TINYINT 数字码（extract_status 0-3、submission.status 0-3 等） | VARCHAR 大写代码 + CHECK（res_task.status 等已是字符串） | 沿用仓库约定，映射见 §4 代码表 |
| 指南版本长度 | VARCHAR(16) | `res_task.guide_version` 为 VARCHAR(32) | 新增表统一 VARCHAR(32) |
| 字段命名 | `task_name`、`real_name`、`file_hash`、`cause` 等 | `res_task.title`、`sys_user.display_name`、`res_document.text_fingerprint`、`res_document.cause` | 保持已合入代码不动 |
| label_l2 约束 | 不建 CHECK，由 LabelValidator 校验 | 同：仅 CHECK label_l1，label_l2 靠服务层 | 一致 |
| 重复导入索引 | 表 3-11 列 `uk_filehash(file_hash)` | 仓库列名 `text_fingerprint` 且未建唯一索引；跨任务复用同一文书不应被全局唯一拦截 | 暂未落地该索引；由服务层按 (task_id, text_fingerprint) 判定，待 A 确认是否需要补索引 |
| idx_doc_round_item | 表 3-11 列普通索引 | 建为 UNIQUE KEY（一条目一条结论，裁定结论按条目 upsert） | 唯一化，避免重复裁定行 |
| res_adjudication 扩展列 | 表 3-7 仅列到 decided_by/decided_at | 增补 merged_text、label_code、relation_type、subject_key、object_key、comment，对应裁定 API 的 MERGE/CREATE_NEW 载荷 | 扩展，不影响主流程 |
| res_freeze_snapshot 扩展列 | 表 3-4 未列 payload | 增补 payload（冻结快照 JSON） | 冻结内容必须可复现导出与统计 |
| res_export_log 扩展列 | 表 3-2 仅列 export_id、scope、formats、guide_version、file_name、exported_at | 增补 task_id/doc_id/file_path/file_size/sha256/status/failure_reason/requested_by/expires_at | 支撑异步导出与审计 |
| res_quality_stat 列 | 表 3-2 列 ok_count/total_count 等 | 按设计列实现，另加 rel_* 与 sample_size 以支撑关系一致率与样本下界提示 | 扩展 |
| res_audit_log 列 | 表 3-2 列 audit_id、actor_id、action、target_type、target_id、detail | 同设计，另加 created_at/索引 | 一致 |
| tch_followup 列 | 表 3-2 仅列 followup_id、source_exercise_id、weak_point_code | 增补 target_class_id/target_student_id/status/created_by | 支撑跟进发布对象与关闭状态 |
| 流水表 | 设计 33 张 = 业务 31 + 流水 2 | `sys_login_log` 与 `res_audit_log` 作为流水表，均只追加 | 一致 |

以下与设计说明书一致、无需改动：表前缀（sys_/res_/tch_）、无跨 owner 外键、不物理删除、CHAR 索引基准 `char_start/char_end` 0 基左闭右开、JSON 仅快照不查询、比例用 DECIMAL(5,2)、`res_freeze_snapshot` 一文书一条、`res_submission` 同轮可多次提交保留历史（普通索引 `idx_doc_anno_round_time`）。
