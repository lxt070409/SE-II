-- seed v1 · 本地联调与 CI 初始化
-- 仅用于开发/演示；不包含口令，登录由前端 MSW mock（M0）或 D 的真实认证（M1，写 sys_user_credential）提供。
-- 幂等：全部使用 INSERT IGNORE，可重复执行。

SET NAMES utf8mb4;

-- 用户（6 人：管理员、2 名标注员、裁定者、教师、学生）
INSERT IGNORE INTO sys_user (user_id, login_name, display_name, user_type, status) VALUES
  (1, 'admin', '系统管理员', 'A', 'ACTIVE'),
  (2, 'annotator', '标注员甲', 'N', 'ACTIVE'),
  (3, 'adjudicator', '裁定者', 'J', 'ACTIVE'),
  (4, 'teacher', '教师', 'T', 'ACTIVE'),
  (5, 'student', '学生甲', 'S', 'ACTIVE'),
  (6, 'annotator2', '标注员乙', 'N', 'ACTIVE');

-- 角色
INSERT IGNORE INTO sys_user_role (user_role_id, user_id, role_code, granted_by, scope_note) VALUES
  (1, 1, 'ADMIN', 1, '系统管理员'),
  (2, 2, 'ANNOTATOR', 1, '标注员'),
  (3, 3, 'ADJUDICATOR', 1, '裁定者'),
  (4, 4, 'TEACHER', 1, '教师'),
  (5, 5, 'STUDENT', 1, '学生'),
  (6, 6, 'ANNOTATOR', 1, '标注员');

-- 班级与成员
INSERT IGNORE INTO tch_class (class_id, class_name, teacher_id, term, description) VALUES
  (1, '法学论证训练 2026 秋', 4, '2026-2027-1', 'M0 演示班级');
INSERT IGNORE INTO tch_class_member (member_id, class_id, student_id) VALUES
  (1, 1, 5);

-- 任务（1 个进行中任务）
INSERT IGNORE INTO res_task (task_id, task_no, title, cause, description, status, guide_version, label_snapshot, start_at, end_at, created_by) VALUES
  (1, 'TASK-20261213-01', '买卖合同违约论证标注', '买卖合同纠纷', 'M0 演示任务', 'ACTIVE', 'GUIDE-2026.1',
   JSON_OBJECT('guideVersion', 'GUIDE-2026.1', 'codes', JSON_ARRAY('SF','GF','SM','SM-C','GM','GM-L','GM-I','GM-U','GM-M','GM-O','IS','AS','SS','JG','JD','Non-O')),
   '2026-12-01 09:00:00.000', '2026-12-31 23:59:59.000', 1);

-- 文书（2 份，已确认提取）
INSERT IGNORE INTO res_document (doc_id, task_id, case_no, cause, court, doc_version, source_format, raw_file_name, raw_file_path, file_size, text_snapshot, extract_status, char_start, char_end, extract_confidence, finalized_at, created_by) VALUES
  (1, 1, '(2026)京0105民初1001号', '买卖合同纠纷', '北京市朝阳区人民法院', 'V1', 'TXT', 'case-1001.txt', 'seed/case-1001.txt', 256,
   '本院认为，被告未按约交付货物，已构成违约。根据《中华人民共和国民法典》第五百七十七条，被告应承担继续履行、采取补救措施或者赔偿损失等违约责任。',
   'CONFIRMED', 0, 71, 0.9800, '2026-12-02 10:00:00.000', 1),
  (2, 1, '(2026)京0105民初1002号', '技术服务合同纠纷', '北京市朝阳区人民法院', 'V1', 'TXT', 'case-1002.txt', 'seed/case-1002.txt', 240,
   '本院认为，双方签订的技术服务合同合法有效。原告已履行主要义务，被告以资金困难为由拒绝支付服务费，缺乏法律依据。',
   'CONFIRMED', 0, 55, 0.9500, '2026-12-02 10:05:00.000', 1);

-- 标签配置（两级；GM 二级必选；SM-C 为合同及合同解释；显示名口径见 SRS 表 93 与 BR-B06）
INSERT IGNORE INTO res_label_config (label_config_id, task_id, code, display_name, level, parent_code, category, sort_no) VALUES
  (1, 1, 'SF', '个别事实判断', 1, NULL, 'PROPOSITION', 10),
  (2, 1, 'GF', '一般事实判断', 1, NULL, 'PROPOSITION', 20),
  (3, 1, 'SM', '实质理由', 1, NULL, 'PROPOSITION', 30),
  (4, 1, 'SM-C', '合同及合同解释', 2, 'SM', 'PROPOSITION', 31),
  (5, 1, 'GM', '形式理由', 1, NULL, 'PROPOSITION', 40),
  (6, 1, 'GM-L', '法律条文', 2, 'GM', 'PROPOSITION', 41),
  (7, 1, 'GM-I', '法律解释', 2, 'GM', 'PROPOSITION', 42),
  (8, 1, 'GM-U', '习惯与行业惯例', 2, 'GM', 'PROPOSITION', 43),
  (9, 1, 'GM-M', '道德与价值观念', 2, 'GM', 'PROPOSITION', 44),
  (10, 1, 'GM-O', '其他', 2, 'GM', 'PROPOSITION', 45),
  (11, 1, 'IS', '争议焦点', 1, NULL, 'NON_PROPOSITION', 50),
  (12, 1, 'AS', '主张', 1, NULL, 'NON_PROPOSITION', 51),
  (13, 1, 'SS', '支持性陈述', 1, NULL, 'NON_PROPOSITION', 52),
  (14, 1, 'JG', '裁判结论', 1, NULL, 'NON_PROPOSITION', 53),
  (15, 1, 'JD', '裁判理由说明', 1, NULL, 'NON_PROPOSITION', 54),
  (16, 1, 'Non-O', '其他非论证单元', 1, NULL, 'NON_PROPOSITION', 55);

-- 分配（每份文书 2 名标注员 + 1 名裁定责任人）
INSERT IGNORE INTO res_assignment (assignment_id, task_id, doc_id, assignee_id, assignment_role, assigned_by, assigned_at) VALUES
  (1, 1, 1, 2, 'ANNOTATOR', 1, '2026-12-02 11:00:00.000'),
  (2, 1, 1, 6, 'ANNOTATOR', 1, '2026-12-02 11:00:00.000'),
  (3, 1, 1, 3, 'ADJUDICATOR', 1, '2026-12-02 11:00:00.000'),
  (4, 1, 2, 2, 'ANNOTATOR', 1, '2026-12-02 11:00:00.000'),
  (5, 1, 2, 6, 'ANNOTATOR', 1, '2026-12-02 11:00:00.000'),
  (6, 1, 2, 3, 'ADJUDICATOR', 1, '2026-12-02 11:00:00.000');
