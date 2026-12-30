# 2026-12-30 C · M5 验收补充：裁定与导出域覆盖率、验收脚本

- 分支：`feat-c-m5-adjudication-export-acceptance`，基线 `main` 的 `17e4832`（已含 PR #73 单文书导出冻结修复）。
- 范围：C 域（UC-13～18，裁定 / 冻结 / 导出 / 质量统计）的 M5 验收材料。**不改生产代码**，只补测试、覆盖率配置、验收脚本与 README 计数。

## 做了什么

| 项 | 内容 |
|---|---|
| 新增测试 | `com.xilitai.export.ExportControllerTest`（16）、`com.xilitai.export.service.ExportRendererTest`（16）、`com.xilitai.adjudication.service.RelationMembersTest`（6） |
| 扩展测试 | `FrozenSnapshotQueryServiceTest` 增补 `load` 的快照解析、字段缺失、非法 JSON、格式错误等 15 个用例 |
| 覆盖率 | `backend/pom.xml` 增加 `coverage` profile（JaCoCo 0.8.12，`mvn -Pcoverage test` 生成 `backend/target/site/jacoco/`） |
| 验收脚本 | 新增 `tests/e2e/adjudication-export.md`：UC-13～18 六条主流程 + 反例边界，附本地自动化复测记录（浏览器部分留给验收人） |
| README | 测试计数 43 类 318 tests → 46 类 370 tests；e2e 说明更新；白盒一条补覆盖率口径 |

## 结果

- `mvn -o -s … -Pcoverage test`，`XILITAI_DB_IT=1`（197.0.1:3307/xilitai_m2）：**370 tests，0 failures，0 errors，0 skipped，BUILD SUCCESS**（46 个测试类）。
- 未设 `XILITAI_DB_IT=1` 时本地执行 329 项，7 个门控真库测试类 41 项整类跳过，口径与基线一致。
- JaCoCo（本分支快照，基线 `main` 17e4832；合并后当前 develop 未重跑）：
  - C 域行覆盖 **2499/2741 = 91.2%**，分支 **1262/1749 = 72.2%**；
  - 全后端行覆盖 **4805/6164 = 78.0%**。
  - 关键类：ExportRenderer 93.4%、ExportService 82.3%、QualityStatService 94.9%、FreezeService 89.3%、AdjudicationService 94.5%、ComparisonService 90.6%、ComparisonAligner 93.8%、FrozenSnapshotQueryService 100%。
- 契约：M5 未改 `contracts/openapi.yaml`、`schema.sql`、错误码枚举；契约/错误码/SQL/安全/门禁脚本照常通过。
- 当前 develop 合并后全量口径（`backend/target/surefire-reports`，2026-12-30）：53 个测试类、502 tests、本地执行 457、门控跳过 45；上文 46 类 370 tests 与覆盖率数值仅代表本分支快照，CI 未接入覆盖率门禁。

## 未做 / 需验收人确认

- 浏览器端六条 UC 的实机走查（含 JS 下载头、XLSX 在 Excel/WPS 打开、统计页样本不足提示）由验收人按 `tests/e2e/adjudication-export.md` 在验收环境执行；本文只提供自动化证据，未声称已完成浏览器实测。
- 演示录屏与正式验收记录由 D/A 在验收阶段补记。

## 验证命令

```bash
cd backend
JAVA_HOME=D:/Java XILITAI_DB_IT=1 DB_URL='jdbc:mysql://127.0.0.1:3307/xilitai_m2?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai' \
  mvn -o -s <settings.xml> -Pcoverage test
```

（`-DargLine` 已由 `coverage` profile 的 `jacocoArgLine` 提供；不带 profile 时用 `-DargLine="-Djdk.attach.allowAttachSelf=true -XX:+EnableDynamicAgentLoading"`。）
