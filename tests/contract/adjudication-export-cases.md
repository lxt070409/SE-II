# C 域 UC-13~18 黑盒用例表

> 编写人：D（质量负责人，横向职责「各成员本域用例」覆盖 C 域）
> 依据：设计说明书 v1.5 第 7.3~7.8 节、3.3.5 提交与裁定表结构、契约 `contracts/openapi.yaml`
> 覆盖用例：UC-13 比对、UC-14 命题裁定、UC-15 关系裁定、UC-16 冻结、UC-17 导出、UC-18 质量统计
> 方法：等价类 / 边界值 / 判定表
 > 所有地址以 `/api/v1` 为前缀；错误码见 `ErrorCode.java`（40xx 裁定域已落地：4001 裁定不存在、4002 裁定状态不允许该操作，后者的 HTTP 状态为 409）

---

## UC-13 比对多版本标注（`adjudication.compare`，GET /documents/{docId}/comparison）

### 需求口径（7.3）
- 左侧原文带字符索引，右侧 N 个版本栏，同步滚动偏差 ≤1 行，版本栏可独立折叠。
- 系统**不自动判定差异**，只做「条目对齐」：按标签与区间相似度配对，未配对标「仅 A 有 / 仅 B 有」。
- 单版本也显示比对界面（无对照栏）；无提交时不进比对，返回「无提交，不可比对」。
- 8~10 页文书比对数据 3s 内返回，否则后台预生成快照。

### 等价类 / 边界用例

| 用例 | 输入 | 预期 | 验证入口 |
|---|---|---|---|
| CP-01 多版本比对正常 | 某文书有 ≥2 名标注员提交同轮（PROPOSITION）快照，round 缺省 | 200，`ComparisonVO`：versions 按提交顺序列出各版本；items 仅含 `conflict=true` 条目（includeUnchanged 缺省 false） | `AdjudicationService` 单测 + HTTP 集成 |
| CP-02 指定轮次 | round=2 且该文书存在第 2 轮 | 200，`round=2`；仅该轮有效提交参与比对 | 同上 |
| CP-03 includeUnchanged=true | includeUnchanged=true | 200，items 含冲突 + 一致条目，`conflict` 字段区分 | 同上 |
| CP-04 单版本比对 | 该文书仅 1 人提交 | 200，versions 长度 1，items 各版本取值一致、conflict=false | 同上 |
| CP-05 无提交比对（边界） | 该文书无人提交 | 200，data 为空比对结构或明确「无提交」标记；不得返回空 items 假装正常 | 同上 |
| CP-06 越权访问（等价类） | 非该文书裁定责任人调用 | 403 `Forbidden`（范围鉴权失败） | `SecurityService` + 集成 |
| CP-07 docId 不存在 | 传不存在的 docId | 404 `NotFound`（9003） | 集成 |
| CP-08 round 非法（边界） | round=0 或负数 | 400 `BadRequest`（9002） | 参数校验 |

### 判定表：比对「条目对齐」结论
（系统只做对齐，不判差异）

| 命题在各版本取值情况 | 配对结果 |
|---|---|
| 两版本标签（含二级）与区间均相同 | 对齐为同一 itemKey，`conflict=false` |
| 文本相同但区间不同 | 视为不同条目（区间决定位置），各归「仅某版本有」 |
| 仅 A 有、B 无 | 标「仅 A 有」 |
| 关系类型与端点集合均相同 | 对齐，`conflict=false` |

---

## UC-14 命题裁定（`adjudication.decide`，POST /documents/{docId}/adjudications，itemType=PROPOSITION）

### 需求口径（7.4）
四种结论：`SELECT_VERSION` / `CREATE_NEW` / `MERGE` / `EXCLUDE`，与契约 `decision` 枚举一致。

### 判定表：四种结论的系统行为与约束

| 结论 | 适用 | 系统行为 | 硬约束（违反即失败） |
|---|---|---|---|
| SELECT_VERSION | 某版本明显正确 | 复制该版本到最终版，记录 sourceVersionId | 不改原文范围；`sourceVersionId` 必填 |
| CREATE_NEW | 无可用版本 / 标签错但范围对 | 按 labelCode 写标签 | 不得改命题原文范围；记录原/新标签 |
| MERGE | 多版本各标同一处一部分 | 合并为 mergedText，按 char_start 重排全部序号，关系端点同步重映射 | 重排后校验无悬空、无自环、无重复，任一失败整体回滚 |
| EXCLUDE | 关系不成立 / 多标删除 | 从最终版剔除并记录原因 | 剔除后校验无悬空关系 |

### 等价类 / 边界用例

| 用例 | 输入 | 预期 | 验证入口 |
|---|---|---|---|
| DC-01 SELECT_VERSION 正常 | decision=SELECT_VERSION + sourceVersionId 有效 | 200，该条目最终版取该版本，`source_ref` 记录 | `AdjudicationServiceTest` |
| DC-02 SELECT_VERSION 缺 sourceVersionId（等价类） | decision=SELECT_VERSION 但 sourceVersionId 为空 | 400 `9002`（参数校验） | 同上 |
| DC-03 CREATE_NEW 正常 | decision=CREATE_NEW + labelCode | 200，写标签，原文范围不变 | 同上 |
| DC-04 MERGE 正常 | decision=MERGE + mergedText，多命题合并 | 200，重编号，关系端点重映射，`allDecided` 视剩余 | 同上 |
| DC-05 MERGE 导致悬空/自环（边界） | MERGE 后关系引用不存在的命题序号 | 命题轮合并本身不校验关系引用；进入关系轮或冻结时由关系裁定/冻结校验拦截，返回 400/3004（无效端点）或 409/4002（冻结前置条件不满足，列出悬空关系） | 同上 |
| DC-06 EXCLUDE 正常 | decision=EXCLUDE + comment | 200，剔除，无悬空关系 | 同上 |
| DC-07 EXCLUDE 后悬空（边界） | 剔除被关系引用的命题 | 命题轮剔除本身不校验关系引用；关系裁定阶段引用不存在命题返回 400/3004，冻结阶段仍存在悬空关系由冻结校验拦截为 409/4002 并列出悬空关系 | 同上 |
| DC-08 expectedRound 乐观锁 | expectedRound ≠ 当前轮次 | 409 `Conflict` | 同上 |
| DC-09 decisions 越界（边界） | decisions 空数组 / 超 200 条 | 400 `9002`（minItems=1，maxItems=200） | 参数校验 |
| DC-10 越权 | 非裁定责任人 | 403 | 集成 |

---

## UC-15 关系裁定（`adjudication.decide`，itemType=RELATION）

### 需求口径（7.5）
关系裁定复用 `decide` 接口，itemType=RELATION，用「新建 / 剔除」表达关系的增删。四类冲突：RM（缺失）、RX（多余）、RT（类型不一致）、RR（方向相反）。

### 判定表：四类冲突处理

| 冲突 | 识别 | 呈现 | 处理 |
|---|---|---|---|
| RM 缺失 | 一方有、另一方无 | 矩阵单元格一侧空 / 图虚线 | 新增或忽略（忽略须填理由） |
| RX 多余 | 同一端点对数量不一致 | 多余边标红 | 删除多余边 |
| RT 类型不一致 | 端点同、类型不同（S vs A） | 并列显示两种类型 | 选一种，另一种记分歧 |
| RR 方向相反 | S/A/J 起终点互换 | 箭头反向标注 | 选方向或改无向（仅 M/I） |

### 等价类 / 边界用例

| 用例 | 输入 | 预期 | 验证入口 |
|---|---|---|---|
| RL-01 关系新建 | itemType=RELATION + decision=CREATE_NEW + relationType + subjectKey + objectKey | 200，关系写入 | `AdjudicationServiceTest` |
| RL-02 关系剔除 | decision=EXCLUDE | 200，关系删除，校验无悬空 | 同上 |
| RL-03 端点无效（边界） | subjectKey/objectKey 引用不存在的命题或关系 | 400 `3004`（裁定/提交校验不通过） | 同上 |
| RL-04 成环（边界） | 新增关系导致循环 | 400 `3002`（关系存在循环） | 同上 |
| RL-05 有向关系缺端点（等价类） | relationType=S/A/J 但 subjectKey/objectKey 为空 | 400 `9002`（S/A/J/M 必须有起终点） | 参数校验 |
| RL-06 I 关系端点规则（等价类） | relationType=I 却填了端点 / member 少于 2 个或重复 | 400 `9002` | 同上 |
| RL-07 自环（边界） | 起终点同一命题 | 400 `3002` | 同上 |
| RL-08 类型不一致 RT 裁定 | 同端点两版本类型 S vs A | 裁定选一种，另一方记入分歧（留痕） | 单测 |

---

## UC-16 冻结定稿（`adjudication.freeze`，POST /documents/{docId}/freeze）

### 需求口径（7.6）
不可逆提交：校验所有条目已裁定 → 二次确认 → 单事务写 `res_freeze_snapshot`、两轮命题集置 `is_final=1`、写审计。此后任何写接口返回 409/4002。

### 判定表：定稿前置条件（表 7-4）

| 前置条件 | 检查方式 | 不满足时 |
|---|---|---|
| 命题轮与关系轮均已提交 | 同一 (doc, annotator) 两轮均有有效提交 | 提示「关系轮未提交」 |
| 所有分歧条目均已裁定 | `res_adjudication` 覆盖分歧清单全部条目 | 列出未裁定条目 |
| 无悬空关系 | 关系端点全部存在于最终命题集 | 列出悬空关系 |
| 指南版本已确定 | `res_prop_set_version.guide_version` 非空 | 提示补全 |

### 等价类 / 边界用例

| 用例 | 输入 | 预期 | 验证入口 |
|---|---|---|---|
| FZ-01 正常冻结 | 四前置条件均满足，二次确认 | 200，`FreezeVO`：freezeId、snapshotHash、propositionCount、relationCount、frozenAt、taskStatus=FROZEN | `AdjudicationServiceTest` + 集成 |
| FZ-02 完全一致跳过人工裁定 | 各版本完全一致 | 按 REQ-ADJ-32 跳过人工裁定生成最终版，直接冻结 | 同上 |
| FZ-03 未裁定条目存在（等价类） | 有分歧条目未裁定 | 409/4002，列出未裁定条目，不写快照 | 同上 |
| FZ-04 关系轮未提交（边界） | 命题轮已交、关系轮未交 | 提示「关系轮未提交」，不冻结 | 同上 |
| FZ-05 悬空关系（边界） | 关系端点不在最终命题集 | 列出悬空关系，不冻结 | 同上 |
| FZ-06 指南版本缺失（边界） | guide_version 为空 | 提示补全，不冻结 | 同上 |
| FZ-07 重复冻结（边界） | 已冻结文书再次 freeze | 409 `4002`（裁定状态不允许该操作） | 同上 |
| FZ-08 冻结后写操作（判定） | 冻结后任意写接口 | 409 `4002`，数据不可变 | 集成 |
| FZ-09 冻结范围（判定） | 冻结后调整布局坐标 | 允许（坐标是展示属性，不冻结） | 集成 |
| FZ-10 冻结生成标准答案（判定） | createStandardAnswer=true | 兼容字段仅记审计，不生成教学样例；教学样例由教师通过 `teach.createSampleFromFreeze` 只读派生（PR #60 口径） | 集成（A+D 交接） |

---

## UC-17 导出标注数据与图示（`export.create` / `export.get` / `export.download`）

### 需求口径（7.7）
区分图示导出（PNG/JPG/SVG）与数据导出（XLSX/JSON）；均从冻结版本读取，不允许从进行中版本导出。支持三个范围：`DOCUMENT`（单文书）、`TASK`（任务批量）、`STAT`（统计报表）。

### 判定表：导出产物与规则（表 7-5）

| 产物 | 内容 | 规则 |
|---|---|---|
| SVG | 论证结构图 | 文字可选中，font-family 声明不内嵌字形；固定图元 S●/A○/J/M⊕/I 框内斜线，支持嵌套关系节点，布局坐标随 JSON 输出 |
| PNG/JPG | 位图 | 默认 2 倍分辨率；JPG 质量 92 |
| XLSX | 命题列表/标签明细/关系矩阵/关系列表四表 | 首行冻结、列宽自适应、区间「起—止」两列 |
| JSON | 结构化数据 | UTF-8，含 doc_id/case_no/guide_version/frozen_at/propositions[]/relations[]/layout |
| ZIP | 多份打包 | 单包 ≤500MB，超限按分片拆分并写入 `res_export_part`；`export.get` 返回 parts[] |

### 等价类 / 边界用例

| 用例 | 输入 | 预期 | 验证入口 |
|---|---|---|---|
| EX-01 单文书单格式 | formats=[JSON]，scope=DOCUMENT，已冻结文书 | 200，`ExportTaskVO` status=DONE（阈值内同步完成） | `ExportServiceTest` + 集成 |
| EX-02 多选格式（边界） | formats=[JSON, XLSX, SVG, PNG, JPG, ZIP] 六种全选 | 200，formats 6 项，以 zip 产物返回 | 同上 |
| EX-03 未冻结文书导出（等价类） | 进行中文书导出 | 409 `4002`（只允许冻结版本） | 同上 |
| EX-04 格式空/非法（边界） | formats=[] 或含非法枚举 | 400 `9002`（minItems=1，枚举校验） | 参数校验 |
| EX-05 命名规则（判定） | fileName 缺省 / 含路径分隔符 | 生成 `任务编号_文书编号_版本_时间`；非法字符拒绝，重名追加 `_01` | `ExportServiceTest` |
| EX-06 查询导出记录 | export.get 传有效 exportId | 200，`ExportRecordVO` 含 scope/taskId/parts；DONE 时 fileUrl/fileSize/sha256 非空 | 集成 |
| EX-07 导出记录不可改删（判定） | 已写入导出记录 | 只读，即使文件清理记录仍保留（含哈希） | 集成 |
| EX-08 状态流转（判定） | PENDING → RUNNING → DONE/FAILED | `export.get` 轮询返回状态；FAILED 时 failureReason 非空 | 集成 |
| EX-09 未找到导出（边界） | exportId 不存在 | 404 `9003` | 集成 |
| EX-10 导出范围计数 | GET /exports/scope-summary?docId= 或 taskId= | 200，返回文书数/命题数/关系数/合计/指南版本；同时给两个参数 400 `9002` | `ExportServiceTest` |
| EX-11 任务批量导出 | POST /exports/batch，scope=TASK，taskId | 200，冻结文书打包；无冻结文书 409 `4002`；>50 份异步分片 | 同上 |
| EX-12 统计报表导出 | POST /exports/batch，scope=STAT，reportId 或筛选条件 | 200，仅支持 XLSX/JSON/ZIP，否则 400 `9002`；不存在的 reportId 404 `9003` | 同上 |
| EX-13 分片下载 | GET /exports/{id}/parts/{partNo} | DONE 前 409 `4002`；不存在 404 `9003`；多分片时主文件下载 409 `4002` | 同上 |

---

## UC-18 查询标注质量统计（`quality.stats`，GET /quality/stats；报表归档 `quality.listReports` / `quality.getReport`）

### 需求口径（7.8）
三维度：任务 × 文书 × 版本（`dimension=DOC/TASK/ANNOTATOR`），支持 taskId/from/to/annotatorId 筛选；指标：命题一致率、关系一致率、完全一致文书数、分歧分布、样本量、裁定完成率、平均耗时。教学数据一律排除。每次查询计算并归档到 `res_quality_report`，返回 reportId；历史报表只读。

### 判定表：统计口径（表 7-6）

| 指标 | 计算 | 注意 |
|---|---|---|
| 命题一致率 | ΣOK / Σ(OK+MI+MU+LD+RD) | 分母为「应提交版本数」条目总数，非提交次数 |
| 关系一致率 | Σ(无 RM/RX/RT/RR 关系) / Σ应比对关系数 | RT 与 RR 各计一次，不重复计 |
| 完全一致文书数 | 所有提交两两完全一致的文书数 | 单份提交不计入 |
| 分歧分布 | 按一级标签/关系类型分组冲突计数 | 定位「哪类标签最难标」 |
| 样本量 | 参与统计的比对条目数 | 默认阈值 5（配置 `comparableThreshold`），低于阈值 comparable=false 但百分比仍返回 |
| 裁定完成率/平均耗时 | 已裁定条目数/待裁定冲突数；首次裁定与提交间隔（分钟） | 无数据时返回 0.0 |
| 历史报表 | 每次 stats 写入 `res_quality_report` 快照 | 分页/按 reportId 回读，历史不被覆盖 |

### 等价类 / 边界用例

| 用例 | 输入 | 预期 | 验证入口 |
|---|---|---|---|
| QS-01 任务维度统计 | dimension=TASK + taskId | 200，`QualityStatsVO` items 按任务聚合 | `QualityStatServiceTest` |
| QS-02 文书维度 | dimension=DOC | 200，按文书聚合 | 同上 |
| QS-03 标注员维度 | dimension=ANNOTATOR + annotatorId | 200，按标注员聚合并过滤 | 同上 |
| QS-04 一致率两位小数（边界） | 匹配数/总数产生多位小数 | 保留两位小数，0~1 区间 | 同上 |
| QS-05 样本不足（边界） | 样本量 < comparableThreshold（默认 5） | `comparable=false`，仍返回百分比数值，前端标样本不足 | 同上 |
| QS-06 教学数据排除（判定） | 学生作答数据存在 | 不计入质量统计，指标不含教学侧 | 集成（隔离验证） |
| QS-07 时间范围过滤 | from/to 传入 | 200，仅统计区间内定稿文书；from>to 400 `9002` | 同上 |
| QS-08 RT/RR 不重复计（判定） | 同一关系同时 RT+RR | 各计一次冲突，不重复 | 单测 |
| QS-09 报表归档与回读 | stats 后 listQualityReports / getQualityReport | 返回 reportId/statTime 快照；不存在 404 `9003`；非管理员/裁定者 403 `1002` | 同上 |
| QS-10 裁定指标 | 存在裁定记录与提交时间 | adjudicationCompletionRate/averageProcessingMinutes 按口径返回，无数据为 0.0 | 同上 |

---

---

## 错误码对照（C 域相关）

| 码 | 含义 | 现状 |
|---|---|---|
| 3001 | 版本已更新（CAS 冲突） | 已定义 |
| 3002 | 关系存在循环 | 已定义（UC-15 复用） |
| 3003 | 切分范围无效 | 已定义 |
| 3004 | 提交校验未通过 | 已定义（UC-15 端点无效复用） |
| 4001 | 裁定不存在 | 已定义（404） |
| 4002 | 裁定状态不允许该操作 | 已定义（409，UC-16 冻结后写复用） |
| 9002 | 导出/统计参数校验失败 | 已定义（统一使用） |
| 9003 | 导出/统计资源不存在 | 已定义（统一使用） |

## 备注（写给 C）

1. `adjudication.decide` 的 UC-14/UC-15 复用同一端点，`itemType` 区分——用例表已分别按 PROPOSITION/RELATION 列出，实现时注意二者约束差异（命题有 MERGE 重编号，关系有 RM/RX/RT/RR 冲突识别）。
2. 导出「从冻结版本读取」是硬约束（7.7），EX-03 必测。
3. 质量统计「教学数据排除」是隔离硬约束（7.8），QS-06 需与 A+D 的科研/教学隔离验证联动。
4. 导出/统计不新增 40xx 错误码：参数/格式问题统一 9002，资源不存在 9003，状态冲突 4002。
