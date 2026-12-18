# M3 验收后修复决策

- 日期：2026-12-18
- 对象：成员 A（单分支全修，PR 由备份成员 C 评审）
- 基线：`develop` @ `4df8923`
- 触发：M3 成果验收结论为不通过（4 个阻塞项 + FZ-10 未落地 + README 过期）。

## 一、已确认决策

1. **修复范围**：四个阻塞项 + FZ-10 + 文档同步。
2. **协作方式**：从 `develop` 新建修复分支，A/C/B 全链修改合入同一个 PR，交 C 评审。
3. **零关系冻结**：关系轮全部关系被 `EXCLUDE` 后，允许以 0 条关系冻结。
4. **I 关系契约**：`ComparisonFormVO` 与 `AdjudicationDecisionItem` 都新增可选 `memberKeys` 字符串数组；I 关系的 `subjectKey/objectKey` 为空，成员至少 2 个且唯一，按规范顺序保存。
5. **I 关系界面**：裁定台支持采纳版本、剔除、新建/合并；新建/合并 I 关系时多选成员键。
6. **FZ-10 交接**：冻结只保留冻结快照，不跨域写教学表。教学域新增派生接口，一次接收完整样例（含解释说明），复制冻结快照中的命题、关系、原文与指南版本，生成教师名下的样例草稿；教师随后调用既有 `teach.freezeSample` 固化。
7. **文档清理**：将 `fix/a-remove-docx-from-repo` 的清理提交并入本轮修复分支，仓库不再保存两份 docx。

## 二、被否决的方案

- 只修四个阻塞项 / 把 FZ-10 留到 M4：不满足 FZ-10 验收口径。
- 按域拆三个 PR 或只做 A 域交接：修复链路跨契约、C 冻结、B 裁定台与 D 派生接口，拆开会产生互相等待。
- 保留全 EXCLUDE 时 4002 拒绝：EXCLUDE 是合法裁定，应以 0 条关系定稿。
- 只在比对响应暴露 I 成员，或把全部关系改为 refs 数组：前者无法新建/合并 I，后者破坏现有接口。
- I 关系界面仅支持选版本/剔除：无法补齐缺失的 I 关系。
- 冻结时自动创建系统样例、在 `FreezeRequest` 增加教师 ID、或派生草稿后再加编辑接口：前者违背样例归属，后者契约面更大；选定一次性接收完整样例的派生接口。

## 三、实现与验收口径

1. **任务状态联动**：`FreezeService` 在同一事务内完成快照表写入、两轮 `is_final=1` 和 `TaskService#syncFrozenStatusByDocument(docId)` 调用，冻结响应返回 `FROZEN`；前端与后端测试断言同步更新。
2. **I 关系**：契约、生成类型、`ComparisonAligner`、`AdjudicationDecisionItem` 校验、`FreezeService` 关系生成与前端卡片、mock、回归测试全链路支持 `memberKeys`。成员键至少 2 个且唯一，I 关系不得填写端点；其他关系不得填写成员。
3. **标签校验**：裁定与冻结都按任务标签快照校验标签（16 个固定标签、`GM` 必有二级、合同及合同解释为 `SM-C`），非法标签返回 400 业务错误。
4. **关系轮完整性**：冻结前要求全部被分配标注员均已提交关系轮，缺交时拒绝并列出缺交标注员。
5. **零关系**：移除最终关系为空时的 4002 拒绝，冻结快照允许 `relations` 为空。
6. **派生样例**：新增教学域契约与接口；校验冻结快照与来源文书，复制冻结内容并接收教师提供的解释说明，生成 `DRAFT` 样例；不修改科研表。
7. **文档**：README 更新端点与测试统计、M3 状态；移除仓库内两份 docx 及 README 引用。

## 四、实现时确定的技术细节

- 派生接口：`POST /teach/samples/from-freeze`，operationId `teach.createSampleFromFreeze`，请求体 `{sampleName, docId, explanations:[{itemType, seqNo, explanation}]}`，返回新样例 ID；解释说明须恰好覆盖冻结快照中的全部命题与关系条目（不可缺失、重复或多余），否则 400 校验错误（9002）。
- 成员键：服务端与前端均按字典序规范排序，并以 JSON 数组存入 `res_adjudication.member_keys`（VARCHAR(500) NULL）；I 关系至少 2 个且唯一，I 不得填写 subjectKey/objectKey，非 I 不得填写 memberKeys。
- 错误码复用：非法标签、I 关系形状非法等请求校验错误统一使用 `VALIDATION_ERROR(9002)`；关系端点/成员引用了不存在条目使用 `ANNOTATION_SUBMISSION_INVALID(3004)`；自环与成环沿用 3002；状态冲突沿用 4002；不新增错误码。
- 冻结快照派生不跨域查询：快照读取放在裁定域只读服务（`FrozenSnapshotMapper` / `FrozenSnapshotQueryService`），教学域 `SampleService` 通过该服务取冻结内容，不直接访问科研表。
- 教学 `SampleService` 对从冻结文书派生的样例允许 0 条关系固化（与科研侧 0 关系冻结一致）；其它样例仍要求至少 1 条关系。
- A 域 `TaskService#syncFrozenStatusByDocument` 在 `FreezeService` 事务内调用；任务状态联动仅在全部文书均已有冻结快照时 ACTIVE→FROZEN。
