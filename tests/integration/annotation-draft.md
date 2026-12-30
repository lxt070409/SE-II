# 标注后端黑盒与集成用例（UC-07～12）

页面验收见 [UC-07～12 操作脚本](../e2e/annotation.md)。下表 B 和 BC 编号标识接口场景，不能按编号数量折算为团队 UC 数量。

## 复测环境

在独立 MySQL 8 测试库依次导入 `backend/src/main/resources/db/schema.sql` 和 `seed.sql`，配置 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`。在 `backend/` 执行 `XILITAI_DB_IT=1 mvn -B test`，与 CI 一致。B 的两组数据库测试也支持通过 `ANNOTATION_DB_TEST=true` 单独启用。用例在测试事务中新建数据并回滚。未设置开关时运行无库测试，包含 Spring 上下文与 Mapper 装配自检。

接口以 [OpenAPI](../../contracts/openapi.yaml) 为准，前缀为 `/api/v1`。使用 `POST /auth/login` 获取各角色 JWT。准备已发布任务和已确认提取的文书，甲、乙为标注员，丙未分配，丁为责任裁定者。未特别注明时每项独立执行。保存、提交与撤回均携带最近一次响应的外层 `version` 作为 `expectedVersion`。

## 个人草稿与提交

| 编号 | 入口与条件 | 预期 |
| --- | --- | --- |
| B-01 | 甲首次读取 GET 工作台，丙、未登录者和切到学生身份的甲分别再读 | 甲 version=0，起止为文书确认范围。丙和非当前角色 403/1002，无令牌 401/1001 |
| B-02 | 甲按版本 0 PUT 切分，版本 1 PUT 命题，再分别以甲乙 GET 三个集合 | 甲读到 version=2 与本人草稿，乙仍为版本 0 且无甲的数据 |
| B-03 | 两窗口同时以版本 0 首次保存同一草稿 | 一次成功，另一次 409/3001，data 返回 currentVersion、updatedBy、updatedAt |
| B-04 | 在非零起点的范围截断代理对、引号或嵌套括号，另测重叠、重复 ID、越界 | 400/3003，版本和原切分未变化 |
| B-05 | 片段之间留空隙，分别保存、发布统一切分和提交 | 草稿允许保存，发布拒绝，提交 400/3004 且 data.issues 指出未覆盖范围 |
| B-06 | 保存无标签命题，再保存悬空片段引用或错配的二级标签 | 空标签可暂存，后两者 400/9002。标签变化与草稿版本在同一事务留痕 |
| B-07 | 清空命题集合后撤销并重新保存 | 每次成功仅递增一个版本，原稳定 ID 恢复，无重复 |
| B-08 | 关系轮 PUT 支持关系及引用它的同一集合，再 GET 关系 | 两种结构可回读，不输出不适用的 null 字段 |
| B-09 | S/A/J 构成有向环、M/I 嵌套引用成环、M 反向重复、I 调序重复 | 环为 400/3002，重复为 400/9002 并提示已有关系 ID。单纯的 M 反向于 S 不构成有向环 |
| B-10 | POST submissions，分别测试无统一切分、零命题、GM 缺二级、文本与原文不一致 | 400/3004，data.issues 含 kind、id 和 message，不生成快照 |
| B-11 | 甲提交版本 N，刷新工作台，再用相同版本重复提交 | 快照版本 N，外层版本 N+1，只读并返回本人 activeSubmissionId，旧版本返回 409/3001 |
| B-12 | 乙尝试撤回甲的提交，甲用正确 ID 和版本 POST submissions/withdraw 后重新提交 | 乙无法撤回。甲撤回后恢复编辑，旧记录 WITHDRAWN 且原快照不变，再提交生成新 ID |
| B-13 | 当前提交进入 IN_REVIEW，或已有本轮裁定结论，再刷新并撤回 | activeSubmissionId 为 null，撤回 409/4002，保留历史 |
| B-14 | 写入文书正式定稿快照后尝试保存、提交、撤回 | 工作台只读，写入 409/4002。提取确认时间不属于此条件 |
| B-15 | 丁与另一裁定者分别 GET adjudication/queue，测试任务、案由、案号、分页与撤销分配 | 仅丁能看到分配范围内未完成的轮次。按有效标注分配计数，支持部分提交，撤回最后一份后移出。无结果或越页返回空 items，total 保留筛选总数 |
| B-16 | 同版本并发提交或撤回，另在独立库模拟审计写入异常 | 同版本仅一次成功，另一请求 409/3001。审计失败时快照、状态、草稿版本全部回滚 |
| B-17 | 使用不存在的任务、草稿任务、其他任务的文书、未确认提取的文书访问工作台或保存 | 分别返回 404/2001、409/2002、404/2004、409/2005 |
| B-18 | 甲提交后撤销甲乙的分配，再次读写、提交及撤回。另测撤销丁的分配 | 读写及提交撤回返回 403/1002，原版本与快照保留。丁的清单不再出现该文书，无法发布统一切分 |
| B-19 | 写入事务尚未结束时，另一连接对该用户的分配尝试 FOR UPDATE NOWAIT | 另一连接不能取得排他锁。写事务结束后可撤销，后续写入返回 403/1002 |

工作台及提交类操作按激活角色进入任务域 `AssignmentService.requireAnnotationDocument`，通过 `requireActiveAssignment` 统一校验范围。写事务锁定文书和分配，发布和换轮先独占文书。待裁定清单按任务域 `listReviewAssignments` 返回的有效范围筛选。

## B 与 C 的服务层交接

以下方法属于 `AnnotationRoundService`。现有契约已提供 HTTP 入口：`GET /documents/review`（`annotation.listReviewDocuments`，当前裁定责任人负责的在办文书及统一切分状态）、`GET /documents/{docId}/segmentation-candidates`（`annotation.listSegmentationCandidates`，候选切分与仅两人时的一致率）、`POST /documents/{docId}/segmentation`（`annotation.publishSegmentation`，发布统一切分）；对应服务方法 `reviewDocuments`、`candidates`、`publish`，仅责任裁定者可用。`openRelations` 仍仅在 `AnnotationRoundService` 内由后端调用（M3 裁定事务在命题轮冻结后调用），没有独立 HTTP 端点。所有写入应在调用方的同一事务内完成，按文书、个人草稿、提交记录的顺序锁定。

| 编号 | 调用 | 预期 |
| --- | --- | --- |
| BC-01 | 甲乙各保存切分，丁通过 `GET /documents/{docId}/segmentation-candidates` 调用 `candidates(user, docId)` 与 `agreement(first, second)` | 只给责任裁定者返回切分和个人版本。按完全相同区间数除以较大片段数计算百分比，保留两位小数，80% 不自动决定发布 |
| BC-02 | 丁通过 `POST /documents/{docId}/segmentation` 提交 `expectedVersions`（候选中的标注员 ID 到草稿版本映射）与人工确认的完整切分 `segments`，服务层调用 `publish(user, docId, expected, chosen)` | 过期版本拒绝。成功时写 res_segment_version 与 res_segment，返回主键，所有人的版本各递增一次。对齐范围保留原标注，变化范围重新标注，禁止继续改切分 |
| BC-03 | 甲乙重新读取工作台并提交命题。核对 v_annotation_submission 与 C 的比对结果 | 两份有效快照，round_type=PROPOSITION，uniformTextVersion 为统一切分主键的十进制字符串。未提交草稿与已撤回记录不可见 |
| BC-04 | 丁在命题轮收齐且区间完整、分歧处理完毕后，无请求体调用 `POST /documents/{docId}/proposition-freeze`。C 写入第一轮定稿集并在同一事务内调用 `openRelations` | 要求所有有效分配已提交，冻结版本、指南、编号和切分一致。个人草稿改为关系轮，按冻结结果生成相同的 fp_ 加 prop_id 稳定引用与 P 加 seq_no 展示编号。原命题轮提交保留并转 ADJUDICATED |
| BC-05 | 甲乙重新打开工作台，分别保存关系并提交 | 视图保留两轮共四份有效快照，待裁定清单仅剩关系轮。C 按任务、文书、轮次和状态筛选 |

### 交接证据

- `AnnotationSubmissionDatabaseTest.publicationKeepsOnlyUnchangedRangesEvenWhenBothTextsAreIdentical` 验证同文重复时按区间重绑。重复发布返回 409/4002，库中只有一条切分版本。
- `AnnotationSubmissionDatabaseTest.httpPropositionFreezeRebindsBothDraftsAndRejectsStaleWithdrawal` 经 MockMvc 和 MySQL 验证两份草稿均绑定定稿表主键、仅有一次换轮审计、尚未写入最终快照。换轮前的旧版本撤回返回 409/3001，使用当前版本撤回上一轮提交返回 404/9003。
- `twoOwnersSubmitBothRoundsUsingFrozenIdentifiers` 保留手工构造 C 定稿集的服务层用例，单独定位 B 侧换轮、两轮提交和队列问题。完整裁定与冻结链路见 `AdjudicationFreezeDatabaseTest`。

### 并发与失败回滚复现

仅在独立的可丢弃测试库执行。以下请求使用真实 HTTP 和两个连接，观察端须在请求事务结束后重新查询，避免测试外层事务掩盖失败。

1. **B-03 / B-16**　同一账号用两个客户端同时发送完全相同的首次切分 PUT。再准备统一切分和完整命题，按同样方式并发提交，再用成功返回的版本和 submissionId 并发撤回。每组恰好一次成功，另一次 409/3001，currentVersion 与成功响应一致。提交表仅一份记录，撤回后视图无该条记录。
2. **B-16**　在提交前记录 draft_status、version、提交表和视图行数、提交审计数。仅在该测试库为 res_audit_log 临时设置拒绝 INSERT 的触发器，发起一次合法提交。确认日志命中预设异常且各项数值不变。移除触发器后，用原版本重试应成功。
3. **B-19**　先在另一连接确认目标分配行可执行 `SELECT ... FOR UPDATE NOWAIT` 并释放锁。测试库临时延迟 res_annotation_submission 的 INSERT，确认进入延迟阶段后再次检查同一分配行，应收到 MySQL 3572。写事务结束后应能再次取得锁。撤销分配后，原账号再次读取工作台返回 403/1002。结束后移除临时触发器并回收测试库。
