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

-- 角色（admin 兼任 ANNOTATOR：设计 8.1「同一账号可兼任角色，登录时先选本次进入角色」的演示数据，
-- 用于验证 mock 与 JWT 两条通道的激活角色收口；见 docs/decisions/2026-12-16-A-M2-auth-convergence-and-ci-gate.md）
INSERT IGNORE INTO sys_user_role (user_role_id, user_id, role_code, granted_by, scope_note) VALUES
  (1, 1, 'ADMIN', 1, '系统管理员'),
  (2, 2, 'ANNOTATOR', 1, '标注员'),
  (3, 3, 'ADJUDICATOR', 1, '裁定者'),
  (4, 4, 'TEACHER', 1, '教师'),
  (5, 5, 'STUDENT', 1, '学生'),
  (6, 6, 'ANNOTATOR', 1, '标注员'),
  (7, 1, 'ANNOTATOR', 1, '管理员兼任标注员（M2 激活角色演示）');

-- 凭证（BCrypt cost=10 散列；演示账号与口令见 docs/decisions/2026-12-15-A-demo-accounts-and-doc-baseline.md，
-- 真实登录与 MSW mock 使用同一套账号，便于关闭 mock 后继续演示）
INSERT IGNORE INTO sys_user_credential (user_id, password_hash) VALUES
  (1, '$2a$10$82agWg5tz6H8ijqcZWx7kujcoquoP/NEKrCjxvogEVAdst4CaDF0G'), -- admin / admin123
  (2, '$2a$10$LJzA7sjwolvS53c1V2EgwOQURjsN5exnuIsdDvgxfWqITU4QINHba'), -- annotator / annotator123
  (3, '$2a$10$wCY1jwKCoaTURPj0juIpV.twU/5usob0WXKgAq42FdMVnDkSq7WqO'), -- adjudicator / adjudicator123
  (4, '$2a$10$WwhDMwS/a/1wnKbZcRSie.IWvq/ANPMTMYZUjw2g/6FogZdhvHBxq'), -- teacher / teacher123
  (5, '$2a$10$2K993HhbGciw1dwpDlkjJehzkKbr89yP/N/CVPO.Gl5nQGa/EEcIq'), -- student / student123
  (6, '$2a$10$A5ZxtfWNRzIsLrfB9OoyDuzq.ar2IGq3TH/7.EJDkRE.i7KTsv5dy'); -- annotator2 / annotator2pass

-- 班级与成员
INSERT IGNORE INTO tch_class (class_id, class_name, teacher_id, term, description) VALUES
  (1, '法学论证训练 2026 秋', 4, '2026-2027-1', 'M0 演示班级');
INSERT IGNORE INTO tch_class_member (member_id, class_id, student_id) VALUES
  (1, 1, 5);

-- 标注指南版本登记（res_guide）
-- schema.sql 对 res_guide 的注释是「启动时校验 guide_version 存在」，TaskService#create 与
-- #setLabels 已按此校验；因此凡被 res_task / tch_sample_version / res_annotation_draft
-- 引用的 guide_version 都必须在此登记，否则演示数据建不出任务。
-- file_name / file_path / file_hash 留空：指南正文目前内置于前端 GuideDrawer.vue（16 码，SRS 表 93），
-- 尚无独立指南文件可落盘，登记版本口径即可。
INSERT IGNORE INTO res_guide (guide_id, guide_version, file_name, file_path, file_hash, note, published_at, created_by) VALUES
  (1, 'GUIDE-2026.1', NULL, NULL, NULL,
   '标注任务基线指南；res_task(1).guide_version 与 label_snapshot 的 16 个标签码取自该版本（UC-01/UC-05）',
   '2026-12-01 09:00:00.000', 1),
  (2, 'v1.2', NULL, NULL, NULL,
   '教学域样例基线指南；tch_sample_version(1).guide_version 使用该版本（UC-19）',
   '2026-12-10 10:00:00.000', 4);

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

-- ============================================================
-- 教学域演示数据（D，UC-19~23）
-- 场景：教师(4)制作样例→发布练习给班级(1)/学生(5)→学生(5)作答并比对
-- ============================================================

-- 样例（已固化，来源自编 A）
INSERT IGNORE INTO tch_sample (sample_id, title, source_type, source_doc_id, status, latest_version_no, created_by) VALUES
  (1, '合同解除权行使示例', 'A', NULL, 'SOLIDIFIED', 1, 4);

-- 样例版本（已固化，指南 v1.2）
INSERT IGNORE INTO tch_sample_version (sample_version_id, sample_id, version_no, guide_version, text_snapshot, frozen_by, frozen_at, ref_count) VALUES
  (1, 1, 1, 'v1.2', '原告主张被告迟延履行主要债务，经催告后在合理期限内仍未履行，故请求解除合同。被告辩称其已履行主要义务，迟延部分不影响合同目的实现。法院认为，被告迟延履行构成根本违约，支持原告解除合同的请求。此外，被告在庭审中未能提供充分证据证明其曾就迟延履行作出合理说明，亦未证明迟延履行系因不可归责于其自身的事由所致，故其抗辩意见不足以阻却合同解除权的行使。综合全案事实与法律规定，原告的诉讼请求具有事实和法律依据，依法应予支持。', 4, '2026-12-10 10:00:00.000', 1);

-- 样例条目（4 命题 + 2 关系；P、R 各自从 1 编号）
INSERT IGNORE INTO tch_sample_item (item_id, sample_version_id, item_type, seq_no, char_start, char_end, label_l1, label_l2, rel_type, from_seq, to_seq, explanation) VALUES
  (1, 1, 'P', 1, 0, 24, 'AS', NULL, NULL, NULL, NULL, '原告主张解除合同，属主张类命题'),
  (2, 1, 'P', 2, 25, 49, 'SF', NULL, NULL, NULL, NULL, '被告迟延履行的事实判断'),
  (3, 1, 'P', 3, 50, 74, 'SM', 'SM-C', NULL, NULL, NULL, '合同解除权的实质理由'),
  (4, 1, 'P', 4, 75, 95, 'JG', NULL, NULL, NULL, NULL, '法院支持解除的裁判结论'),
  (5, 1, 'R', 1, NULL, NULL, NULL, NULL, 'S', '2', '1', '事实支持主张'),
  (6, 1, 'R', 2, NULL, NULL, NULL, NULL, 'S', '3', '4', '理由支持结论');

-- 练习（已发布，反馈策略 F1：提交后完整展示）
INSERT IGNORE INTO tch_exercise (exercise_id, sample_version_id, title, open_at, close_at, max_attempts, feedback_policy, published_by, published_at, status) VALUES
  (1, 1, '合同解除权练习', '2026-12-10 08:00:00.000', '2026-12-20 23:59:59.000', 3, 'F1', 4, '2026-12-10 09:00:00.000', 'PUBLISHED');

-- 练习对象（班级 1 全体 + 学生 5）
INSERT IGNORE INTO tch_exercise_target (target_id, exercise_id, target_type, class_id, student_id, status) VALUES
  (1, 1, 'C', 1, NULL, 'PENDING'),
  (2, 1, 'S', NULL, 5, 'PENDING');

-- 作答（学生 5 已提交，第 1 轮）
INSERT IGNORE INTO tch_answer (answer_id, exercise_id, student_id, attempt_no, status, completeness, submitted_at, view_count, last_viewed_at) VALUES
  (1, 1, 5, 1, 'SUBMITTED', 75.00, '2026-12-11 14:30:00.000', 1, '2026-12-11 14:35:00.000');

-- 作答明细（学生切分 3 命题 + 1 关系，其中漏了命题4、关系2，命题3 标签误标；完整度 3/4=75.00）
INSERT IGNORE INTO tch_answer_item (answer_item_id, answer_id, item_type, seq_no, char_start, char_end, label_l1, label_l2, rel_type, from_seq, to_seq) VALUES
  (1, 1, 'P', 1, 0, 24, 'AS', NULL, NULL, NULL, NULL),
  (2, 1, 'P', 2, 25, 49, 'SF', NULL, NULL, NULL, NULL),
  (3, 1, 'P', 3, 50, 74, 'GM', NULL, NULL, NULL, NULL),
  (4, 1, 'R', 1, NULL, NULL, NULL, NULL, 'S', '2', '1');

-- 比对结果（学生 5 第 1 轮 vs 样例版本 1）
INSERT IGNORE INTO tch_comparison (comparison_id, answer_id, sample_version_id, prop_counts, rel_counts, computed_at) VALUES
  (1, 1, 1, '{"OK":2,"MI":1,"MU":0,"LD":1,"RD":0}', '{"RM":1,"RX":0,"RT":0,"RR":0}', '2026-12-11 14:30:05.000');

-- 比对条目
INSERT IGNORE INTO tch_comparison_item (cmp_item_id, comparison_id, item_type, answer_ref, key_ref, conclusion, explanation_ref) VALUES
  (1, 1, 'P', '1', '1', 'OK', '1'),
  (2, 1, 'P', '2', '2', 'OK', '2'),
  (3, 1, 'P', '3', '3', 'LD', '3'),
  (4, 1, 'P', NULL, '4', 'MI', '4'),
  (5, 1, 'R', NULL, '2', 'RM', NULL);

-- ============================================================
-- A 域验收数据（A，UC-01~04）——草稿任务 + 未确认文书
-- 场景：task2 为 DRAFT 草稿（含默认 16 标签但零文书零分配），
--       用于「发布前缺失」「标签编辑」「导入文书」「未确认禁止分配」等断言；
--       doc3 为 PENDING 未确认文书，用于「确认提取」「重复导入」「越界」断言。
-- ============================================================

-- 草稿任务（不占任务号；task_no 为 NULL）
INSERT IGNORE INTO res_task (task_id, task_no, title, cause, description, status, guide_version, label_snapshot, start_at, end_at, created_by) VALUES
  (2, NULL, 'A 域验收草稿任务', '买卖合同纠纷', 'A 域 188 基线验收用草稿任务（DRAFT）', 'DRAFT', 'GUIDE-2026.1',
   JSON_OBJECT('guideVersion', 'GUIDE-2026.1', 'codes', JSON_ARRAY('SF','GF','SM','SM-C','GM','GM-L','GM-I','GM-U','GM-M','GM-O','IS','AS','SS','JG','JD','Non-O')),
   '2026-12-01 09:00:00.000', '2026-12-31 23:59:59.000', 1);

-- task2 的默认 16 条标签（对齐 create() 的 insertDefaultLabels 口径）
INSERT IGNORE INTO res_label_config (label_config_id, task_id, code, display_name, level, parent_code, category, sort_no) VALUES
  (17, 2, 'SF', '个别事实判断', 1, NULL, 'PROPOSITION', 10),
  (18, 2, 'GF', '一般事实判断', 1, NULL, 'PROPOSITION', 20),
  (19, 2, 'SM', '实质理由', 1, NULL, 'PROPOSITION', 30),
  (20, 2, 'SM-C', '合同及合同解释', 2, 'SM', 'PROPOSITION', 31),
  (21, 2, 'GM', '形式理由', 1, NULL, 'PROPOSITION', 40),
  (22, 2, 'GM-L', '法律条文', 2, 'GM', 'PROPOSITION', 41),
  (23, 2, 'GM-I', '法律解释', 2, 'GM', 'PROPOSITION', 42),
  (24, 2, 'GM-U', '习惯与行业惯例', 2, 'GM', 'PROPOSITION', 43),
  (25, 2, 'GM-M', '道德与价值观念', 2, 'GM', 'PROPOSITION', 44),
  (26, 2, 'GM-O', '其他', 2, 'GM', 'PROPOSITION', 45),
  (27, 2, 'IS', '争议焦点', 1, NULL, 'NON_PROPOSITION', 50),
  (28, 2, 'AS', '主张', 1, NULL, 'NON_PROPOSITION', 51),
  (29, 2, 'SS', '支持性陈述', 1, NULL, 'NON_PROPOSITION', 52),
  (30, 2, 'JG', '裁判结论', 1, NULL, 'NON_PROPOSITION', 53),
  (31, 2, 'JD', '裁判理由说明', 1, NULL, 'NON_PROPOSITION', 54),
  (32, 2, 'Non-O', '其他非论证单元', 1, NULL, 'NON_PROPOSITION', 55);

-- task2 下的一份未确认（PENDING）文书，用于确认提取/重复导入/越界断言
INSERT IGNORE INTO res_document (doc_id, task_id, case_no, cause, court, doc_version, source_format, raw_file_name, raw_file_path, file_size, text_snapshot, extract_status, char_start, char_end, extract_confidence, finalized_at, created_by) VALUES
  (3, 2, '(2026)京0105民初2001号', '买卖合同纠纷', '北京市朝阳区人民法院', 'V1', 'TXT', 'case-2001.txt', 'seed/case-2001.txt', 256,
   '本院认为，被告未按约支付货款，已构成违约。根据《中华人民共和国民法典》第五百七十九条，被告应承担继续履行、采取补救措施或者赔偿损失等违约责任。',
   'PENDING', 0, 71, 0.9800, NULL, 1);

-- ============================================================
-- task3（DRAFT 草稿任务，零文书）——A 域「发布前缺失/详情页签/默认标签」断言专用
-- 背景：task2 已被 B/C 域数据准备脚本发布为 ACTIVE（bc-data-prep2.spec.js），
--       A 域 B-026/027/041 需要「草稿任务」前置，故另建 task3 保持 DRAFT。
-- ============================================================
INSERT IGNORE INTO res_task (task_id, task_no, title, cause, description, status, guide_version, label_snapshot, start_at, end_at, created_by) VALUES
  (3, NULL, 'A 域验收草稿任务（零文书）', '买卖合同纠纷', 'A 域 188 基线验收用草稿任务（DRAFT，零文书）', 'DRAFT', 'GUIDE-2026.1',
   JSON_OBJECT('guideVersion', 'GUIDE-2026.1', 'codes', JSON_ARRAY('SF','GF','SM','SM-C','GM','GM-L','GM-I','GM-U','GM-M','GM-O','IS','AS','SS','JG','JD','Non-O')),
   '2026-12-01 09:00:00.000', '2026-12-31 23:59:59.000', 1);

-- task3 的默认 16 条标签
INSERT IGNORE INTO res_label_config (label_config_id, task_id, code, display_name, level, parent_code, category, sort_no) VALUES
  (33, 3, 'SF', '个别事实判断', 1, NULL, 'PROPOSITION', 10),
  (34, 3, 'GF', '一般事实判断', 1, NULL, 'PROPOSITION', 20),
  (35, 3, 'SM', '实质理由', 1, NULL, 'PROPOSITION', 30),
  (36, 3, 'SM-C', '合同及合同解释', 2, 'SM', 'PROPOSITION', 31),
  (37, 3, 'GM', '形式理由', 1, NULL, 'PROPOSITION', 40),
  (38, 3, 'GM-L', '法律条文', 2, 'GM', 'PROPOSITION', 41),
  (39, 3, 'GM-I', '法律解释', 2, 'GM', 'PROPOSITION', 42),
  (40, 3, 'GM-U', '习惯与行业惯例', 2, 'GM', 'PROPOSITION', 43),
  (41, 3, 'GM-M', '道德与价值观念', 2, 'GM', 'PROPOSITION', 44),
  (42, 3, 'GM-O', '其他', 2, 'GM', 'PROPOSITION', 45),
  (43, 3, 'IS', '争议焦点', 1, NULL, 'NON_PROPOSITION', 50),
  (44, 3, 'AS', '主张', 1, NULL, 'NON_PROPOSITION', 51),
  (45, 3, 'SS', '支持性陈述', 1, NULL, 'NON_PROPOSITION', 52),
  (46, 3, 'JG', '裁判结论', 1, NULL, 'NON_PROPOSITION', 53),
  (47, 3, 'JD', '裁判理由说明', 1, NULL, 'NON_PROPOSITION', 54),
  (48, 3, 'Non-O', '其他非论证单元', 1, NULL, 'NON_PROPOSITION', 55);
