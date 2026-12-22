# M4 导出与质量统计（C 域）实现记录

- 日期：2026-12-22
- 对象：成员 C
- 分支：`feat-c-uc17-18-export-stats`（基于 `develop` @ `b5021af`）
- 范围：UC-17 导出、UC-18 质量统计

## 一、接口

| operationId | 方法与路径 | 角色 | 说明 |
| --- | --- | --- | --- |
| export.create | `POST /documents/{docId}/exports` | ADMIN、ADJUDICATOR（本人负责文书） | 创建导出任务并同步生成产物，返回 `ExportTaskVO` |
| export.get | `GET /exports/{exportId}` | 同上 | 查询导出记录 `ExportRecordVO`（DONE 时含 fileUrl/fileSize/sha256） |
| export.download | `GET /exports/{exportId}/file` | 同上 | **本次新增**：返回产物字节流；`Content-Disposition: attachment; filename*=UTF-8''<URL 编码文件名>` |
| quality.stats | `GET /quality/stats` | 同上 | 质量统计 `QualityStatsVO` |

- `export.download` 补入 `contracts/openapi.yaml`（x-owner C，x-uc UC-17），对应前端 mock 的 `GET /api/v1/exports/{id}/file`；需 Bearer，不提供匿名下载链接。
- 权限：ADMIN 可见全部；ADJUDICATOR 仅本人担任裁定责任人的文书，越权 1002；其余角色 1002。不新增错误码（沿用 4002 / 9002 / 9003 / 1002）。

## 二、已确认决策

1. **只读冻结版本**：导出与统计只从 `res_freeze_snapshot` 读取（`FrozenSnapshotQueryService`），未冻结文书返回 4002。
2. **scope 仅 DOCUMENT**：契约默认 DOCUMENT；传 TASK/STAT 等其它值返回 9002（错误信息「当前仅支持 DOCUMENT 范围的单文书导出」）；批量导出与统计报表导出留待后续按设计 7.7 补齐契约后落地。
3. **六格式产物**：
   - 单格式导出该格式本身（小写扩展名）；多格式或含 ZIP 时打成 zip。
   - ZIP 含 `export.json`、`propositions.xlsx`，`includeRelationDiagram` 为真时另含 `argument-diagram.svg / .png / .jpg`（SVG 可选文字；PNG/JPG 2 倍分辨率、JPG q92）。
   - JSON 含 doc_id、case_no、guide_version、frozen_at、propositions[]、relations[]；XLSX 三 sheet（命题列表、标签明细、关系矩阵，首行冻结、列宽自适应、区间拆「起—止」两列）。
4. **命名**：默认 `任务编号_文书编号_版本_导出时间`，案号剔除非法字符并截 80；重名自动追加 `_01`、`_02`…；用户传 `fileName` 时校验并按其命名。
5. **导出记录不可改删**：`res_export_log` 只追加，完成后写 file_path、file_size、sha256、exported_at、expires_at；失败写 failure_reason，状态 PENDING→RUNNING→DONE/FAILED。
6. **质量统计口径**：按 任务×文书×版本 从提交快照构建对齐轮，再聚合为 DOC / TASK / ANNOTATOR 三维度：
   - 命题一致率 = ΣOK / Σ(OK+MI+MU+LD+RD)；关系一致率 = 无 RM/RX/RT/RR 的应比对关系数占比；同分、完全一致文书数、分歧分布与样本量一并给出。
   - 样本量 < 10 或 total 为 0 时 `comparable=false`，百分比字段为 null（前端不展示百分比）；否则保留两位小数。
   - 统计结果落 `res_quality_stat`（每次调用增量重算写入），`computedAt` 为统计时点；`from` / `to` 按定稿时间过滤（左闭右开）；教学数据排除。
7. **文件存储**：`xilitai.storage.export-dir: ${EXPORT_STORAGE_DIR:./data/exports}`，默认本地目录，导出文件落盘为 `export-<id>.<ext>`。

## 三、测试

- 新增 `ExportServiceTest`（9 项）与 `QualityStatServiceTest`（7 项），覆盖创建/六格式/权限/重名/下载/统计三维度/样本不足/日期过滤等。
- 全量 `mvn test`：43 类 299 tests，全部通过（含 `XILITAI_DB_IT=1` 的 7 个门控类 41 项真库测试，skipped=0）。
- 契约门禁：`check_openapi.py` → 53 paths / 67 operations / 692 refs resolved；`check_error_codes.py` 52 码通过；`check_mapper_sql.py` 通过；`check_security.py` 通过；`check_db_it_executed.py` 通过。
