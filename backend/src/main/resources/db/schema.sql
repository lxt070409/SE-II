-- schema v1 · A 域 8 张表
-- Owner: C（汇总 26 张）；本文件由 A 提交本域 DDL，C 合入并统一命名。
-- 约定：MySQL 8、utf8mb4、DATETIME(3)、BIGINT 主键；不建跨 owner 外键；不物理删除业务数据。
-- 字符范围 char_start/char_end 以 res_document.text_snapshot 为基准，0 基、左闭右开。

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

SET FOREIGN_KEY_CHECKS = 1;
