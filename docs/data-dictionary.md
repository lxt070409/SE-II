# 数据字典

Owner：C。字段随 `backend/src/main/resources/db/schema.sql` 的 schema v1 同步维护，M1 前补齐四域聚合与枚举。

| 聚合 | Owner | 关键表 |
| --- | --- | --- |
| 任务与资源 | A | task、document、label_config、assignment、user、class |
| 标注 | B | segment_version、proposition、relation、submission_round |
| 裁定与成果 | C | adjudication_decision、freeze_snapshot、export_record、quality_stat |
| 教学 | D | teach_answer、exercise、student_submission、compare_report |
