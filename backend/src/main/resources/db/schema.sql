-- schema v1 · 全库 34 张表（sys_ 4 / res_ 17 / tch_ 13）
-- Owner: C（汇总与维护）
-- 约定：MySQL 8、utf8mb4、DATETIME(3)、BIGINT 主键；不建跨 owner 外键；不物理删除业务数据。
-- 字符范围 char_start/char_end 以 res_document.text_snapshot 为基准，0 基、左闭右开。

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;


-- 1. 用户（不含凭证；凭证与登录锁定见表 37 sys_user_credential，避免列表/详情查询触碰哈希）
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


-- 3. 登录与失败留痕（流水表，只追加）
CREATE TABLE IF NOT EXISTS sys_login_log (
  login_log_id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NULL COMMENT '用户ID，未知用户为空',
  login_name VARCHAR(64) NULL COMMENT '登录名',
  ip VARCHAR(64) NULL COMMENT '客户端IP',
  user_agent VARCHAR(255) NULL COMMENT '客户端标识',
  result VARCHAR(16) NOT NULL COMMENT 'SUCCESS/FAIL',
  fail_reason VARCHAR(200) NULL,
  logged_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (login_log_id),
  KEY idx_sys_login_log_user (user_id, logged_at),
  KEY idx_sys_login_log_time (logged_at),
  CONSTRAINT ck_sys_login_result CHECK (result IN ('SUCCESS','FAIL'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='登录与失败留痕';


-- 4. 任务（草稿 task_no 为空；发布时生成 TASK-YYYYMMDD-nn）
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


-- 5. 任务级标签配置（两级；GM 必选二级；SM-C 为合同及合同解释）
CREATE TABLE IF NOT EXISTS res_label_config (
  label_config_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  code VARCHAR(20) NOT NULL COMMENT 'SF/GF/SM/GM/SM-C/GM-L/IS/...',
  display_name VARCHAR(100) NOT NULL,
  level TINYINT NOT NULL COMMENT '1 一级，2 二级',
  parent_code VARCHAR(20) NULL COMMENT '二级标签的父级 code',
  category VARCHAR(20) NOT NULL COMMENT 'PROPOSITION/NON_PROPOSITION（关系类型固定五类，不进入标签配置）',
  sort_no INT NOT NULL DEFAULT 0,
  active TINYINT(1) NOT NULL DEFAULT 1,
  frozen_at DATETIME(3) NULL COMMENT '任务开始后标签快照冻结时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (label_config_id),
  UNIQUE KEY uk_res_label_config (task_id, code),
  KEY idx_res_label_config_parent (task_id, parent_code),
  CONSTRAINT ck_res_label_config_level CHECK (level IN (1, 2)),
  CONSTRAINT ck_res_label_config_category CHECK (category IN ('PROPOSITION','NON_PROPOSITION'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务标签配置';


-- 6. 文书（候选提取范围；text_snapshot 为字符索引基准）
CREATE TABLE IF NOT EXISTS res_document (
  doc_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  source_doc_id BIGINT NULL COMMENT '校正副本指向原 res_document.doc_id；原件为空',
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
  KEY idx_res_document_source (source_doc_id),
  CONSTRAINT ck_res_document_source CHECK (source_format IN ('PDF','DOCX','TXT','PASTE')),
  CONSTRAINT ck_res_document_extract CHECK (extract_status IN ('PENDING','PARSED','CONFIRMED','FAILED')),
  CONSTRAINT ck_res_document_range CHECK (char_start IS NULL OR char_end IS NULL OR char_end > char_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='文书';


-- 7. 分配（同一文书 2～5 名标注员；每份文书仅一名裁定责任人）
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


-- 8. 标注指南版本（启动时校验 guide_version 存在）
CREATE TABLE IF NOT EXISTS res_guide (
  guide_id BIGINT NOT NULL AUTO_INCREMENT,
  guide_version VARCHAR(32) NOT NULL COMMENT '指南版本号',
  file_name VARCHAR(255) NULL,
  file_path VARCHAR(500) NULL,
  file_hash CHAR(64) NULL COMMENT '指南文件 SHA-256',
  note VARCHAR(500) NULL,
  published_at DATETIME(3) NULL,
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (guide_id),
  UNIQUE KEY uk_res_guide_version (guide_version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标注指南版本';


-- 9. 统一切分版本（个人切分草稿由 res_annotation_draft 承载）
CREATE TABLE IF NOT EXISTS res_segment_version (
  segment_version_id BIGINT NOT NULL AUTO_INCREMENT,
  doc_id BIGINT NOT NULL,
  guide_version VARCHAR(32) NOT NULL,
  version_no INT NOT NULL DEFAULT 1,
  is_published TINYINT(1) NOT NULL DEFAULT 0,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED',
  published_at DATETIME(3) NULL,
  published_by BIGINT NULL,
  consistency DECIMAL(5,2) NULL COMMENT '统一切分一致率(%)，0-100',
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (segment_version_id),
  UNIQUE KEY uk_res_segment_version (doc_id, version_no),
  UNIQUE KEY uk_res_segment_published ((CASE WHEN is_published = 1 THEN doc_id ELSE NULL END)),
  KEY idx_res_segment_version_doc (doc_id),
  CONSTRAINT ck_res_segment_published CHECK (is_published IN (0, 1)),
  CONSTRAINT ck_res_segment_status CHECK (status IN ('DRAFT','PUBLISHED')),
  CONSTRAINT ck_res_segment_status_published CHECK ((is_published = 1 AND status = 'PUBLISHED') OR (is_published = 0 AND status = 'DRAFT'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='统一切分版本';


-- 10. 切分片段（0 基左闭右开，覆盖全文）
CREATE TABLE IF NOT EXISTS res_segment (
  segment_id BIGINT NOT NULL AUTO_INCREMENT,
  segment_version_id BIGINT NOT NULL,
  seq_no INT NOT NULL,
  char_start INT NOT NULL,
  char_end INT NOT NULL,
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (segment_id),
  UNIQUE KEY uk_res_segment_seq (segment_version_id, seq_no),
  KEY idx_res_segment_range (segment_version_id, char_start, char_end),
  CONSTRAINT ck_res_segment_range CHECK (char_end > char_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='切分片段';


-- 11. 标注工作草稿（每名标注员每份文书一份；version 是三个集合共享的 CAS 版本）
CREATE TABLE IF NOT EXISTS res_annotation_draft (
  draft_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  doc_id BIGINT NOT NULL,
  assignment_id BIGINT NOT NULL,
  annotator_id BIGINT NOT NULL,
  uniform_text_version VARCHAR(64) NULL COMMENT '统一切分版本标识；颗粒度统一前为空',
  guide_version VARCHAR(32) NOT NULL,
  round_type VARCHAR(16) NOT NULL COMMENT 'PROPOSITION/RELATION',
  draft_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED/FROZEN',
  version INT NOT NULL DEFAULT 0 COMMENT '三个集合共享的 CAS 版本',
  segments_json JSON NOT NULL COMMENT '有序 [{id,charStart,charEnd}]；相对原文快照，UTF-16 左闭右开',
  created_by BIGINT NOT NULL,
  updated_by BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (draft_id),
  UNIQUE KEY uk_res_annotation_draft_doc_annotator (doc_id, annotator_id),
  KEY idx_res_annotation_draft_assignment (assignment_id),
  KEY idx_res_annotation_draft_task (task_id),
  CONSTRAINT ck_res_annotation_draft_round CHECK (round_type IN ('PROPOSITION','RELATION')),
  CONSTRAINT ck_res_annotation_draft_status CHECK (draft_status IN ('DRAFT','SUBMITTED','FROZEN')),
  CONSTRAINT ck_res_annotation_draft_version CHECK (version >= 0),
  CONSTRAINT ck_res_annotation_draft_segments CHECK (JSON_TYPE(segments_json) = 'ARRAY')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标注工作草稿及共享 CAS 版本';


-- 12. 标注草稿命题（稳定 API ID；移除后保留行，不再分配给其他命题）
CREATE TABLE IF NOT EXISTS res_annotation_proposition (
  proposition_id BIGINT NOT NULL AUTO_INCREMENT,
  draft_id BIGINT NOT NULL,
  stable_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'API id，删除后不分配给其他命题',
  code VARCHAR(32) NOT NULL,
  segment_ref VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  proposition_text TEXT NOT NULL,
  label_code VARCHAR(8) NULL,
  sub_label_code VARCHAR(8) NULL,
  revoked_at DATETIME(3) NULL COMMENT '从当前草稿移除的时间',
  active_segment_ref VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (CASE WHEN revoked_at IS NULL THEN segment_ref END) STORED,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (proposition_id),
  UNIQUE KEY uk_res_ann_prop_stable (draft_id, stable_id),
  UNIQUE KEY uk_res_ann_prop_segment (draft_id, active_segment_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标注草稿命题与任务快照标签';


-- 13. 标注草稿关系（嵌套有向关系及同一关系）
CREATE TABLE IF NOT EXISTS res_annotation_relation (
  relation_id BIGINT NOT NULL AUTO_INCREMENT,
  draft_id BIGINT NOT NULL,
  stable_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  code VARCHAR(32) NOT NULL,
  relation_type CHAR(1) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  from_kind VARCHAR(16) NULL,
  from_ref_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
  to_kind VARCHAR(16) NULL,
  to_ref_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
  member_refs JSON NULL COMMENT 'I 的成员数组，每项 {kind,id}；服务层检查成员唯一、引用有效及无环',
  revoked_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (relation_id),
  UNIQUE KEY uk_res_ann_relation_stable (draft_id, stable_id),
  CONSTRAINT ck_res_ann_relation_shape CHECK (
    (relation_type IN ('S','A','J','M') AND member_refs IS NULL
      AND from_kind IS NOT NULL AND from_kind IN ('PROPOSITION','RELATION') AND from_ref_id IS NOT NULL
      AND to_kind IS NOT NULL AND to_kind IN ('PROPOSITION','RELATION') AND to_ref_id IS NOT NULL
      AND NOT (from_kind = to_kind AND from_ref_id = to_ref_id))
    OR (relation_type = 'I' AND from_kind IS NULL AND from_ref_id IS NULL
      AND to_kind IS NULL AND to_ref_id IS NULL AND member_refs IS NOT NULL
      AND JSON_TYPE(member_refs) = 'ARRAY' AND JSON_LENGTH(member_refs) >= 2))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标注草稿关系';


-- 14. 标注提交快照与轮次历史（一次提交对应一个不可变版本；撤回保留原记录）
CREATE TABLE IF NOT EXISTS res_annotation_submission (
  submission_id BIGINT NOT NULL AUTO_INCREMENT,
  draft_id BIGINT NOT NULL,
  task_id BIGINT NOT NULL,
  doc_id BIGINT NOT NULL,
  annotator_id BIGINT NOT NULL,
  round_type VARCHAR(16) NOT NULL,
  version INT NOT NULL COMMENT '提交时的草稿版本',
  uniform_text_version VARCHAR(64) NOT NULL,
  guide_version VARCHAR(32) NOT NULL,
  snapshot_json JSON NOT NULL COMMENT '提交时的 textSnapshot、charStart、charEnd、segments、propositions、relations',
  status VARCHAR(16) NOT NULL DEFAULT 'SUBMITTED',
  submitted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  withdrawn_at DATETIME(3) NULL,
  current_round VARCHAR(16) GENERATED ALWAYS AS
    (CASE WHEN status IN ('SUBMITTED','IN_REVIEW','ADJUDICATED') THEN round_type END) STORED,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (submission_id),
  UNIQUE KEY uk_res_ann_submission_version (draft_id, version),
  UNIQUE KEY uk_res_ann_submission_current (doc_id, annotator_id, current_round),
  KEY idx_res_ann_submission_queue (task_id, doc_id, round_type, status),
  CONSTRAINT ck_res_ann_submission_round CHECK (round_type IN ('PROPOSITION','RELATION')),
  CONSTRAINT ck_res_ann_submission_version CHECK (version >= 0),
  CONSTRAINT ck_res_ann_submission_status CHECK (status IN ('SUBMITTED','WITHDRAWN','IN_REVIEW','ADJUDICATED','SUPERSEDED')),
  CONSTRAINT ck_res_ann_submission_withdrawal CHECK ((status = 'WITHDRAWN') = (withdrawn_at IS NOT NULL)),
  CONSTRAINT ck_res_ann_submission_snapshot CHECK (JSON_TYPE(snapshot_json) = 'OBJECT'
    AND JSON_CONTAINS_PATH(snapshot_json, 'all', '$.textSnapshot', '$.charStart', '$.charEnd',
      '$.segments', '$.propositions', '$.relations'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标注提交快照与轮次历史';


-- C 通过 task_id、doc_id、round_type、提交状态筛选授权分配内的有效提交快照。
CREATE OR REPLACE ALGORITHM=TEMPTABLE VIEW v_annotation_submission AS
SELECT submission_id, task_id, doc_id, annotator_id, round_type, version, uniform_text_version,
       guide_version, submitted_at, status, snapshot_json
FROM res_annotation_submission
WHERE current_round IS NOT NULL;


-- 15. 命题集版本（裁定冻结后的规范结果，命题轮/关系轮共用；每轮仅一个定稿版本）
CREATE TABLE IF NOT EXISTS res_prop_set_version (
  prop_set_version_id BIGINT NOT NULL AUTO_INCREMENT,
  doc_id BIGINT NOT NULL,
  round TINYINT NOT NULL COMMENT '1 命题轮 2 关系轮',
  guide_version VARCHAR(32) NOT NULL,
  is_final TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否定稿轮次',
  frozen_by BIGINT NULL,
  frozen_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (prop_set_version_id),
  UNIQUE KEY uk_doc_round_final (doc_id, round, (CASE WHEN is_final = 1 THEN 1 ELSE NULL END)),
  KEY idx_res_psv_doc (doc_id, round),
  CONSTRAINT ck_res_psv_round CHECK (round IN (1, 2)),
  CONSTRAINT ck_res_psv_final CHECK (is_final IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='命题集版本（命题轮/关系轮）';


-- 16. 命题（裁定定稿结果；轮内序号从 1 递增；label_l2 仅 GM/SM 有值）
CREATE TABLE IF NOT EXISTS res_proposition (
  prop_id BIGINT NOT NULL AUTO_INCREMENT,
  prop_set_version_id BIGINT NOT NULL,
  segment_id BIGINT NULL,
  seq_no INT NOT NULL COMMENT '命题序号，轮内从 1 递增',
  char_start INT NOT NULL,
  char_end INT NOT NULL,
  label_l1 VARCHAR(8) NOT NULL COMMENT 'SF/GF/SM/GM/IS/AS/SS/JG/JD/Non-O',
  label_l2 VARCHAR(8) NULL COMMENT 'GM 取 GM-L/GM-I/GM-U/GM-M/GM-O；SM 取 SM-C，其余为空',
  text_digest VARCHAR(64) NULL COMMENT '命题文本摘要',
  source_annotator_id BIGINT NULL COMMENT '首次标注人',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (prop_id),
  UNIQUE KEY idx_version_seq (prop_set_version_id, seq_no),
  KEY idx_version_label (prop_set_version_id, label_l1, label_l2),
  KEY idx_res_prop_segment (segment_id),
  CONSTRAINT ck_res_prop_l1 CHECK (label_l1 IN ('SF','GF','SM','GM','IS','AS','SS','JG','JD','Non-O')),
  CONSTRAINT ck_res_prop_range CHECK (char_end > char_start)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='命题';


-- 17. 关系（裁定定稿结果；端点集合/嵌套表达式 + 形式化表达）
CREATE TABLE IF NOT EXISTS res_relation (
  rel_id BIGINT NOT NULL AUTO_INCREMENT,
  prop_set_version_id BIGINT NOT NULL,
  rel_type VARCHAR(2) NOT NULL COMMENT 'S 支持 / A 反对 / J 组合 / M 匹配 / I 同一',
  from_ref VARCHAR(32) NOT NULL COMMENT '起点：单节点 3、集合 {1,2}、嵌套 J(4,5)',
  to_ref VARCHAR(32) NOT NULL COMMENT '终点，语法同 from_ref',
  formal_expr VARCHAR(64) NOT NULL COMMENT '规范化表达式：S(1,2)、M(J(4,5),2)、S({1,2},3)',
  is_nested TINYINT(1) NOT NULL DEFAULT 0 COMMENT '端点是否含嵌套表达式',
  direction_locked TINYINT(1) NOT NULL DEFAULT 0 COMMENT 'S/A/J 有向，M/I 无向',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (rel_id),
  KEY idx_version_type (prop_set_version_id, rel_type),
  CONSTRAINT ck_res_relation_type CHECK (rel_type IN ('S','A','J','M','I'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='关系';


-- 18. 论证图示坐标（归一化 0–1000）
CREATE TABLE IF NOT EXISTS res_relation_layout (
  layout_id BIGINT NOT NULL AUTO_INCREMENT,
  prop_set_version_id BIGINT NOT NULL,
  node_key VARCHAR(64) NOT NULL COMMENT '命题序号或关系表达式',
  x DECIMAL(10,3) NOT NULL DEFAULT 0 COMMENT '归一化横坐标 0-1000',
  y DECIMAL(10,3) NOT NULL DEFAULT 0 COMMENT '归一化纵坐标 0-1000',
  updated_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (layout_id),
  UNIQUE KEY uk_res_layout_node (prop_set_version_id, node_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='论证图示坐标';


-- 19. 逐条裁定结论（唯一键保证每条目一条结论）
CREATE TABLE IF NOT EXISTS res_adjudication (
  adjudication_id BIGINT NOT NULL AUTO_INCREMENT,
  doc_id BIGINT NOT NULL,
  round TINYINT NOT NULL,
  item_type VARCHAR(16) NOT NULL COMMENT 'PROPOSITION/RELATION',
  item_key VARCHAR(64) NOT NULL COMMENT '命题序号或关系表达式',
  decision VARCHAR(16) NOT NULL COMMENT 'SELECT_VERSION/MERGE/CREATE_NEW/EXCLUDE',
  source_ref VARCHAR(64) NULL COMMENT '被采纳的提交或原命题引用',
  merged_text VARCHAR(500) NULL COMMENT '合并后的命题文本',
  label_code VARCHAR(8) NULL COMMENT '重标/新建的标签',
  relation_type VARCHAR(2) NULL,
  subject_key VARCHAR(32) NULL,
  object_key VARCHAR(32) NULL,
  member_keys VARCHAR(500) NULL COMMENT 'I 类关系成员键 JSON 数组',
  comment VARCHAR(500) NULL COMMENT '裁定说明',
  decided_by BIGINT NOT NULL,
  decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (adjudication_id),
  UNIQUE KEY idx_doc_round_item (doc_id, round, item_type, item_key),
  CONSTRAINT ck_res_adj_item_type CHECK (item_type IN ('PROPOSITION','RELATION')),
  CONSTRAINT ck_res_adj_decision CHECK (decision IN ('SELECT_VERSION','MERGE','CREATE_NEW','EXCLUDE')),
  CONSTRAINT ck_res_adj_round CHECK (round IN (1, 2))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='逐条裁定结论';


-- 20. 定稿快照（一份文书至多一条，只追加）
CREATE TABLE IF NOT EXISTS res_freeze_snapshot (
  freeze_id BIGINT NOT NULL AUTO_INCREMENT,
  doc_id BIGINT NOT NULL,
  prop_version_ref VARCHAR(64) NOT NULL COMMENT '形如 1:v12,2:v9，记录两轮最终版本',
  payload_hash CHAR(64) NOT NULL COMMENT '命题集+关系集规范化后的哈希',
  guide_version VARCHAR(32) NOT NULL,
  payload LONGTEXT NULL COMMENT '冻结快照 JSON（命题集+关系集+序号+标签）',
  frozen_by BIGINT NOT NULL,
  frozen_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (freeze_id),
  UNIQUE KEY uk_res_freeze_doc (doc_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='定稿快照';


-- 21. 导出留痕（含同步/异步状态）
CREATE TABLE IF NOT EXISTS res_export_log (
  export_id BIGINT NOT NULL AUTO_INCREMENT,
  scope VARCHAR(20) NOT NULL COMMENT 'DOCUMENT/TASK/STAT',
  task_id BIGINT NULL,
  doc_id BIGINT NULL,
  formats VARCHAR(64) NOT NULL COMMENT '导出格式列表，逗号分隔：JSON/XLSX/SVG/PNG/JPG/ZIP',
  guide_version VARCHAR(32) NULL,
  file_name VARCHAR(255) NULL,
  file_path VARCHAR(500) NULL,
  file_size BIGINT NULL,
  sha256 CHAR(64) NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/DONE/FAILED',
  failure_reason VARCHAR(500) NULL,
  requested_by BIGINT NULL,
  exported_at DATETIME(3) NULL,
  expires_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (export_id),
  KEY idx_res_export_task_time (task_id, exported_at),
  KEY idx_res_export_doc (doc_id),
  CONSTRAINT ck_res_export_scope CHECK (scope IN ('DOCUMENT','TASK','STAT')),
  CONSTRAINT ck_res_export_status CHECK (status IN ('PENDING','RUNNING','DONE','FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='导出留痕';


-- 22. 一致率与统计时点（只追加，只读）
CREATE TABLE IF NOT EXISTS res_quality_stat (
  stat_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  doc_id BIGINT NOT NULL,
  round TINYINT NULL,
  ok_count INT NOT NULL DEFAULT 0,
  total_count INT NOT NULL DEFAULT 0,
  rel_ok_count INT NOT NULL DEFAULT 0,
  rel_total_count INT NOT NULL DEFAULT 0,
  sample_size INT NOT NULL DEFAULT 0,
  stat_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (stat_id),
  KEY idx_task_time (task_id, stat_time),
  KEY idx_res_qstat_doc (doc_id, stat_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='一致率与统计时点';


-- 22.1 批量导出分片（单个 ZIP 超过 500MB 时按分片落盘，只追加）
CREATE TABLE IF NOT EXISTS res_export_part (
  part_id BIGINT NOT NULL AUTO_INCREMENT,
  export_id BIGINT NOT NULL,
  part_no INT NOT NULL,
  file_name VARCHAR(255) NOT NULL,
  file_path VARCHAR(500) NOT NULL,
  file_size BIGINT NOT NULL DEFAULT 0,
  sha256 CHAR(64) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (part_id),
  UNIQUE KEY uk_res_export_part_no (export_id, part_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='导出分片';


-- 22.2 质量统计历史报表（生成时点快照，不被后续数据覆盖；只追加）
CREATE TABLE IF NOT EXISTS res_quality_report (
  report_id BIGINT NOT NULL AUTO_INCREMENT,
  dimension VARCHAR(16) NOT NULL,
  task_id BIGINT NULL,
  from_date DATE NULL,
  to_date DATE NULL,
  annotator_id BIGINT NULL,
  stat_time DATETIME(3) NOT NULL,
  frozen_doc_count INT NOT NULL DEFAULT 0,
  completely_consistent_doc_count INT NOT NULL DEFAULT 0,
  metric_snapshot LONGTEXT NOT NULL,
  generated_by BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (report_id),
  KEY idx_res_qreport_scope (task_id, stat_time),
  KEY idx_res_qreport_generator (generated_by, stat_time),
  CONSTRAINT ck_res_qreport_dim CHECK (dimension IN ('DOC','TASK','ANNOTATOR'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='质量统计历史报表';


-- 23. 跨域操作留痕（流水表，只追加）
CREATE TABLE IF NOT EXISTS res_audit_log (
  audit_id BIGINT NOT NULL AUTO_INCREMENT,
  actor_id BIGINT NULL,
  action VARCHAR(64) NOT NULL COMMENT '动作',
  target_type VARCHAR(32) NOT NULL COMMENT '操作对象类型',
  target_id VARCHAR(64) NOT NULL COMMENT '操作对象标识',
  detail JSON NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (audit_id),
  KEY idx_res_audit_target (target_type, target_id),
  KEY idx_res_audit_actor (actor_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='跨域操作留痕';


-- 24. 班级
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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='班级（Owner A：用户/班级域；教学域只读引用）';


-- 25. 班级成员（left_at 表达退出，不删除历史）
CREATE TABLE IF NOT EXISTS tch_class_member (
  member_id BIGINT NOT NULL AUTO_INCREMENT,
  class_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  joined_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  left_at DATETIME(3) NULL COMMENT '退出时间，空表示在班',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (class_id, student_id),
  UNIQUE KEY uk_tch_class_member_id (member_id),
  KEY idx_tch_class_member_student (student_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='班级成员（Owner A；member_id 仅作稳定返回标识）';


-- 26. 教学样例外壳（已固化后仅允许另存新版本）
CREATE TABLE IF NOT EXISTS tch_sample (
  sample_id BIGINT NOT NULL AUTO_INCREMENT,
  title VARCHAR(200) NULL COMMENT '样例标题',
  source_type VARCHAR(8) NOT NULL COMMENT 'F 复制 / A 自编',
  source_doc_id BIGINT NULL COMMENT '来源文书 res_document.doc_id',
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PENDING_SOLIDIFY/SOLIDIFIED/ARCHIVED',
  latest_version_no INT NOT NULL DEFAULT 0,
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (sample_id),
  KEY idx_tch_sample_status (status),
  CONSTRAINT ck_tch_sample_source CHECK (source_type IN ('F','A')),
  CONSTRAINT ck_tch_sample_status CHECK (status IN ('DRAFT','PENDING_SOLIDIFY','SOLIDIFIED','ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='教学样例外壳';


-- 27. 样例固化版本（text_snapshot 为副本，与 res_* 无外键）
CREATE TABLE IF NOT EXISTS tch_sample_version (
  sample_version_id BIGINT NOT NULL AUTO_INCREMENT,
  sample_id BIGINT NOT NULL,
  version_no INT NOT NULL,
  guide_version VARCHAR(32) NULL,
  text_snapshot LONGTEXT NOT NULL COMMENT '复制时的正文副本',
  frozen_by BIGINT NULL,
  frozen_at DATETIME(3) NULL,
  ref_count INT NOT NULL DEFAULT 0 COMMENT '被练习引用次数',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (sample_version_id),
  UNIQUE KEY uk_tch_sample_version (sample_id, version_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='样例固化版本';


-- 28. 样例条目（命题/关系/解释）
CREATE TABLE IF NOT EXISTS tch_sample_item (
  item_id BIGINT NOT NULL AUTO_INCREMENT,
  sample_version_id BIGINT NOT NULL,
  item_type CHAR(1) NOT NULL COMMENT 'P 命题 / R 关系',
  seq_no INT NOT NULL COMMENT '命题/关系各自按 item_type 从 1 连续编号；关系 from_seq/to_seq 引用命题 seq_no',
  char_start INT NULL,
  char_end INT NULL,
  label_l1 VARCHAR(8) NULL,
  label_l2 VARCHAR(8) NULL,
  rel_type VARCHAR(2) NULL,
  from_seq VARCHAR(32) NULL COMMENT '关系起点序号或集合/嵌套表达式，如 1、{1,2}、J(4,5)',
  to_seq VARCHAR(32) NULL COMMENT '关系终点序号或集合/嵌套表达式',
  explanation TEXT NULL COMMENT '教师解释说明',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (item_id),
  KEY idx_tch_sample_item (sample_version_id, seq_no),
  CONSTRAINT ck_tch_sample_item_type CHECK (item_type IN ('P','R'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='样例条目';


-- 29. 练习发布记录（feedback_policy 决定学生可见范围）
CREATE TABLE IF NOT EXISTS tch_exercise (
  exercise_id BIGINT NOT NULL AUTO_INCREMENT,
  sample_version_id BIGINT NOT NULL,
  title VARCHAR(128) NOT NULL COMMENT '练习标题',
  open_at DATETIME(3) NOT NULL COMMENT '开放时间',
  close_at DATETIME(3) NOT NULL COMMENT '截止时间，须晚于 open_at',
  max_attempts TINYINT NOT NULL DEFAULT 1 COMMENT '可重作次数上限，1 表示只允许一次',
  feedback_policy CHAR(2) NOT NULL DEFAULT 'N1' COMMENT '第1位 N不开放/S仅统计/F完整；第2位 1提交后/2截止后',
  published_by BIGINT NULL COMMENT '发布人 user_id；草稿为空',
  published_at DATETIME(3) NULL COMMENT '发布时间；为空表示尚未发布',
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT草稿(0)/PUBLISHED已发布(1)/WITHDRAWN已撤回(2)/CLOSED已结束(3)',
  source_exercise_id BIGINT NULL COMMENT '针对性练习的来源练习',
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (exercise_id),
  KEY idx_tch_exercise_sample (sample_version_id),
  KEY idx_tch_exercise_source (source_exercise_id),
  CONSTRAINT ck_tch_exercise_policy CHECK (feedback_policy IN ('N1','N2','S1','S2','F1','F2')),
  CONSTRAINT ck_tch_exercise_status CHECK (status IN ('DRAFT','PUBLISHED','WITHDRAWN','CLOSED')),
  CONSTRAINT ck_tch_exercise_time CHECK (close_at > open_at),
  CONSTRAINT ck_tch_exercise_attempts CHECK (max_attempts >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='练习发布记录';


-- 30. 发布对象与结果（失败必须给出原因）
CREATE TABLE IF NOT EXISTS tch_exercise_target (
  target_id BIGINT NOT NULL AUTO_INCREMENT,
  exercise_id BIGINT NOT NULL,
  target_type CHAR(1) NOT NULL COMMENT 'C 班级 / S 学生',
  class_id BIGINT NULL,
  student_id BIGINT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUBMITTED/CLOSED/FAILED',
  fail_reason VARCHAR(200) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (target_id),
  KEY idx_tch_target_exercise (exercise_id),
  KEY idx_tch_target_class (class_id),
  CONSTRAINT ck_tch_target_type CHECK (target_type IN ('C','S')),
  CONSTRAINT ck_tch_target_status CHECK (status IN ('PENDING','SUBMITTED','CLOSED','FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='发布对象与结果';


-- 31. 作答（按 attempt_no 多轮保存）
CREATE TABLE IF NOT EXISTS tch_answer (
  answer_id BIGINT NOT NULL AUTO_INCREMENT,
  exercise_id BIGINT NOT NULL,
  student_id BIGINT NOT NULL,
  attempt_no INT NOT NULL DEFAULT 1,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT草稿(0)/SUBMITTED已提交(1)/TIMEOUT超时(2)/LOCKED已锁定(3)',
  completeness DECIMAL(5,2) NULL COMMENT '完整度(%)，0-100',
  submitted_at DATETIME(3) NULL,
  view_count INT NOT NULL DEFAULT 0 COMMENT '查看比对结果次数',
  last_viewed_at DATETIME(3) NULL COMMENT '最近一次查看比对结果时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (answer_id),
  UNIQUE KEY uk_ex_stu_attempt (exercise_id, student_id, attempt_no),
  CONSTRAINT ck_tch_answer_status CHECK (status IN ('DRAFT','SUBMITTED','TIMEOUT','LOCKED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学生作答';


-- 32. 作答条目
CREATE TABLE IF NOT EXISTS tch_answer_item (
  answer_item_id BIGINT NOT NULL AUTO_INCREMENT,
  answer_id BIGINT NOT NULL,
  item_type CHAR(1) NOT NULL COMMENT 'P 命题 / R 关系',
  seq_no INT NOT NULL COMMENT '按 item_type 独立编号（P/R 各自从 1 连续），同一作答同类型唯一',
  char_start INT NULL,
  char_end INT NULL,
  label_l1 VARCHAR(8) NULL,
  label_l2 VARCHAR(8) NULL,
  rel_type CHAR(1) NULL COMMENT 'S/A/J/M/I',
  from_seq VARCHAR(32) NULL COMMENT '关系起点序号或集合/嵌套表达式',
  to_seq VARCHAR(32) NULL COMMENT '关系终点序号或集合/嵌套表达式',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (answer_item_id),
  UNIQUE KEY uk_tch_answer_item (answer_id, item_type, seq_no),
  CONSTRAINT ck_tch_answer_item_type CHECK (item_type IN ('P','R'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='作答条目';


-- 33. 比对汇总（prop_counts {OK,MI,MU,LD,RD} / rel_counts {RM,RX,RT,RR}）
CREATE TABLE IF NOT EXISTS tch_comparison (
  comparison_id BIGINT NOT NULL AUTO_INCREMENT,
  answer_id BIGINT NOT NULL,
  sample_version_id BIGINT NULL,
  prop_counts JSON NULL COMMENT '{OK,MI,MU,LD,RD}',
  rel_counts JSON NULL COMMENT '{RM,RX,RT,RR}',
  computed_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (comparison_id),
  UNIQUE KEY uk_tch_comparison_answer (answer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='比对汇总';


-- 34. 逐条比对结论
CREATE TABLE IF NOT EXISTS tch_comparison_item (
  cmp_item_id BIGINT NOT NULL AUTO_INCREMENT,
  comparison_id BIGINT NOT NULL,
  item_type CHAR(1) NOT NULL COMMENT 'P 命题 / R 关系',
  answer_ref VARCHAR(64) NULL,
  key_ref VARCHAR(64) NULL,
  conclusion VARCHAR(8) NOT NULL COMMENT 'OK/MI/MU/LD/RD/RM/RX/RT/RR',
  explanation_ref VARCHAR(64) NULL COMMENT '样例解释引用，空表示无解释',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (cmp_item_id),
  KEY idx_tch_cmp_item (comparison_id, item_type),
  CONSTRAINT ck_tch_cmp_type CHECK (item_type IN ('P','R')),
  CONSTRAINT ck_tch_cmp_conclusion CHECK (conclusion IN ('OK','MI','MU','LD','RD','RM','RX','RT','RR'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='逐条比对结论';


-- 35. 跟进练习与薄弱点
CREATE TABLE IF NOT EXISTS tch_followup (
  followup_id BIGINT NOT NULL AUTO_INCREMENT,
  source_exercise_id BIGINT NOT NULL,
  new_exercise_id BIGINT NOT NULL COMMENT '由此派生的针对性练习 exercise_id',
  weak_point_type CHAR(1) NOT NULL COMMENT 'L 标签 / R 关系类型',
  weak_point_code VARCHAR(16) NOT NULL COMMENT '薄弱点代码，如 SM-C 或 M',
  target_scope VARCHAR(256) NULL COMMENT '目标对象摘要，便于列表显示',
  created_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (followup_id),
  KEY idx_tch_followup_source (source_exercise_id),
  KEY idx_tch_followup_new (new_exercise_id),
  CONSTRAINT ck_tch_followup_weak_type CHECK (weak_point_type IN ('L','R'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='跟进练习与薄弱点';


-- 36. 班级学情报表快照（只读）
CREATE TABLE IF NOT EXISTS tch_report (
  report_id BIGINT NOT NULL AUTO_INCREMENT,
  class_id BIGINT NOT NULL,
  exercise_scope VARCHAR(200) NULL,
  stat_time DATETIME(3) NOT NULL,
  metric_snapshot JSON NULL COMMENT '冻结统计时点的口径与数值',
  generated_by BIGINT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (report_id),
  KEY idx_tch_report_class (class_id, stat_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='班级学情报表快照';


-- 37. 用户凭证与登录锁定（认证域 Owner: D；与 sys_user 1:1，不进入用户列表查询）
CREATE TABLE IF NOT EXISTS sys_user_credential (
  user_id BIGINT NOT NULL COMMENT '用户ID，对应 sys_user.user_id',
  password_hash VARCHAR(255) NOT NULL COMMENT '口令不可逆哈希',
  hash_algorithm VARCHAR(20) NOT NULL DEFAULT 'BCrypt' COMMENT '哈希算法标识',
  failed_login_attempts INT NOT NULL DEFAULT 0 COMMENT '连续登录失败次数',
  locked_until DATETIME(3) NULL COMMENT '锁定截止时间，空表示未锁定',
  must_change_password TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否要求首次登录改密',
  password_changed_at DATETIME(3) NULL COMMENT '最近改密时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (user_id),
  CONSTRAINT ck_sys_user_credential_attempts CHECK (failed_login_attempts >= 0),
  CONSTRAINT ck_sys_user_credential_change CHECK (must_change_password IN (0,1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户凭证';


SET FOREIGN_KEY_CHECKS = 1;
