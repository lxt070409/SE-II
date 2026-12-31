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

# 运行全部基线脚本（后续逐步接入 baseline-188.csv 逐条 spec）
npm test
```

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
- `state/` — 登录态文件（gitignore）
- `playwright-report/` — 报告（gitignore）

## 本轮范围

- 本轮不进 CI 门禁（M5 决策 M-04）。
- 仅骨架 + 冒烟；188 条逐条 spec 在 D2 按 `baseline-188.csv` 逐步接入。
