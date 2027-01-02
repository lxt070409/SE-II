# 188 基线 Playwright 跑器

> D-D1-02 产出：Playwright + 本机 Edge 跑器骨架。独立依赖，不侵入前端构建。

## 前置

- 本机已装 Edge（跑器用 `channel: msedge`）。
- Node ≥ 20（本机 v22）。
- 前端 dev 已起（`http://localhost:5173`，`/api` 代理到 `http://localhost:8080`）。
- 后端已起（`http://localhost:8080`），MySQL 8 已按 schema/seed 初始化。

## 首次安装

```bash
cd tests/e2e/baseline-188/runner
npm install
npx playwright install msedge   # 若 Edge 驱动未就绪
```

## 统一运行命令

```bash
# 冒烟（无后端依赖，验证骨架通）
npm run smoke

# 登录冒烟（需真实后端 + SMOKE_FULL=1）
SMOKE_FULL=1 npm run smoke

# 只选择 188 个基线编号。未满足前置条件的项会跳过。
npm test -- specs/common.spec.js specs/a-admin.spec.js specs/b-workbench.spec.js specs/c-adjudication.spec.js specs/d-teach.spec.js

# 按域运行（公共 / A 管理 / B 工作台 / C 裁定 / D 教学）
npx playwright test specs/common.spec.js
npx playwright test specs/a-admin.spec.js
npx playwright test specs/b-workbench.spec.js
npx playwright test specs/c-adjudication.spec.js
npx playwright test specs/d-teach.spec.js

# 按编号过滤（示例：跑 D 域某条）
npx playwright test specs/d-teach.spec.js --grep "B-160"
```

## 188 条 spec 说明

直接运行未限定文件的 `npm test` 还会收集冒烟和专项测试。按编号汇总请用上面的五文件命令，再按[复跑与证据对接说明](../README.md)合并专项记录。

- 5 个 spec 文件对应 `baseline-188.csv` 的 5 个域：`specs/common.spec.js`（公共 18）、`a-admin`（A 域 48）、`b-workbench`（B 域 38）、`c-adjudication`（C 域 42）、`d-teach`（D 域 42）。
- 编号 B-001 ~ B-188 与 CSV 一一对应，连续无重复。
- **可自动化断言**（页面可达、表单渲染、角色拦截、登录/登出/导航等）用真实 `expect` 断言。
- **依赖真实业务数据**（已发布任务、已导入文书、冻结快照、多账号协作等）的用例用 `test.skip()` 标注前置条件，实机验收时按 CSV 的「操作步骤」准备数据后，去掉对应 `test.skip()` 放开执行。
- 每条测试标题即 `B-编号 检查点名`，与 CSV 的「交互检查点」列一致。

## 环境变量

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `BASE_URL` | `http://localhost:5173` | 前端地址 |
| `API_BASE` | `http://localhost:8080/api/v1` | 后端地址 |
| `SMOKE_FULL` | 空 | 置 1 开启依赖后端的冒烟 |
| `SMOKE_USER` / `SMOKE_PASS` | teacher / teacher123 | 登录冒烟账号（仅角色标识） |

## 登录态复用

`helpers/login.js` 提供真实 JWT 登录辅助，把 token 写入 `state/*.json`，playwright 通过 `storageState` 复用，避免逐条重复登录。口令仅从环境变量传入，不写死进仓库文件。

## 目录约定

- `playwright.config.mjs` — 配置（Edge channel、baseURL、报告输出）
- `helpers/login.js` — 登录辅助 + 演示账号表
- `smoke.spec.js` — 冒烟
- `specs/` — 188 条基线分域 spec（common/a-admin/b-workbench/c-adjudication/d-teach）
- `state/` — 登录态文件（gitignore）
- `playwright-report/` — 报告（gitignore）
- `test-results/` — 失败用例截图/录像/trace（gitignore）

## 本轮范围

- 本轮不进 CI 门禁（M5 决策 M-04）。
- 188 条基线已接入 spec；真实数据依赖项以 `test.skip()` 标注，D2 实机验收时按需放开。
- 结果按 `../acceptance-template.md` 第四节回填到 `../results/`，证据落 `../evidence/`。
