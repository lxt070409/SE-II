-- schema v1 · A 域 8 张表 + D 域 sys_user_credential + D 域教学 11 张表
-- Owner: C（汇总 26 张）；本文件由 A 提交本域 DDL，D 提交 sys_user_credential 与 tch_* 教学表，C 合入并统一命名。
-- 约定：MySQL 8、utf8mb4、DATETIME(3)、BIGINT 主键；不建跨 owner 外键；不物理删除业务数据。
-- 字符范围 char_start/char_end 以 res_document.text_snapshot 为基准，0 基、左闭右开。
-- 教学侧 tch_* 表只引用原文快照文本，不设指向 res_* 的外键（REQ-COM-019 数据域隔离）。

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- 1. 用户（不含凭证；D 在 M1 补 sys_user_credential 或口令列）
CREATE TABLE IF NOT EXISTS sys_user (
  user_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  login_name VARCHAR(64) NOT NULL COMMENT '登录名，全局唯一',
  display_name VARCHAR(100) NOT NULL COMMENT '显示名',
  user_type CHAR(1) NOT NULL COMMENT 'A管理员 N标注员 J裁定者 T教师 S学生',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED/LOCKED',
  email VARCHAR(128) NULL COMMENT '邮箱',
  phone VARCHAR(32) NULL COMMENT '手机号',
  last_login_at DATETIME(3) NULL COMMENT '最近登录时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (user_id),
  UNIQUE KEY uk_sys_user_login_name (login_name),
  KEY idx_sys_user_status (status),
  CONSTRAINT ck_sys_user_type CHECK (user_type IN ('A','N','J','T','S')),
  CONSTRAINT ck_sys_user_status CHECK (status IN ('ACTIVE','DISABLED','LOCKED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户';

-- 1a. 用户凭证（口令散列，与 sys_user 分离；D 在 M1 补齐，BCrypt 散列）
CREATE TABLE IF NOT EXISTS sys_user_credential (
  credential_id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 散列，绝不明文存储',
  password_updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  must_change TINYINT(1) NOT NULL DEFAULT 0 COMMENT '首次登录或口令过期后强制修改',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (credential_id),
  UNIQUE KEY uk_sys_user_credential_user (user_id),
  CONSTRAINT ck_sys_user_credential_hash CHECK (password_hash LIKE '$2%')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户凭证';

-- 2. 用户角色（五角色可兼；revoked_at 软撤销）
CREATE TABLE IF NOT EXISTS sys_user_role (
  user_role_id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  role_code VARCHAR(20) NOT NULL COMMENT 'ADMIN/ANNOTATOR/ADJUDICATOR/TEACHER/STUDENT',
  granted_by BIGINT NULL COMMENT '授予人 user_id',
  granted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  revoked_at DATETIME(3) NULL COMMENT '撤销时间，空表示有效',
  scope_note VARCHAR(500) NULL COMMENT '授权范围说明',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (user_role_id),
  UNIQUE KEY uk_sys_user_role (user_id, role_code),
  KEY idx_sys_user_role_code (role_code),
  CONSTRAINT ck_sys_user_role_code CHECK (role_code IN ('ADMIN','ANNOTATOR','ADJUDICATOR','TEACHER','STUDENT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户角色';

-- 3. 班级
CREATE TABLE IF NOT EXISTS tch_class (
  class_id BIGINT NOT NULL AUTO_INCREMENT,
  class_name VARCHAR(100) NOT NULL,
  teacher_id BIGINT NOT NULL COMMENT '负责教师 user_id',
  term VARCHAR(32) NULL COMMENT '学期，如 2026-2027-1',
  description VARCHAR(500) NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/ARCHIVED',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (class_id),
  KEY idx_tch_class_teacher (teacher_id),
  KEY idx_tch_class_status (status),
  CONSTRAINT ck_tch_class_status CHECK (status IN ('ACTIVE','ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='班级';

-- 4. 班级成员（left_at 表达退出，不删除历史）
CREATE TABLE IF NOT EXISTS tch_class_member (
  member_id BIGINT NOT NULL AUTO_INCREMENT,
  class_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  joined_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  left_at DATETIME(3) NULL COMMENT '退出时间，空表示在班',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (member_id),
  UNIQUE KEY uk_tch_class_member (class_id, student_id),
  KEY idx_tch_class_member_student (student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='班级成员';

-- 5. 任务（草稿 task_no 为空；发布时生成 TASK-YYYYMMDD-nn）
CREATE TABLE IF NOT EXISTS res_task (
  task_id BIGINT NOT NULL AUTO_INCREMENT,
  task_no VARCHAR(32) NULL COMMENT 'TASK-YYYYMMDD-nn，草稿为空',
  title VARCHAR(200) NOT NULL,
  cause VARCHAR(200) NOT NULL COMMENT '案由',
  description VARCHAR(2000) NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ACTIVE/FROZEN/ARCHIVED',
  guide_version VARCHAR(32) NOT NULL COMMENT '指南版本',
  label_snapshot JSON NULL COMMENT '任务开始时冻结的标签快照',
  start_at DATETIME(3) NULL,
  end_at DATETIME(3) NULL,
  published_at DATETIME(3) NULL,
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (task_id),
  UNIQUE KEY uk_res_task_no (task_no),
  KEY idx_res_task_status (status),
  KEY idx_res_task_created_at (created_at),
  CONSTRAINT ck_res_task_status CHECK (status IN ('DRAFT','ACTIVE','FROZEN','ARCHIVED')),
  CONSTRAINT ck_res_task_time CHECK (start_at IS NULL OR end_at IS NULL OR end_at > start_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务';

-- 6. 文书（候选提取范围；text_snapshot 为字符索引基准）
CREATE TABLE IF NOT EXISTS res_document (
  doc_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  case_no VARCHAR(100) NULL COMMENT '案号',
  cause VARCHAR(200) NULL COMMENT '案由',
  court VARCHAR(200) NULL COMMENT '法院',
  doc_version VARCHAR(50) NULL COMMENT '文书版本号',
  text_fingerprint CHAR(64) NULL COMMENT 'text_snapshot SHA-256，防篡改',
  source_format VARCHAR(10) NOT NULL COMMENT 'PDF/DOCX/TXT/PASTE',
  raw_file_name VARCHAR(255) NULL,
  raw_file_path VARCHAR(500) NULL COMMENT '原始文件存储路径',
  file_size BIGINT NULL COMMENT '字节数',
  text_snapshot LONGTEXT NULL COMMENT '解析后的全文，字符索引基准',
  extract_status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PARSED/CONFIRMED/FAILED',
  char_start INT NULL COMMENT '候选/确认起止，0 基、左闭右开',
  char_end INT NULL,
  extract_confidence DECIMAL(5,4) NULL COMMENT '提取把握度 0-1',
  extract_message VARCHAR(500) NULL COMMENT '失败原因或兜底提示',
  finalized_at DATETIME(3) NULL COMMENT '提取确认时间',
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (doc_id),
  UNIQUE KEY uk_res_document_case (task_id, case_no, doc_version),
  KEY idx_res_document_task (task_id),
  KEY idx_res_document_extract (task_id, extract_status),
  CONSTRAINT ck_res_document_source CHECK (source_format IN ('PDF','DOCX','TXT','PASTE')),
  CONSTRAINT ck_res_document_extract CHECK (extract_status IN ('PENDING','PARSED','CONFIRMED','FAILED')),
  CONSTRAINT ck_res_document_range CHECK (char_start IS NULL OR char_end IS NULL OR char_end > char_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文书';

-- 7. 任务级标签配置（两级；GM 必选二级；SM-C 为合同解释）
CREATE TABLE IF NOT EXISTS res_label_config (
  label_config_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  code VARCHAR(20) NOT NULL COMMENT 'SF/GF/SM/GM/SM-C/GM-L/IS/...',
  display_name VARCHAR(100) NOT NULL,
  level TINYINT NOT NULL COMMENT '1 一级，2 二级',
  parent_code VARCHAR(20) NULL COMMENT '二级标签的父级 code',
  category VARCHAR(20) NOT NULL COMMENT 'PROPOSITION/NON_PROPOSITION/RELATION',
  sort_no INT NOT NULL DEFAULT 0,
  active TINYINT(1) NOT NULL DEFAULT 1,
  frozen_at DATETIME(3) NULL COMMENT '任务开始后标签快照冻结时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (label_config_id),
  UNIQUE KEY uk_res_label_config (task_id, code),
  KEY idx_res_label_config_parent (task_id, parent_code),
  CONSTRAINT ck_res_label_config_level CHECK (level IN (1, 2)),
  CONSTRAINT ck_res_label_config_category CHECK (category IN ('PROPOSITION','NON_PROPOSITION','RELATION'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务标签配置';

-- 8. 分配（同一文书 2～5 名标注员；每份文书仅一名裁定责任人）
CREATE TABLE IF NOT EXISTS res_assignment (
  assignment_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  doc_id BIGINT NOT NULL,
  assignee_id BIGINT NOT NULL COMMENT '标注员或裁定者 user_id',
  assignment_role VARCHAR(20) NOT NULL COMMENT 'ANNOTATOR/ADJUDICATOR',
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/REVOKED',
  assigned_by BIGINT NULL,
  assigned_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  revoked_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (assignment_id),
  UNIQUE KEY uk_res_assignment (doc_id, assignee_id, assignment_role),
  UNIQUE KEY uk_res_assignment_adjudicator ((CASE WHEN assignment_role = 'ADJUDICATOR' THEN doc_id ELSE NULL END)),
  KEY idx_res_assignment_task (task_id),
  KEY idx_res_assignment_doc (doc_id),
  KEY idx_res_assignment_assignee (assignee_id),
  CONSTRAINT ck_res_assignment_role CHECK (assignment_role IN ('ANNOTATOR','ADJUDICATOR')),
  CONSTRAINT ck_res_assignment_status CHECK (status IN ('ACTIVE','REVOKED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文书分配';

-- ============================================================
-- 教学域（D，UC-19~23）· 11 张表
-- 字段定义对齐需求规格说明书附录 B（表 B-11~B-21）
-- ============================================================

-- 9. 教学样例（TCH 域 B-11；来源定稿复制 F / 自编 A，与科研侧物理隔离）
CREATE TABLE IF NOT EXISTS tch_sample (
  sample_id BIGINT NOT NULL AUTO_INCREMENT,
  sample_name VARCHAR(128) NOT NULL COMMENT '样例名称，发布时作为练习默认标题',
  owner_id BIGINT NOT NULL COMMENT '创建教师 user_id，仅本人与管理员可见可改',
  source_type CHAR(1) NOT NULL COMMENT 'F 定稿复制；A 自编案例',
  source_doc_id BIGINT NULL COMMENT '来源文书 doc_id，自编时为空；不建外键（跨域隔离）',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0 草稿；1 待固化；2 已固化；3 已归档',
  latest_version_no INT NOT NULL DEFAULT 1 COMMENT '当前最新版本号，仅用于列表显示',
  source_copied_at DATETIME(3) NULL COMMENT '复制来源文书时间，用于提示来源已变化',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (sample_id),
  KEY idx_tch_sample_owner (owner_id),
  KEY idx_tch_sample_status (status),
  CONSTRAINT ck_tch_sample_source CHECK (source_type IN ('F','A')),
  CONSTRAINT ck_tch_sample_status CHECK (status IN (0,1,2,3))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='教学样例';

-- 10. 样例版本（B-12；练习直接引用 sample_version_id）
CREATE TABLE IF NOT EXISTS tch_sample_version (
  sample_version_id BIGINT NOT NULL AUTO_INCREMENT,
  sample_id BIGINT NOT NULL,
  version_no INT NOT NULL COMMENT '同一样例内递增',
  guide_version VARCHAR(16) NOT NULL COMMENT '该版本依据的指南版本',
  text_snapshot LONGTEXT NOT NULL COMMENT '原文快照副本，字符索引基准',
  frozen_by BIGINT NULL COMMENT '固化人 user_id；空表示草稿',
  frozen_at DATETIME(3) NULL COMMENT '固化时间；非空即只读（REQ-TCH-012）',
  ref_count INT NOT NULL DEFAULT 0 COMMENT '被练习引用次数，撤回不递减',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (sample_version_id),
  UNIQUE KEY uk_tch_sample_version (sample_id, version_no),
  KEY idx_tch_sample_version_sample (sample_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='样例版本';

-- 11. 样例条目（B-13；命题 P 与关系 R 同表，item_type 区分，比对按 (item_type,seq_no) 对齐）
CREATE TABLE IF NOT EXISTS tch_sample_item (
  item_id BIGINT NOT NULL AUTO_INCREMENT,
  sample_version_id BIGINT NOT NULL,
  item_type CHAR(1) NOT NULL COMMENT 'P 命题；R 关系',
  seq_no INT NOT NULL COMMENT '同级内序号，命题与关系各自从 1 起',
  char_start INT NULL COMMENT '命题起点；关系行为空',
  char_end INT NULL COMMENT '命题终点；关系行为空',
  label_l1 VARCHAR(8) NULL COMMENT '一级标签代码，仅命题行',
  label_l2 VARCHAR(8) NULL COMMENT '二级标签代码，仅命题行',
  rel_type CHAR(1) NULL COMMENT '关系类型 S/A/J/M/I，仅关系行',
  from_seq VARCHAR(32) NULL COMMENT '关系起点命题序号，命题组用 {1,2}',
  to_seq VARCHAR(32) NULL COMMENT '关系终点命题序号',
  explanation TEXT NULL COMMENT '解释说明，学生反馈直接引用',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (item_id),
  UNIQUE KEY uk_tch_sample_item (sample_version_id, item_type, seq_no),
  KEY idx_tch_sample_item_version (sample_version_id),
  CONSTRAINT ck_tch_sample_item_type CHECK (item_type IN ('P','R')),
  CONSTRAINT ck_tch_sample_item_rel CHECK (rel_type IS NULL OR rel_type IN ('S','A','J','M','I'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='样例条目';

-- 12. 练习（B-14；发布绑定样例版本，一经发布不得替换）
CREATE TABLE IF NOT EXISTS tch_exercise (
  exercise_id BIGINT NOT NULL AUTO_INCREMENT,
  sample_version_id BIGINT NOT NULL COMMENT '绑定的样例版本，一经发布不得替换',
  title VARCHAR(128) NOT NULL COMMENT '练习标题',
  open_at DATETIME(3) NOT NULL COMMENT '开放时间',
  close_at DATETIME(3) NOT NULL COMMENT '截止时间，须晚于 open_at',
  max_attempts TINYINT NOT NULL DEFAULT 1 COMMENT '可重作次数上限',
  feedback_policy VARCHAR(2) NOT NULL DEFAULT 'N1' COMMENT '第1位 N/S/F 不开放/仅统计/完整；第2位 1提交后/2截止后',
  published_by BIGINT NULL COMMENT '发布人 user_id',
  published_at DATETIME(3) NULL COMMENT '发布时间；空表示尚未发布',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0 草稿；1 已发布；2 已撤回；3 已结束',
  source_exercise_id BIGINT NULL COMMENT '针对性练习的来源练习（REQ-TCH-037）',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (exercise_id),
  KEY idx_tch_exercise_sample_version (sample_version_id),
  KEY idx_tch_exercise_status (status),
  KEY idx_tch_exercise_publisher (published_by),
  CONSTRAINT ck_tch_exercise_status CHECK (status IN (0,1,2,3)),
  CONSTRAINT ck_tch_exercise_policy CHECK (feedback_policy IN ('N1','N2','S1','S2','F1','F2'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='练习';

-- 13. 练习对象（B-15；一次发布多条，失败写 fail_reason 不丢弃）
CREATE TABLE IF NOT EXISTS tch_exercise_target (
  target_id BIGINT NOT NULL AUTO_INCREMENT,
  exercise_id BIGINT NOT NULL,
  target_type CHAR(1) NOT NULL COMMENT 'C 班级；S 指定学生',
  class_id BIGINT NULL COMMENT '按班级发布时填写',
  student_id BIGINT NULL COMMENT '按学生发布时填写',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0 待作答；1 已提交；2 已截止；3 发布失败',
  fail_reason VARCHAR(64) NULL COMMENT '失败原因：账号停用、已退出班级、超出配额等',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (target_id),
  KEY idx_tch_exercise_target_exercise (exercise_id),
  KEY idx_tch_exercise_target_class (class_id),
  KEY idx_tch_exercise_target_student (student_id),
  CONSTRAINT ck_tch_exercise_target_type CHECK (target_type IN ('C','S')),
  CONSTRAINT ck_tch_exercise_target_status CHECK (status IN (0,1,2,3))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='练习对象';

-- 14. 作答（B-16；一轮一行，重作不覆盖；唯一约束 exercise_id + student_id + attempt_no）
CREATE TABLE IF NOT EXISTS tch_answer (
  answer_id BIGINT NOT NULL AUTO_INCREMENT,
  exercise_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  attempt_no TINYINT NOT NULL DEFAULT 1 COMMENT '轮次，同一练习内递增',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0 草稿；1 已提交；2 超时；3 已锁定',
  completeness DECIMAL(5,2) NULL COMMENT '完成度百分比',
  submitted_at DATETIME(3) NULL COMMENT '提交时间；空表示草稿',
  view_count INT NOT NULL DEFAULT 0 COMMENT '查看比对结果次数',
  last_viewed_at DATETIME(3) NULL COMMENT '最近查看比对时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (answer_id),
  UNIQUE KEY uk_tch_answer (exercise_id, student_id, attempt_no),
  KEY idx_tch_answer_exercise (exercise_id),
  KEY idx_tch_answer_student (student_id),
  CONSTRAINT ck_tch_answer_status CHECK (status IN (0,1,2,3))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='作答';

-- 15. 作答明细（B-17；学生自编序号，同一轮内唯一）
CREATE TABLE IF NOT EXISTS tch_answer_item (
  answer_item_id BIGINT NOT NULL AUTO_INCREMENT,
  answer_id BIGINT NOT NULL,
  item_type CHAR(1) NOT NULL COMMENT 'P 命题；R 关系',
  seq_no INT NOT NULL COMMENT '学生自编序号',
  char_start INT NULL,
  char_end INT NULL,
  label_l1 VARCHAR(8) NULL,
  label_l2 VARCHAR(8) NULL,
  rel_type CHAR(1) NULL,
  from_seq VARCHAR(32) NULL,
  to_seq VARCHAR(32) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (answer_item_id),
  UNIQUE KEY uk_tch_answer_item (answer_id, item_type, seq_no),
  KEY idx_tch_answer_item_answer (answer_id),
  CONSTRAINT ck_tch_answer_item_type CHECK (item_type IN ('P','R')),
  CONSTRAINT ck_tch_answer_item_rel CHECK (rel_type IS NULL OR rel_type IN ('S','A','J','M','I'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='作答明细';

-- 16. 比对结果（B-18；一轮一条，挂在作答上）
CREATE TABLE IF NOT EXISTS tch_comparison (
  comparison_id BIGINT NOT NULL AUTO_INCREMENT,
  answer_id BIGINT NOT NULL COMMENT '被比对的作答轮次，一轮一条',
  sample_version_id BIGINT NOT NULL COMMENT '比对基准样例版本，须与练习绑定版本一致',
  prop_counts JSON NOT NULL COMMENT '五类命题结论条数 {OK,MI,MU,LD,RD}',
  rel_counts JSON NOT NULL COMMENT '四类关系差异条数 {RM,RX,RT,RR}',
  computed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (comparison_id),
  UNIQUE KEY uk_tch_comparison_answer (answer_id),
  KEY idx_tch_comparison_sample_version (sample_version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='比对结果';

-- 17. 比对条目（B-19；结论代码见 B-22）
CREATE TABLE IF NOT EXISTS tch_comparison_item (
  cmp_item_id BIGINT NOT NULL AUTO_INCREMENT,
  comparison_id BIGINT NOT NULL,
  item_type CHAR(1) NOT NULL COMMENT 'P 命题；R 关系',
  answer_ref VARCHAR(32) NULL COMMENT '对应作答条目序号；漏标时为空',
  key_ref VARCHAR(32) NULL COMMENT '对应标准答案条目序号；多标时为空',
  conclusion CHAR(2) NOT NULL COMMENT '结论代码：命题 OK/MI/MU/LD/RD，关系 RM/RX/RT/RR',
  explanation_ref VARCHAR(32) NULL COMMENT '引用解释说明条目编号；无解释时为空',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (cmp_item_id),
  KEY idx_tch_comparison_item (comparison_id),
  CONSTRAINT ck_tch_comparison_item_type CHECK (item_type IN ('P','R'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='比对条目';

-- 18. 跟进记录（B-20；薄弱点 → 针对性练习）
CREATE TABLE IF NOT EXISTS tch_followup (
  followup_id BIGINT NOT NULL AUTO_INCREMENT,
  source_exercise_id BIGINT NOT NULL COMMENT '来源练习',
  new_exercise_id BIGINT NULL COMMENT '派生的针对性练习',
  weak_point_type CHAR(1) NOT NULL COMMENT 'L 标签；R 关系类型',
  weak_point_code VARCHAR(16) NOT NULL COMMENT '薄弱点代码，如 SM-C 或 M',
  target_scope VARCHAR(256) NULL COMMENT '目标对象摘要',
  created_by BIGINT NULL COMMENT '发起教师 user_id',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (followup_id),
  KEY idx_tch_followup_source (source_exercise_id),
  KEY idx_tch_followup_new (new_exercise_id),
  CONSTRAINT ck_tch_followup_type CHECK (weak_point_type IN ('L','R'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='跟进记录';

-- 19. 教学报表（B-21；统计快照，导出不改数据）
CREATE TABLE IF NOT EXISTS tch_report (
  report_id BIGINT NOT NULL AUTO_INCREMENT,
  class_id BIGINT NOT NULL COMMENT '统计的班级',
  exercise_scope VARCHAR(256) NOT NULL COMMENT '纳入统计的练习编号与时间范围',
  stat_time DATETIME(3) NOT NULL COMMENT '统计时点，报表页脚显示',
  metric_snapshot JSON NOT NULL COMMENT '应作/已作/未作、五类结论占比、薄弱点排序快照',
  generated_by BIGINT NULL COMMENT '导出人 user_id',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (report_id),
  KEY idx_tch_report_class (class_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='教学报表';

SET FOREIGN_KEY_CHECKS = 1;
