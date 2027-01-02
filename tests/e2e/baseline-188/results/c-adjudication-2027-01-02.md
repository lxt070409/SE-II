# C 域 188 项交互基线补测记录（2027-01-02）

- 执行人：C（裁定 / 冻结 / 导出 / 统计 域 owner）
- 仓库基线：`develop @ bbc5083`（本轮只新增验收记录与证据，不改应用代码）
- 环境：Windows / Edge 159.0.4402.78 / Playwright 1.66.1 / Node.js v24.18.0 / 本机 MySQL 8.0.46（127.0.0.1:3307，库 `xilitai_m5c`，`schema.sql` + `seed.sql` 初始化）/ Spring Boot 8080（prod profile，真实 JWT）/ Vite 5173（`VITE_USE_MOCK=false`，/api 代理到 8080）
- 账号：adjudicator（裁定者）、annotator / annotator2（两名标注员）、admin（管理员），均为 seed 演示账号
- 结果：**32 passed / 0 failed / 0 skipped**（补测清单见下），全部为 `e47f519-edge.csv` 中 skipped 的 C 域编号：
  - UC-13 比对：B-108、B-109、B-112
  - UC-14 命题轮裁定：B-113～B-120
  - UC-15 关系轮裁定：B-121～B-126
  - UC-16 最终冻结：B-127～B-131
  - UC-17 导出：B-133～B-137、B-139、B-140
  - UC-18 质量统计：B-144、B-145、B-146
- 逐项结果与证据见 [c-adjudication-2027-01-02.csv](c-adjudication-2027-01-02.csv)；截图在 `evidence/B-108.png`、`B-109.png`、`B-112.png`、`B-127.png`、`B-131.png`、`B-133.png`、`B-144.png`、`B-145.png`、`B-146.png`；接口响应与原始调用日志在 `evidence/c-2027-01-02/`（`*.json`、`api-log.jsonl`，含导出 ZIP `doc2-export.zip` 与批量分片 `batch-part-1.zip`）。

## 测试数据与流程（文书 #2，任务 #1）

本轮用浏览器 + 真实接口在同一验收库从零走完一遍 C 域主流程（文书 #2 为 seed 内第二份文书，执行前尚未标注）：

1. 标注员甲、乙真实登录，各自保存并提交第一轮命题草稿（6 条命题）；裁定者发布统一切分（`segVersionId` 发布后 6 段）。
2. 裁定者进入 `/adjudication/2` 第一轮：提交的两版命题存在 6 条分歧（标签/文本不同），逐条裁定（SELECT_VERSION / CREATE_NEW / MERGE / EXCLUDE 四类均用过）→ 分歧清零 → 确认命题定稿（`propSetVersionId` 3，6 条）。
3. 标注员在关系轮提交关系（甲版本 #7、乙版本 #8，共 5 条），裁定者第二轮裁定 4 条关系分歧（含成环、自环、悬空等负例先拦截再修正）→ 分歧清零。
4. 最终冻结成功（`freezeId` 2，`snapshotHash` 7ea76b62…67535，6 命题 / 5 关系，`taskStatus` FROZEN）。
5. 单文书导出 6 种格式（`exportId` 2，DONE）；`/quality/stats` 三个维度统计；管理员 `/admin/statistics` 页面复核 TASK / DOC 视图与历史报表。

## 说明与口径

- **B-119**：基线预期写的是 400/9002，实测为 `400/3004`（`ANNOTATION_SUBMISSION_INVALID`，「选版本裁定需指定 sourceVersionId」），与契约和实现一致；按实际正确行为判过，并在用户指南 6.2 节同步更正。
- **B-136**：管理员从导出中心对未冻结文书导出 → `409/4002`「文书尚未定稿冻结，不能导出」；裁定者对草稿任务下文书直接调接口时先被任务门禁拦下 → `409/2002`「任务未发布，不可进入标注」。
- **B-139 / B-140**：本轮库内只有 2 份冻结文书，批量导出生成 1 个分片（partNo 1、13312 字节，含 manifest.json 与两份文书目录）。`docs.size() > syncThreshold(50)` 的异步 `PENDING` 分支与 500MB 按文书边界拆片分支受数据量限制未实测，已核对代码路径；`/parts/1` 可下载、`/parts/9` 返回 404/9003、非责任角色 403/1002。
- **冻结后只读**：工作台 `readOnly=true`、`relationsEditable=false`；`POST /adjudications` → 409/4002「文书已定稿冻结，不可再裁定」，`PUT /annotation-drafts` → 409/4002「裁定状态不允许该操作」，重复 freeze → 409/4002。
- **统计取值**：`/quality/stats` 的 `sampleSize` 为各版本「命题 + 关系」条目数之和（文书#1 = 4，文书#2 = 14，合计 18），`comparable = sampleSize >= 5`（阈值默认 5）；`/quality/stats` 每次查询会生成新的报表编号（如 18、19），`/quality/reports/{id}` 返回归档快照，`/quality/reports?page=1&size=20` 倒序返回。
- **未发现新的阻塞缺陷**；既有观测（非阻塞，转 D 汇总）：冻结后只读页的「论证结构图示」显示「已暂停展示」（历史裁定未回显，无法渲染预览；但导出产物中 argument-diagram.svg/png/jpg 正常生成）；单文书导出 ZIP 内为 `export.json`、`propositions.xlsx`、`argument-diagram.svg/png/jpg` 5 件，无单独的 manifest 清单文件（批量导出 ZIP 有 manifest.json）。
