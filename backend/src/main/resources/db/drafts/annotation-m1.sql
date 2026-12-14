-- B 域草案。C 评审后并入 schema.sql。依赖 A 的资源 ID，不创建跨域外键。
-- DATETIME(3) 使用项目东八区业务时间；对外转换为带时区的 ISO 8601。
SET NAMES utf8mb4;

-- 每名标注员每份文书有一份当前工作副本；version 是三个集合共享的 CAS 版本。
-- 保存时同一事务按 doc_id + annotator_id + version + DRAFT 条件递增版本并替换集合。
CREATE TABLE IF NOT EXISTS segment_version (
  segment_version_id BIGINT NOT NULL AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  doc_id BIGINT NOT NULL,
  assignment_id BIGINT NOT NULL,
  annotator_id BIGINT NOT NULL,
  uniform_text_version VARCHAR(64) NULL COMMENT '颗粒度统一前为空',
  guide_version VARCHAR(32) NOT NULL,
  round_type VARCHAR(16) NOT NULL,
  draft_status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
  version INT NOT NULL DEFAULT 0,
  segments_json JSON NOT NULL COMMENT '有序 [{id,charStart,charEnd}]；相对原文快照，UTF-16 左闭右开',
  created_by BIGINT NOT NULL,
  updated_by BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (segment_version_id),
  UNIQUE KEY uk_sv_doc_annotator (doc_id, annotator_id),
  KEY idx_sv_assignment (assignment_id),
  CONSTRAINT ck_sv_round CHECK (round_type IN ('PROPOSITION','RELATION')),
  CONSTRAINT ck_sv_status CHECK (draft_status IN ('DRAFT','SUBMITTED','FROZEN')),
  CONSTRAINT ck_sv_version CHECK (version >= 0),
  CONSTRAINT ck_sv_segments CHECK (JSON_TYPE(segments_json) = 'ARRAY')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='独立标注草稿及共享版本';

CREATE TABLE IF NOT EXISTS proposition (
  proposition_id BIGINT NOT NULL AUTO_INCREMENT,
  segment_version_id BIGINT NOT NULL,
  stable_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'API id，删除后不分配给其他命题',
  code VARCHAR(32) NOT NULL,
  segment_ref VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  proposition_text TEXT NOT NULL,
  label_code VARCHAR(32) NULL,
  sub_label_code VARCHAR(32) NULL,
  revoked_at DATETIME(3) NULL COMMENT '从当前草稿移除的时间',
  active_segment_ref VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin GENERATED ALWAYS AS
    (CASE WHEN revoked_at IS NULL THEN segment_ref END) STORED,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (proposition_id),
  UNIQUE KEY uk_prop_stable (segment_version_id, stable_id),
  UNIQUE KEY uk_prop_segment (segment_version_id, active_segment_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='命题与任务快照标签';

CREATE TABLE IF NOT EXISTS relation (
  relation_id BIGINT NOT NULL AUTO_INCREMENT,
  segment_version_id BIGINT NOT NULL,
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
  UNIQUE KEY uk_relation_stable (segment_version_id, stable_id),
  CONSTRAINT ck_relation_shape CHECK (
    (relation_type IN ('S','A','J','M') AND member_refs IS NULL
      AND from_kind IS NOT NULL AND from_kind IN ('PROPOSITION','RELATION') AND from_ref_id IS NOT NULL
      AND to_kind IS NOT NULL AND to_kind IN ('PROPOSITION','RELATION') AND to_ref_id IS NOT NULL
      AND NOT (from_kind = to_kind AND from_ref_id = to_ref_id))
    OR (relation_type = 'I' AND from_kind IS NULL AND from_ref_id IS NULL
      AND to_kind IS NULL AND to_ref_id IS NULL AND member_refs IS NOT NULL
      AND JSON_TYPE(member_refs) = 'ARRAY' AND JSON_LENGTH(member_refs) >= 2))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='嵌套有向关系及同一关系';

-- 提交事务保存完整快照并推进工作副本版本。撤回只变更状态与撤回时间，保留原快照。
CREATE TABLE IF NOT EXISTS submission_round (
  submission_id BIGINT NOT NULL AUTO_INCREMENT,
  segment_version_id BIGINT NOT NULL,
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
  UNIQUE KEY uk_submission_version (segment_version_id, version),
  UNIQUE KEY uk_submission_current (doc_id, annotator_id, current_round),
  KEY idx_submission_queue (task_id, doc_id, round_type, status),
  CONSTRAINT ck_submission_round CHECK (round_type IN ('PROPOSITION','RELATION')),
  CONSTRAINT ck_submission_version CHECK (version >= 0),
  CONSTRAINT ck_submission_status CHECK (status IN ('SUBMITTED','WITHDRAWN','IN_REVIEW','ADJUDICATED','SUPERSEDED')),
  CONSTRAINT ck_submission_withdrawal CHECK ((status = 'WITHDRAWN') = (withdrawn_at IS NOT NULL)),
  CONSTRAINT ck_submission_snapshot CHECK (JSON_TYPE(snapshot_json) = 'OBJECT'
    AND JSON_CONTAINS_PATH(snapshot_json, 'all', '$.textSnapshot', '$.charStart', '$.charEnd',
      '$.segments', '$.propositions', '$.relations'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标注提交快照与轮次历史';

-- TEMPTABLE 使视图不可更新。C 按当前裁定者分配的 task_id、doc_id、round_type、统一文本版本查询。
-- 可授予 C 此视图的 SELECT 权限。读提交快照而非活动草稿；撤回或被取代的记录不参与比对。
CREATE OR REPLACE ALGORITHM=TEMPTABLE VIEW v_annotation_submission AS
SELECT submission_id, task_id, doc_id, annotator_id, round_type, version, uniform_text_version,
       guide_version, submitted_at, status, snapshot_json
FROM submission_round
WHERE current_round IS NOT NULL;
