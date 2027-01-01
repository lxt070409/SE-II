# M5 缺陷清单（DLV-10）

> 主责：D（质量负责人）汇总；各域 owner 修复本域缺陷；A 裁定非阻塞缺陷是否延期。
> 依据：《M5 验收补齐任务文档》M-08 缺陷标准、第 8 节缺陷管理流程。
> 红线：不伪造记录；关闭须记录修复提交号、复测人、复测结果与证据；不得以「口头确认」关闭。

## 一、缺陷状态说明

| 状态 | 含义 |
| --- | --- |
| 新建 | 已发现，待定责/修复 |
| 阻塞 | 影响主流程，需当场修复并复测 |
| 非阻塞 | 记录在案，由 A 裁定是否延期 |
| 已修复 | 记录修复提交号、复测人、复测结果与证据 |
| 已关闭 | 复测通过，缺陷关闭 |

## 二、缺陷清单

| 编号 | 域 | 严重级 | 发现途径 | 描述 | 影响 | 状态 | 责任人 | 修复提交号 | 复测结论 | 备注 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| DEF-001 | D(契约/后端) | 高 | UC-19 实机验收 | `GET /teach/frozen-documents` 返回 404/9003，与 `contracts/openapi.yaml` 契约（`teach.listFrozenDocuments`）不一致。后端 `SampleController` 类级 `@RequestMapping("/teach/samples")` 将 `/frozen-documents`、`/frozen-documents/{docId}` 错误挂到 `/teach/samples/frozen-documents` 下。 | UC-19「定稿复制」from-freeze 派生功能在真实环境不可用：前端 `src/api/teach.ts#listFrozenDocuments()` 按契约调 `/teach/frozen-documents`，必然 404，冻结文书列表无法加载。 | 新建 | 待定（跨域：改契约 or 改后端，由 A 裁定） | — | 待复测 | 见下节证据 |

## 三、缺陷详情

### DEF-001 frozen-documents 端点路径契约不一致

- **发现时间**：2027-01-01，提交 `ff27d94`，环境 MySQL 8 + 后端 8080 + 前端 5173（真实接口，`VITE_USE_MOCK=false`）。
- **复现步骤**：
  1. 以 `teacher/teacher123` 登录，获取 JWT。
  2. 按 openapi 契约请求 `GET /api/v1/teach/frozen-documents` → 返回 `{"code":9003,"message":"请求的资源不存在"}`，HTTP 404。
  3. 实际后端可用路径为 `GET /api/v1/teach/samples/frozen-documents` → HTTP 200（空列表，因本机库尚无冻结文书）。
- **根因**：`backend/src/main/java/com/xilitai/teach/SampleController.java` 类级 `@RequestMapping("/teach/samples")`，而其内的 `@GetMapping("/frozen-documents")`、`@GetMapping("/frozen-documents/{docId}")` 方法被错误归属到 `/teach/samples` 前缀下。
- **契约依据**：`contracts/openapi.yaml` L1872 `/teach/frozen-documents`（operationId `teach.listFrozenDocuments`）、L1893 `/teach/frozen-documents/{docId}`（`teach.getFrozenDocument`）。
- **前端影响面**：`frontend/src/api/teach.ts` L171-177（`listFrozenDocuments` / `getFrozenDocument`）、`frontend/src/api/generated/services/TeachService.ts` L117/L137；调用方 `frontend/src/views/teach/SampleNewView.vue`（from-freeze 派生界面）。
- **处置建议**：二选一，由 A 裁定——
  1. 改后端：将两个 frozen-documents 端点移出 `SampleController`，新建独立 `FrozenDocumentController` 挂 `/teach/frozen-documents`（对齐契约，改动最小、推荐）。
  2. 改契约：openapi 改为 `/teach/samples/frozen-documents`，前端生成代码同步（不推荐，路径语义弱）。
- **范围合规**：按任务文档第 10 节「不改契约/schema，修复阻塞缺陷除外，须走原评审流程」，本缺陷是否定性「阻塞」待 A 判断；若判定阻塞则按原评审流程修复。

## 四、待补充

- 四域 UC-01～24 浏览器验收中发现的其他缺陷（A/B/C/D 各域 owner 回填）。
- 188 条基线放开 skip 执行后发现的数据/交互缺陷。
