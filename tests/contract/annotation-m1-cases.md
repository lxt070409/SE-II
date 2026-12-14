# B 域 M1 接口验收用例

前端按 OpenAPI 模拟成功响应。M1 服务只开放路由和请求校验，合法请求返回 HTTP 501、业务码 3005；接入真实身份、任务分配、标注数据与裁定状态后再验收完整业务流程。所有地址均以 `/api/v1` 为前缀。

| 对象 | 输入或操作 | 预期 | 验证入口 |
|---|---|---|---|
| 10 个端点 | 检查方法、路径、operationId 和引用，重新生成客户端 | 46 个团队操作，B 有 10 个；客户端可以通过类型检查 | `tests/contract/check_openapi.py`，前端 `npm run api:generate` 和 `npm run typecheck` |
| 工作台、三个集合、裁定队列 | GET 有效的文书或队列路径 | HTTP 501，3005 | `AnnotationControllerTest` |
| 工作台重载与撤回 | 本人提交后重新打开工作台，再撤回并重载 | 可撤回时 activeSubmissionId 等于提交 ID，撤回用工作台当前 version。编辑中、已撤回或进入裁定后字段存在且为 null | MSW 回归，真实业务待 M2 |
| 部分保存 | 切分保存成功、命题保存失败，重载并提交 | 缺少对应命题或命题原文错位时返回 400/3004，issues 定位片段或命题，修复后再提交 | MSW 回归，真实业务待 M2 |
| 三个集合的保存、提交和撤回 | 版本为 0 或正数，字段满足对应请求 | HTTP 501，3005 | `AnnotationControllerTest` |
| 保存 | 缺少 expectedVersion 或给负数 | HTTP 400，9002 | `AnnotationControllerTest` |
| 切分 | 起止倒置、片段重叠或有间隙 | HTTP 400，3003；相邻边界允许 | `AnnotationControllerTest`、`AnnotationDraftValidatorTest` |
| 关系 | 用 I 引用一个命题和一条已建关系；有向关系用 fromRef/toRef | 结构校验通过；图直接从工作台或三个集合读取 | `AnnotationDraftValidatorTest` |
| 关系 | I 少于两个成员、成员重复或引用不存在的关系 | HTTP 400，9002 | `AnnotationControllerTest`、`AnnotationDraftValidatorTest` |
| 关系 | 自环、有向环或嵌套依赖环 | HTTP 400，3002 | `AnnotationDraftValidatorTest` |
| 共享版本 | 在同一草稿上再次使用旧版本保存 | CAS 更新 0 行；冲突映射为 HTTP 409、3001，data 包含 currentVersion、updatedBy、updatedAt | `AnnotationDraftServiceTest`；完整 HTTP 写入待 M2 |
| C 的提交视图 | 读取一条有效提交，再撤回；尝试经视图 UPDATE | 撤回后视图不再列出，提交表保留历史；视图拒绝 UPDATE | 在隔离 MySQL 8 库应用 `schema.sql`，用 `v_annotation_submission` 核对 |

C 通过 `task_id`、`doc_id`、`round_type`、`uniform_text_version` 筛选授权分配内的快照。B 的四张标注表 `res_annotation_draft`、`res_annotation_proposition`、`res_annotation_relation`、`res_annotation_submission` 与视图 `v_annotation_submission` 已合入 `backend/src/main/resources/db/schema.sql`，不再保留独立草案文件。
