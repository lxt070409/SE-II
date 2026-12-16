# 2026-12-16 · UC-23 跟进练习草稿发布闭环（A 为准修复 D 分支）

## 背景与缺陷

- 分支：`feat-d-m2-followup`（基于 develop `3486d16`，保留 D 的提交 `108a38e`）。
- 缺陷事实：`FollowupService.create` 创建派生练习时写入 `status=DRAFT`，但未写 `published_by`／`created_by`；`ExerciseMapper` 的列表与计数仅按 `published_by` 过滤，草稿不可见；`ExerciseController` 只有 `POST /teach/exercises`（创建并发布），没有发布已有草稿的入口；`FollowupView.vue` 却提示教师去「练习管理」手动发布，形成断链。另：`followup.*` 的 `operationId` 不符合教学域 `teach.*` 前缀约定，契约 `info.version` 仍为 `0.2.0`；`FollowupRequest.Create` 只有自由文本 `targetScope`，没有结构化发布对象。

## 决策（经 /grill-me 两批询问确认，以 A 为准）

1. **修复基线**：直接在 `feat-d-m2-followup` 修改并本地提交，保留 D 的提交历史，不重写历史。
2. **发布闭环**：保留 `DRAFT` 状态，新增「发布已有草稿」端点；拒绝「创建即发布」和「草稿编辑后发布」方案。草稿沿用已有样例、标题、时间窗、可重作次数与反馈策略，发布时只选择本次发布对象。
3. **契约范围**：功能修复 + `operationId` 对齐 `teach.*` + `info.version` 升 `1.0.0`；不扩大改动 `freezeSample`／`withdrawExercise` 的响应包装（仍为 `ApiResponse`）。
4. **发布对象**：按现有发布规则由教师选择本人班级或学生，复用 `ExerciseService.validateTarget`；不采用「原练习对象子集」或「自动继承原发布对象」。
5. **发布入口**：练习管理列表显示教师本人草稿，并给出行内「发布」弹窗；跟进页生成草稿后提供带 `exerciseId` 的跳转链接，直接打开发布弹窗。
6. **草稿归属**：使用已存在的 `tch_exercise.created_by` 记录草稿归属。列表／计数／详情包含「本人草稿（`created_by = 当前教师`）或本人已发布（`published_by = 当前教师`）」；发布成功后再写 `published_by`／`published_at` 并置 `PUBLISHED`。旧草稿若 `created_by` 为空无法归属，本地数据可按 `tch_followup.created_by` 一次性回填。

## 实施要点

### 契约

- `contracts/openapi.yaml`：`info.version` → `1.0.0`；新增 `POST /teach/exercises/{exerciseId}/publish`，`operationId: teach.publishDraft`，`x-owner: D`，`x-uc: UC-20`；请求 `PublishDraftRequest`（`targets` 必填且 `minItems: 1`，元素复用 `PublishTarget`），响应 `PublishResultResponse`，错误响应引用 400/401/403/404/409/500；`followup` 两接口的 `operationId` 改为 `teach.listFollowupCandidates`／`teach.createFollowup`；更新练习列表／详情说明，明确教师可见本人草稿。规模：45 paths / 59 operations / 59 unique operationIds / 52 error codes。`getExercise` 对教师仅允许本人草稿或本人已发布练习，否则返回 1002。

### 后端

- `ExerciseMapper`／`ExerciseMapper.xml`：列表与计数条件改为 `(status = 'DRAFT' AND created_by = #{teacherId}) OR (status <> 'DRAFT' AND published_by = #{teacherId})`；查询与插入补 `created_by` 列；`ExerciseRow`／`ExerciseEntity` 增加 `createdBy` 并保留旧构造兼容。
- `ExerciseRequest`：新增 `PublishDraft(@NotEmpty List<@Valid Target> targets)`。
- `ExerciseController`：新增 `POST /{exerciseId}/publish`，`requireRole(TEACHER)`。
- `ExerciseService`：抽取 `validateFrozenOwnSample`；`publishExercise` 写入 `createdBy`；新增 `@Transactional publishDraft`，校验草稿存在（5005）、归属（1002）、状态为 `DRAFT`（非草稿 9002）、样例已固化且属于本人（5003/1002/5004）、时间窗有效（5006），再复用 `validateTarget` 写发布对象并置发布；`getExercise` 按本人草稿／本人发布校验权限（1002）。
- `FollowupService.create` 写入 `createdBy`；`FollowupController` 注释同步新 `operationId`。

### 前端

- `frontend/src/api/teach.ts`：新增 `PublishDraftRequest` 与 `publishDraft(exerciseId, payload)`。
- `ExerciseListView.vue`：教师本人草稿行显示「发布」按钮；打开草稿发布弹窗（只读展示标题／开放时间／截止时间／可重作次数／反馈策略，保留发布对象选择）；支持 `?exerciseId=` 自动打开待发布草稿（先查当前列表，再调用 `getExercise`，非草稿或异常以提示展示）；成功后刷新列表。
- `FollowupView.vue`：提示文案与结果卡片链接改为带 `exerciseId` 前往练习管理发布草稿。

## 验证

- 契约静态校验：`python tests/contract/check_openapi.py` → `OK: 45 paths, 59 operations, 59 unique operationIds, 623 refs resolved`；`python tests/contract/check_error_codes.py` → `OK: 52 error codes match ErrorCode.java exactly`。
- 后端：`mvn -B -o test` → `Tests run: 182, Failures: 0, Errors: 0, Skipped: 7`，`BUILD SUCCESS`（29 个测试类；跳过项为门控 DB 集成测试）。`ExerciseServiceTest` 11 项、`FollowupServiceTest` 8 项，覆盖草稿归属、发布成功写对象、发布失败不写对象不置发布。
- 前端：`npm run build`（`api:generate` + `vue-tsc` + `vite build`）与 `npm test`（22 项）见最终提交记录；本次改动未新增前端测试用例。

## 转交与未完成

- 旧草稿 `created_by` 为空的历史数据需按 `tch_followup.created_by` 一次性回填（仓库无线上数据，不自动执行迁移）。
- 本分支修复不推送、不改 D 的其他教学端点；`freezeSample`／`withdrawExercise` 的 `ApiResponse` 包装沿用 D 现状。
