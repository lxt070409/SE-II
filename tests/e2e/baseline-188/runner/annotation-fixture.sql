-- 仅在一次性 MySQL 8 验收库导入 schema.sql 和 seed.sql 后运行。每次生成新的文书。未分配裁定者使用种子裁定者的演示凭证。
SET NAMES utf8mb4;
START TRANSACTION;
INSERT INTO sys_user(login_name,display_name,user_type,status)
SELECT 'edge_judge_other','未分配裁定者','J','ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM sys_user WHERE login_name='edge_judge_other');
SET @other=(SELECT user_id FROM sys_user WHERE login_name='edge_judge_other');
INSERT IGNORE INTO sys_user_role(user_id,role_code,granted_by) VALUES (@other,'ADJUDICATOR',1);
INSERT IGNORE INTO sys_user_credential(user_id,password_hash)
SELECT @other,password_hash FROM sys_user_credential WHERE user_id=3;
INSERT INTO res_task(title,cause,status,guide_version,label_snapshot)
VALUES ('M5 标注验收','买卖合同','ACTIVE','GUIDE-2026.1',
'{"labels":[{"code":"SF","displayName":"个别事实判断","category":"PROPOSITION","level":1,"sortNo":1},{"code":"GF","displayName":"一般事实判断","category":"PROPOSITION","level":1,"sortNo":2},{"code":"GM","displayName":"一般规范","category":"PROPOSITION","level":1,"sortNo":3},{"code":"GM-L","displayName":"法律条文","category":"PROPOSITION","level":2,"parentCode":"GM","sortNo":4}]}');
SET @t=LAST_INSERT_ID();
UPDATE res_task SET title=CONCAT('M5 标注验收-',@t) WHERE task_id=@t;
SET @txt='甲称“已付；未欠”。乙出示收据。法院确认已支付。';
INSERT INTO res_document(task_id,case_no,source_format,text_snapshot,extract_status,char_start,char_end)
VALUES (@t,concat('标验-',@t,'-主'),'TXT',@txt,'CONFIRMED',0,24),
       (@t,concat('标验-',@t,'-A'),'TXT',@txt,'CONFIRMED',0,24),
       (@t,concat('标验-',@t,'-M'),'TXT',@txt,'CONFIRMED',0,24),
       (@t,concat('标验-',@t,'-UTF'),'TXT','甲😀。','CONFIRMED',0,4);
INSERT INTO res_assignment(task_id,doc_id,assignee_id,assignment_role)
SELECT @t,doc_id,u.id,IF(u.id=3,'ADJUDICATOR','ANNOTATOR')
FROM res_document CROSS JOIN (SELECT 2 id UNION ALL SELECT 6 UNION ALL SELECT 3) u WHERE task_id=@t;
COMMIT;
SELECT @t,doc_id,case_no FROM res_document WHERE task_id=@t ORDER BY doc_id;
