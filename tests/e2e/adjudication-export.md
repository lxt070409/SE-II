# M5 · 裁定与导出验收脚本（UC-13～18）

本页六条用例，分别对应六个 UC。按业务顺序在同一条文书上执行：比对 → 命题裁定 → 命题定稿 → 关系比对 → 关系裁定 → 冻结 → 导出 → 质量统计。每个反例使用可重置的独立文书，避免污染主流程数据。请求细节、判定表与错误码见[裁定与导出黑盒用例](../contract/adjudication-export-cases.md)及[接口契约](../../contracts/openapi.yaml)。

## 准备

- 在验收环境使用 MySQL 8 和真实登录，关闭前端 MSW，确认请求发往测试后端。为甲、乙（两名标注员）、丁（该文书的责任裁定者）、丙（未分配该任务的裁定者）和管理员分别开独立浏览器会话。页面入口：裁定队列 `/adjudication`，文书裁定页 `/adjudication/{docId}`，单文书导出 `/adjudication/{docId}/export`，裁定者统计 `/adjudication/statistics`，管理端导出中心 `/admin/exports`，管理端质量统计 `/admin/statistics`。
- 使用一份已确认切分并发布的文书，任务处于 ACTIVE。甲乙已提交命题轮；丁是该文书的责任裁定者，丙未分配该任务（越权反例用）。任务标签含 SF、GF、GM 及 GM-L 等有效代码。
- 建议使用虚构文本「甲称“已付；未欠”。乙出示收据。法院确认已支付。」，三句对应 P1～P3。标签与关系只用于功能测试。
- 主流程依次执行 13 命题比对 → 14 命题裁定 → 显式「命题定稿」→ 甲乙提交关系轮 → 13 关系比对 → 15 关系裁定 → 16 冻结 → 17 导出 → 18 质量统计。记录文书编号、轮次、版本号、exportId 与 reportId；截图隐去账号、令牌和真实案情。

## 验收步骤

| 用例 | 正常操作与预期 | 反例与边界 | 对应用例 |
|---|---|---|---|
| UC-13 比对多版本标注 | 丁从待裁定队列进入该文书。比对页左侧为原文，右侧并排两个版本；默认只列冲突项（conflict=true），打开「显示一致项」后一致项也列出且可区分。切到关系轮只显示第 2 轮提交。页面显示当前阶段、是否可裁定和剩余分歧数，裁定后刷新同步变化 | 丙访问该文书比对被拒（403/1002）；只有一人提交时只显示一个版本，不产生虚假冲突；round=0 或负数 → 400/9002；不存在的 docId → 404 | CP-01～08 |
| UC-14 命题裁定 | 对每条冲突用四种结论之一处置：SELECT_VERSION 选一个版本（需 sourceVersionId）；CREATE_NEW 新建正确标签；MERGE 给合并文本并按原文重排命题序号；EXCLUDE 剔除并留 comment。返回的 AdjudicationRoundVO 中 decidedCount 增加、remainingCount 递减至 0。全部处置后点「命题定稿」，返回 propSetVersionId、propositionCount、frozenAt，此后命题只读，工作台进入关系轮 | 缺 sourceVersionId、EXCLUDE 无 comment、decisions 为空或超过 200 条 → 400/9002；expectedRound 过期 → 409/4002；命题已定稿后再提交第一轮裁定 → 409/4002；非责任裁定者 → 403/1002 | DC-01～10 |
| UC-15 关系裁定 | 甲乙提交关系轮后，丁在关系比对页看到冲突关系。SELECT_VERSION 选一个版本；CREATE_NEW 需 relationType（S/A/J/M/I），有向关系填 subjectKey / objectKey，I 类改填 memberKeys（至少 2 个且不重复）；EXCLUDE 需 comment。裁定过程中 remainingCount 递减至 0 | 有向关系缺端点 → 400/3004；I 类关系填端点或成员不足 → 400/3004；新增导致环 → 400/3002「关系存在循环」；自环 → 400/3002；非责任裁定者 → 403/1002；expectedRound 过期 → 409/4002 | RL-01～08 |
| UC-16 冻结定稿 | 命题轮、关系轮均已裁定完毕且无未处置分歧时，丁在冻结面板二次确认。返回 FreezeVO：freezeId、round、snapshotHash（64 位 SHA-256）、propositionCount、relationCount、frozenAt、taskStatus。冻结后工作台与比对只读，该文书移出待裁定队列 | 仍有未裁定分歧 → 409/4002 并列出未裁定条目，不写快照；关系轮未提交 → 400/4002；关系端点不在最终命题集 → 400/4002 并列悬空关系；重复冻结 → 409/4002；冻结后再调 decide 等写接口 → 409/4002；丙冻结 → 403/1002 | FZ-01～10 |
| UC-17 导出标注数据与图示 | 管理员在导出中心（或丁在单文书导出页）选格式 JSON / XLSX / SVG / PNG / JPG / ZIP（可多选）后创建导出任务，返回 exportId 与 status。轮询 `GET /exports/{exportId}` 至 DONE：fileUrl、fileSize、sha256 非空，点下载得到文件名正确的文件。ZIP 为全量包；多格式合并为压缩包；includeRelationDiagram=false 时 SVG/PNG/JPG 只给占位说明。任务批量走 `/exports/batch`，超过 50 份按文书边界分片，用 `/exports/{exportId}/parts/{partNo}` 下载 | 未冻结文书 → 400/4002；formats 为空或非法 → 400/9002；exportId 不存在 → 404/9003；未 DONE 就下载 → 400/4002；无权限 → 403/1002；scope-summary 同时给 docId 与 taskId 或都不给 → 400/9002；STAT 范围只接受 XLSX/JSON/ZIP | EX-01～13 |
| UC-18 质量统计 | 管理员在质量统计页（或丁在裁定者统计页，仅见本人负责文书）选维度 TASK / DOC / ANNOTATOR，设置 from/to 与可选 annotatorId。表格呈现一致率（0～1 两位小数，界面显示为百分数）、样本量、完全一致文书数、分歧分布与统计时点 computedAt，并返回 reportId；再次统计生成新的历史报表，旧报表可在报表列表查到 | sampleSize 小于 comparableThreshold（默认 5）→ comparable=false，界面提示样本不足，数值仍返回；只有教学作答而无冻结文书 → 不计入；from 大于 to → 400/9002；无权限 → 403/1002；历史报表只读 | QS-01～10 |

## 2026-12-30 本地复测记录

基线为 develop 的 `17e4832`，叠加 C 的 M5 代码与本文档。使用独立 MySQL 8.0.46（`xilitai_m2`，端口 3307）、真实 JWT 与 MockMvc 验证；未做浏览器实测，浏览器流程按上表由验收人在验收环境执行。

| 用例 | 已执行的自动化验证 | 建议浏览器复核项 |
|---|---|---|
| UC-13 | AdjudicationServiceTest、AdjudicationControllerTest 与集成测试覆盖多版本比对、includeUnchanged、单版本、无提交、round 校验与范围鉴权（CP-01～08） | 并排滚动与差异高亮 |
| UC-14 | AdjudicationServiceTest 与集成测试覆盖 SELECT_VERSION / CREATE_NEW / MERGE / EXCLUDE，含 expectedRound 乐观锁与定稿后旧请求被拒（409/4002） | 裁定面板逐条提交交互 |
| UC-15 | 同上，覆盖有向关系端点、I 类成员键、成环与自环 3002、悬空 3004 | 关系冲突卡片呈现 |
| UC-16 | FreezeServiceTest、AdjudicationFreezeDatabaseTest（真库）覆盖四前置条件、重复冻结、冻结后不可写与快照哈希 | 二次确认弹窗 |
| UC-17 | ExportServiceTest / ExportRendererTest / ExportControllerTest 覆盖六种格式渲染、命名重名、下载头、分片、失败原因与导出记录只读（EX-01～13） | 浏览器实际下载，Excel/WPS 打开 XLSX |
| UC-18 | QualityStatServiceTest / QualityStatControllerTest 覆盖三维度、两位小数、样本阈值 comparable、时间过滤与教学数据排除（QS-01～10） | 统计页图表与「样本不足」提示 |

本轮 `mvn -o -s … -Pcoverage test`（XILITAI_DB_IT=1）共 370 项测试全部通过；C 域行覆盖 91.2%（2499/2741）、分支 72.2%（1262/1749），全后端行覆盖 78.0%（4805/6164）。

## 正式验收记录

由验收人员在候选发布版本补记日期、操作人、通过范围及证据编号。反例未执行或失败时单独记录。
