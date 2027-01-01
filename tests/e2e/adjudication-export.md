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
| UC-16 冻结定稿 | 命题轮、关系轮均已裁定完毕且无未处置分歧时，丁在冻结面板二次确认。返回 FreezeVO：freezeId、round、snapshotHash（64 位 SHA-256）、propositionCount、relationCount、frozenAt、taskStatus。冻结后工作台与比对只读，该文书移出待裁定队列 | 仍有未裁定分歧 → 409/4002 并列出未裁定条目，不写快照；关系轮未提交 → 409/4002；关系端点不在最终命题集 → 409/4002 并列悬空关系；重复冻结 → 409/4002；冻结后再调 decide 等写接口 → 409/4002；丙冻结 → 403/1002 | FZ-01～10 |
| UC-17 导出标注数据与图示 | 管理员在导出中心（或丁在单文书导出页）选格式 JSON / XLSX / SVG / PNG / JPG / ZIP（可多选）后创建导出任务，返回 exportId 与 status。轮询 `GET /exports/{exportId}` 至 DONE：fileUrl、fileSize、sha256 非空，点下载得到文件名正确的文件。ZIP 为全量包；多格式合并为压缩包；includeRelationDiagram=false 时 SVG/PNG/JPG 只给占位说明。任务批量走 `/exports/batch`，超过 50 份按文书边界分片，用 `/exports/{exportId}/parts/{partNo}` 下载 | 未冻结文书 → 409/4002；formats 为空或非法 → 400/9002；exportId 不存在 → 404/9003；未 DONE 就下载 → 409/4002；无权限 → 403/1002；scope-summary 同时给 docId 与 taskId 或都不给 → 400/9002；STAT 范围只接受 XLSX/JSON/ZIP | EX-01～13 |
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

## 正式验收记录（2027-01-01，C 域）

- 执行日期与时间：2027-01-01 19:55–20:24（Asia/Shanghai）
- 操作人：C（本机真实浏览器 + Playwright/Edge 自动化）
- 执行时仓库提交号：`501684e`（develop；验收脚本、证据与本记录随后提交，不改应用代码）
- 环境：Windows NT 10.0.26300.0；Node v24.18.0；JDK 17.0.19；Maven 3.9.9；MySQL 8.0.46（127.0.0.1:3307 独立库 `xilitai_m5c`，`schema.sql` + `seed.sql` 初始化）；Microsoft Edge 159.0.4402.78；Playwright（`tests/e2e/baseline-188/runner`）。
- 启动方式：后端 `SPRING_PROFILES_ACTIVE=prod`（真实 JWT）→ 8080 `/api/v1`；前端 `VITE_USE_MOCK=false` → 5173（`/api` 代理到 8080）。
- 账号与测试数据：`adjudicator`（裁定者 id 3）、`annotator`（标注员甲 id 2）、`annotator2`（标注员乙 id 6）、`admin`（管理员 id 1）；任务 #1（TASK-20261213-01）的文书 #1「(2026)京0105民初1001号」，指南 GUIDE-2026.1。甲乙真实登录完成切分并提交命题轮后，依次执行 UC-13→18 主流程；口令不入库、不记录。

| UC | 已执行用例（正常 / 反例 / 边界） | 执行人 | 日期 | 结果 | 证据 | 备注 |
| --- | --- | --- | --- | --- | --- | --- |
| UC-13 | 正常：待裁定队列 → 命题轮比对页并排两版本、冲突项 P1/P1#2、阶段与剩余分歧数、显示一致条目；round=1/2、includeUnchanged=true 均 200。反例：round=0 → 400/9002；不存在的 docId → 404/2004；标注员访问 → 403/1002 | C | 2027-01-01 | 通过 | `evidence/adjudication-export/uc13-*.png`、`neg-log.json` | 同区间不同标签被拆为 P1 与 P1#2 两条冲突项，为对齐器既定口径 |
| UC-14 | 正常：P1 采纳甲 v1（GF）、P1#2 剔除并填 comment → 剩余未决 0 → 「确认命题定稿并开启关系轮」→ 定稿命题集 #1，2 条 → 命题只读进入关系轮。反例：定稿冻结后再裁定 → 409/4002 | C | 2027-01-01 | 通过 | `uc14-*.png`、`run-log.json`、`neg-log.json` | — |
| UC-15 | 正常：甲乙提交关系轮，冲突 R1（甲 S(P2→P1) vs 乙 A(P2→P1)）在第二轮可见；采纳甲版本 → 剩余 0。边界：图示预览暂停（OBS-C-01） | C | 2027-01-01 | 通过 | `uc15-*.png` | OBS-C-01 非阻塞 |
| UC-16 | 正常：冻结面板 + 二次确认 + 定稿说明 → POST freeze 200（freezeId 1，snapshotHash 64 位 SHA-256，propositionCount 2、relationCount 1）→ 页面转只读；冻结后写接口 → 409/4002 | C | 2027-01-01 | 通过 | `uc16-*.png`、`run-log.json` | OBS-C-03 非阻塞 |
| UC-17 | 正常：六格式（JSON/XLSX/SVG/PNG/JPG/ZIP）导出 → 轮询 DONE（fileSize 65129，sha256 非空）→ 下载文件名 / Content-Disposition 正确 → ZIP 内 5 文件：export.json、propositions.xlsx（4 sheet，首行冻结）、argument-diagram.svg/png/jpg（2000×1440）。反例：formats 空/非法 → 400/9002；未冻结文书 → 409/4002；exportId 不存在 → 404/9003；标注员 → 403/1002 | C | 2027-01-01 | 通过 | `uc17-*.png`、`uc17-export.zip`、`uc17-export.json`、`uc17-propositions.xlsx`、`uc17-argument-diagram.svg`、`neg-log.json` | 导出 ZIP 无单独清单文件（OBS-C-02）；管理端 /admin/exports 页面加载正常 |
| UC-18 | 正常：`/adjudication/statistics` TASK 维度 1 组（sampleSize 4 → 样本不足，命题 33% / 关系 0% / 综合 25%，computedAt 2027-01-01 20:18:27）；`/admin/statistics` 全量 + 历史报表 #1~#3；dimension DOC 1 项、ANNOTATOR 2 项。边界：from>to → 400/9002；annotator → 403/1002；时间无数据 → frozenDocCount 0（空聚合项） | C | 2027-01-01 | 通过 | `uc18-*.png`、`neg-log.json`、`run-log.json` | OBS-C-04 非阻塞 |

### 证据与复跑说明

- 证据目录 `tests/e2e/evidence/adjudication-export/`：27 张截图、`run-log.json`（环境/主流程/ID/观察项）、`neg-log.json`（24 项反例/边界 API 检查，23 PASS，另 1 项为预期的空聚合形态已说明）、导出产物 `uc17-export.zip`、`uc17-export.json`、`uc17-propositions.xlsx`、`uc17-argument-diagram.svg`。
- 本轮浏览器范围以上表所列为主；表中未列出的裁定分支（CREATE_NEW / MERGE / I 类成员 / 关系成环等）本轮未逐条浏览器复测，仍由 2026-12-30 的自动化与契约用例覆盖。
- 执行脚本位于本机 `D:\dsharness\.tmp\m5c\`（api.mjs、stats.mjs、neg.mjs、uc17-export.mjs、dl-export.mjs 等），复跑前请重置独立验收库。

### 观察项（非阻塞，交 D/A 裁定）

- OBS-C-01：关系轮与最终冻结只读页的「论证图示」预览暂停展示（页面提示「第一轮命题存在历史分歧或缺少服务端定稿命题映射…」/「分歧关系 R1 尚未在当前会话明确选择结论或缺少历史裁定回显…」）；导出产物 argument-diagram.svg/png/jpg 正常生成。
- OBS-C-02：导出 ZIP 内为 export.json / propositions.xlsx / argument-diagram.svg / png / jpg 五个文件，未见单独 manifest 清单文件（导出中心文案写「ZIP 为打包全量」）。
- OBS-C-03：最终冻结后新会话再进 `/adjudication/1` 仅显示只读提示与「导出定稿数据与图示」入口，冻结元数据（freezeId/hash/frozenAt）只在刚冻结的会话内展示。
- OBS-C-04：质量统计时间筛选无数据时仍返回 1 条 sampleSize=0 的聚合项（frozenDocCount=0），不是空 items。
