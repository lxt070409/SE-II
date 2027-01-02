# M5 验收报告（DLV-07）

> 主笔：D（质量负责人）；A 审核发布。
> 依据：《M5 验收补齐任务文档》2026-12-31、各域 M5 决策记录、四域 `tests/e2e/*.md` 正式验收记录、缺陷清单 `2026-12-31-M5-defect-list.md`。
> 基线：develop 提交 `7c489ff`（2027-01-02，PR #94，CI #220 成功）；各域验收执行提交见 §2/§4。
> 状态：**草稿（A 已按四域正式验收记录同步事实数据；最终结论与验收会记录待 D 定稿、A 审核发布）**

---

## 1. 验收结论

> （待四域验收会结束后填写：通过 / 有条件通过 / 不通过；含阻塞缺陷清零结论、非阻塞缺陷处置、遗留风险。）

| 项 | 结论 |
| --- | --- |
| 24 用例浏览器验收 | 24/24 通过（A/B/C/D 各 6 个；A 为 17/17 用例、167/167 检查项） |
| 188 项基线执行 | 160/188 个编号通过，28 个待核对或补测（公共 3、D 25），0 失败（见 §4） |
| 测试/覆盖率 | 见 §3 |
| 演示录屏 | DLV-06 按 2027-01-02 状态表标为忽略（不产出） |
| 缺陷清零 | DEF-001/002/003 已修复并复测通过；OBS-B-01/02 已关闭，OBS-01～03、OBS-C-01～04 延期（见 §6 与 `2027-01-01-A-m5-followup.md`） |
| 最终结论 | 待验收会（D 定稿报告后，由 A 主持） |

## 2. 24 用例浏览器验收结果

> 汇总四域 `tests/e2e/{admin-m5,annotation,adjudication-export,teach-login}.md` 的「正式验收记录」。

| UC | 域 | 执行人 | 执行日期 | 提交号 | 结果 | 缺陷编号 | 证据 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| UC-01 | A | A（Playwright + Edge） | 2026-12-31 | `5f80d88` | 通过 | 无 | [run-log.json](../../tests/e2e/evidence/admin-m5/run-log.json) |
| UC-02 | A | A（Playwright + Edge） | 2026-12-31 | `5f80d88` | 通过 | 无 | [run-log.json](../../tests/e2e/evidence/admin-m5/run-log.json) |
| UC-03 | A | A（Playwright + Edge） | 2026-12-31 | `5f80d88` | 通过 | 无 | [run-log.json](../../tests/e2e/evidence/admin-m5/run-log.json) |
| UC-04 | A | A（Playwright + Edge） | 2026-12-31 | `5f80d88` | 通过 | 无 | [run-log.json](../../tests/e2e/evidence/admin-m5/run-log.json) |
| UC-05 | A | A（Playwright + Edge） | 2026-12-31 | `5f80d88` | 通过 | OBS-01（延期） | [run-log.json](../../tests/e2e/evidence/admin-m5/run-log.json) |
| UC-06 | A | A（Playwright + Edge） | 2026-12-31 | `5f80d88` | 通过 | OBS-02/03（延期） | [run-log.json](../../tests/e2e/evidence/admin-m5/run-log.json) |
| UC-07 | B | B | 2027-01-01 | `21ba71e` | 通过 | 无 | [B-071](../../tests/e2e/baseline-188/evidence/B-071.png) |
| UC-08 | B | B | 2027-01-01 | `21ba71e` | 通过 | 无 | [B-074](../../tests/e2e/baseline-188/evidence/B-074.png) |
| UC-09 | B | B | 2027-01-01 | `21ba71e` | 通过 | 无 | [B-079](../../tests/e2e/baseline-188/evidence/B-079.png) |
| UC-10 | B | B | 2027-01-01 | `21ba71e` | 通过 | DEF-B-01 已关闭 | [B-101](../../tests/e2e/baseline-188/evidence/B-101.png) |
| UC-11 | B | B | 2027-01-01 | `21ba71e` | 通过 | OBS-B-01、OBS-B-02 已关闭 | [B-090](../../tests/e2e/baseline-188/evidence/B-090.png) |
| UC-12 | B | B | 2027-01-01 | `21ba71e` | 通过 | 无 | [B-092](../../tests/e2e/baseline-188/evidence/B-092.png) |
| UC-13 | C | C | 2027-01-01 | `501684e` | 通过 | 无阻塞缺陷 | [run-log.json](../../tests/e2e/evidence/adjudication-export/run-log.json) |
| UC-14 | C | C | 2027-01-01 | `501684e` | 通过 | 无阻塞缺陷 | [run-log.json](../../tests/e2e/evidence/adjudication-export/run-log.json) |
| UC-15 | C | C | 2027-01-01 | `501684e` | 通过 | OBS-C-01（延期） | [run-log.json](../../tests/e2e/evidence/adjudication-export/run-log.json) |
| UC-16 | C | C | 2027-01-01 | `501684e` | 通过 | OBS-C-03（延期） | [run-log.json](../../tests/e2e/evidence/adjudication-export/run-log.json) |
| UC-17 | C | C | 2027-01-01 | `501684e` | 通过 | OBS-C-02（延期） | [run-log.json](../../tests/e2e/evidence/adjudication-export/run-log.json) |
| UC-18 | C | C | 2027-01-01 | `501684e` | 通过 | OBS-C-04（延期） | [run-log.json](../../tests/e2e/evidence/adjudication-export/run-log.json) |
| UC-19 | D | D | 2027-01-01 | `656e2a2` | 通过 | DEF-001 已修复复测（`b7f71c0`） | [acceptance-teach.spec.js](../../tests/e2e/baseline-188/runner/specs/acceptance-teach.spec.js) |
| UC-20 | D | D | 2027-01-01 | `656e2a2` | 通过 | 无 | [acceptance-teach.spec.js](../../tests/e2e/baseline-188/runner/specs/acceptance-teach.spec.js) |
| UC-21 | D | D | 2027-01-01 | `656e2a2` | 通过 | 无（D-21-03 实测；DEF-002 影响见 UC-22） | [acceptance-teach.spec.js](../../tests/e2e/baseline-188/runner/specs/acceptance-teach.spec.js) |
| UC-22 | D | D | 2027-01-01 | `656e2a2` | 通过 | DEF-002 已修复复测（`b19e5b7`） | [acceptance-teach.spec.js](../../tests/e2e/baseline-188/runner/specs/acceptance-teach.spec.js) |
| UC-23 | D | D | 2027-01-01 | `656e2a2` | 通过 | 无（跟进用例 DEF-003 已于 `a0b0ad1` 修复并复测） | [acceptance-teach.spec.js](../../tests/e2e/baseline-188/runner/specs/acceptance-teach.spec.js) |
| UC-24 | D | D | 2027-01-01 | `656e2a2` | 通过 | 无 | [acceptance-teach.spec.js](../../tests/e2e/baseline-188/runner/specs/acceptance-teach.spec.js) |

B 域[正式验收记录](../../tests/e2e/annotation.md#正式验收记录)及[逐项证据与缺陷复测](../../tests/e2e/baseline-188/results/annotation-B.md)对应 `21ba71e`。上表链接为该次截图。`e47f519` 上的独立复跑见 §4，沿用原编号，不重复计算 UC 数量。A/C/D 行分别取自 [A 域记录](../../tests/e2e/admin-m5.md)、[C 域记录](../../tests/e2e/adjudication-export.md)与 [D 域记录](../../tests/e2e/teach-login.md) 的正式验收记录；A 行由 A 于 2027-01-02 同步，C/D 行取自 2027-01-01 记录。

## 3. 测试与覆盖率数字

| 项 | 结果 | 来源 |
| --- | --- | --- |
| 后端测试（A 本机，未启用 DB_IT） | 54 个测试类，507 项中执行 462 项、跳过 45 项，0 失败 | [A 的验证记录](2027-01-01-A-m5-followup.md#五本轮验证) |
| 全后端行覆盖 | 87.70%（5413/6172），分支 72.88% | A 本机 JaCoCo 0.8.12 |
| D 域行覆盖（D 原记录） | 84.5%（1194/1413），分支 75.2% | teach 83.4% / auth 84.7% / security 98.9% |
| 前端最终回归（VER-01） | 构建成功，114 项通过，0 失败、0 跳过，类型检查通过 | B，2027-01-01，`e47f519`，见下方复跑命令 |
| 覆盖率 CI 门禁 | 已接入，行覆盖率门槛 70% | [7c489ff 的 CI #220 通过](https://github.com/lxt070409/SE-II/actions/runs/53291156261) |

### VER-01 前端执行记录

B 于 2027-01-01 在 `e47f519` 的独立工作树使用 Node.js v26.8.2 和 npm 11.19.1。按锁文件安装依赖后依次执行以下命令，退出码均为 0。构建和测试通过各自的前置脚本重新生成 API 客户端。上述 114 项为前端回归测试，与 §4 的浏览器基线分开统计。

```sh
cd frontend
npm ci --offline --no-audit --no-fund
npm run build
npm test
npm run typecheck
```

离线安装使用已有 npm 缓存。首次安装可改用 `npm ci`。

> 后端数据沿用 A、D 各自的记录。JaCoCo 0.8.12 与 JDK 25 的插桩告警见 [D 的说明](2026-12-31-D-M5-acceptance.md)。

## 4. 188 项基线执行结果

2027-01-01 晚，B 在 `e47f519` 上单独运行[五组通用脚本](../../tests/e2e/baseline-188/runner/specs/)，再运行标注专项：两组共 90 个不同编号通过，0 失败，98 个编号待核对或补测。

2027-01-02，A 在独立验收环境完成 A 域 B-019～B-066 共 **48/48 通过**（真实浏览器 Edge + 真实前后端 + 临时 MySQL 8；48 张截图；提交 `7019c91`；见 [执行记录](../../tests/e2e/baseline-188/results/a-admin-2027-01-02.md) 与 [逐号 CSV](../../tests/e2e/baseline-188/results/a-admin-2027-01-02.csv)）。同日，C 在独立验收环境完成 C 域 B-108～B-146 共 **32/32 通过**（含 PR #93 仍 skip 的 B-139/B-140；真实浏览器 Edge + 真实前后端 + 临时 MySQL 8；9 张截图与 `evidence/c-2027-01-02/` 31 个接口响应/原始日志/ZIP；见 [执行记录](../../tests/e2e/baseline-188/results/c-adjudication-2027-01-02.md) 与 [逐号 CSV](../../tests/e2e/baseline-188/results/c-adjudication-2027-01-02.csv)；随 PR #94 合入 `7c489ff`）。按编号合并通用脚本与 A/B/C 专项后：**160/188 通过，0 失败，28 个编号待核对或补测（公共 3、D 25）**。

| 范围 | 编号数 | 通用通过 | 通用跳过 | 专项新增通过 | 待核对或补测 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 公共 | 18 | 15 | 3 | 0 | 3 |
| A | 48 | 10 | 38 | 38（A 专项 B-019～B-066） | 0 |
| B | 38 | 2 | 36 | 36 | 0 |
| C | 42 | 10 | 32 | 32（C 专项 B-108～B-146，含 B-139/B-140） | 0 |
| D | 42 | 17 | 25 | 0 | 25 |
| 合计 | 188 | 54 | 134 | 106 | 28 |

- [逐号结果](../../tests/e2e/baseline-188/results/e47f519-edge.csv)（通用 + B 专项）与[基线清单](../../tests/e2e/baseline-188/baseline-188.csv)按编号一一对应。原草稿的 55 通过、135 跳过合计 190，超出 188 个编号；本表使用实跑结果。
- A 专项 B-019～B-066 无 `test.skip`，结果见 [a-admin-2027-01-02.csv](../../tests/e2e/baseline-188/results/a-admin-2027-01-02.csv)；其中通用脚本已通过的 10 项不重复计入，新增通过 38 项。
- B 专项 B-067～B-104 全部通过。其中 B-067、B-095 两组均通过，各计一次。B-095 在通用脚本中检查教师越权路由，在专项中检查未分配裁定者查不到文书。两个观察角度均保留。
- C 专项 B-108～B-146 共 32 项全部通过，含 PR #93 仍 skip 的 B-139/B-140；逐项结果见 [c-adjudication-2027-01-02.csv](../../tests/e2e/baseline-188/results/c-adjudication-2027-01-02.csv)，截图与接口响应/原始日志/ZIP 见 [C 域补测记录](../../tests/e2e/baseline-188/results/c-adjudication-2027-01-02.md)。
- 通用脚本的通过仅表示该脚本中的断言通过。补测时先筛选 CSV 的「合并结果」为 `skipped` 的编号，按[执行说明](../../tests/e2e/baseline-188/README.md)核对已有证据或准备数据复测。

## 5. 演示录屏（DLV-06）

| 段 | 覆盖 | 时长 | 状态 | 链接 |
| --- | --- | --- | --- | --- |
| 科研侧 | UC-01～18 主流程 | — | 忽略（不产出） | — |
| 教学侧 | UC-19～24 主流程（含登录/角色选择） | — | 忽略（不产出） | — |

> 2027-01-02 状态表将 DLV-06 标为「忽略」，本报告不列录屏链接。如后续验收会另有决定，以验收会纪要为准。红线不变：不录入凭证、密钥、口令等敏感信息。

## 6. 缺陷清单与处置

> 详见 `docs/decisions/2026-12-31-M5-defect-list.md`。

| 编号 | 域 | 严重级 | 描述 | 状态 | 处置 |
| --- | --- | --- | --- | --- | --- |
| DEF-001 | D(契约/后端) | 高 | `/teach/frozen-documents` 端点路径与 openapi 契约不一致（实际挂 `/teach/samples/frozen-documents`），from-freeze 派生功能不可用 | 已修复并复测通过（D，2027-01-01） | A 修复后端路径并补回归（`e47f519`，5 项）；D 复测 D-19-04 通过，见 [A 的记录](2027-01-01-A-m5-followup.md) 与 [D 的记录](2026-12-31-M5-defect-list.md#def-001-修复记录2027-01-01) |
| DEF-002 | D(后端/作答) | 中 | 保存草稿新建 DRAFT 轮次遮蔽已提交作答的比对结果（`getComparison` 取最新作答） | 已修复并复测通过（D，2027-01-01） | D 新增 `findLatestSubmittedAnswer` 并切换比对查询（`b19e5b7`）；UC-22 浏览器 2/2 复测通过，见 [缺陷清单](2026-12-31-M5-defect-list.md#def-002-修复记录2027-01-01) |
| DEF-003 | D(后端/跟进) | 高 | `FollowupMapper.xml` 中 MyBatis OGNL `'R'` 字符比较异常，跟进练习候选接口返回 500 | 已修复并复测通过（D，2027-01-01） | `FollowupMapper.xml` 改用双引号字符串字面量（`a0b0ad1`）；B-184/B-186 复测通过，见 [缺陷清单](2026-12-31-M5-defect-list.md) |

B 域另有三项已关闭，详见[修正提交与复测依据](../../tests/e2e/baseline-188/results/annotation-B.md#首轮与复测)。DEF-B-01 涉及图示箭头，OBS-B-01 涉及过期版本的 HTTP 状态，OBS-B-02 涉及裁定开始后的撤回入口。

A 的观察项处置：OBS-B-01、OBS-B-02 已由 B 修复关闭；OBS-01～OBS-03（A/D/A）与 OBS-C-01～OBS-C-04（C）由 A 裁定延期并保留为已知限制，详见 [A 的处置记录](2027-01-01-A-m5-followup.md#三obs-处置结论)。D 缺陷清单中 DEF-001/002/003 均已修复并复测通过，状态列统一收口为「已关闭」及统一遗留清单仍待 D 完成。

C 域补测观察（非阻塞，待 D 汇总）：冻结后只读页的「论证结构图示」在历史裁定未回显时显示「已暂停展示」，但导出产物中 argument-diagram.svg/png/jpg 正常生成；该限制已写入 `docs/user-guide.md` §9。C 补测未发现新的阻塞缺陷。

## 7. 遗留风险

- 188 项基线仍有 28 个编号待核对或补测（公共 3、D 25）；D 汇总时需按编号合并，避免重复计数。
- C 域 B-139/B-140 判过基于 1 个分片的同步批量导出与分片下载；超过 50 份的异步 PENDING 与 500MB 拆片分支受数据量限制未实测，仅核对代码路径。
- C 域补测观察（非阻塞）：冻结后只读页「论证结构图示」在历史裁定未回显时显示「已暂停展示」，导出 SVG/PNG/JPG 正常；已写入用户手册 §9，待 D 纳入统一遗留清单。
- DLV-06 录屏按状态表标为忽略，无录屏产物；最终结论如需引用该项，应以验收会决定为准。
- 本报告仍为草稿：D 需确认最终结论与遗留风险，A 主持验收会并决定是否打 v1.0 标签；尚未作为通过结论发布。
- 延期观察项（OBS-01～03、OBS-C-01～04）保留为已知限制，详见用户手册与 A 记录；B 域观察项已关闭。

## 8. 验收会与标签

> 验收会尚未召开；待 D 定稿 M5 报告后由 A 主持，通过后按流程打 v1.0 标签。
