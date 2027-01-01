# B 域工作台 Edge 验收复跑

使用临时本机 MySQL 8 库和虚构数据。脚本会写入测试任务、提交、裁定和不可逆冻结记录，仅在专用验收库运行。不要使用共享库。每次执行需要新的任务和空的输出目录。

1. 依次导入仓库的 schema.sql、seed.sql 和本目录的 annotation-fixture.sql。记录最后一条查询输出的任务 ID。该文件给本地未分配裁定者复用种子裁定者的演示凭证，创建四份文书。若重复测试请优先使用新建的库。
2. Spring Boot 连接该库，在本机 8080 启动，关闭模拟认证。前端执行 `npm ci`、`npm run api:generate`、`VITE_USE_MOCK=false npm run dev -- --host 127.0.0.1 --port 5173 --strictPort`，使用默认代理。确保本机已安装 Edge。
3. 本目录执行 `npm ci`。仅在当前终端通过环境变量提供三个本地测试账号对应的口令，变量为 `PW_annotator`、`PW_annotator2`、`PW_adjudicator`。不要将口令、登录态、失败页面快照或 trace 写入仓库。
4. 设置 `ANNOTATION_TASK` 为新建任务的数值 ID，`OUT` 为已创建的空目录的绝对路径。输出目录放在工作树外。命令使用同一个 Edge 项目和一个 worker，按文件中的先后顺序执行。

```sh
export BASE_URL=http://127.0.0.1:5173
: "${ANNOTATION_TASK:?缺少测试任务编号}" "${OUT:?缺少证据目录}"
export ANNOTATION_TASK OUT
node_modules/.bin/playwright test annotation.spec.js --project=edge --workers=1 --reporter=line --output="$OUT/playwright"
```

第一项执行工作台全流程和 UC-15 交叉复验，第二项复查页面与导出 SVG 的箭头是否停在目标外框旁。没有指定测试任务和输出目录时两项跳过，不计作通过。脚本断言失败时保留真实失败结果，排查对应步骤后换新数据复跑。检查 checks.jsonl 的各项观测、network.jsonl 的请求状态、arrow-check.json 的遮挡检测、PNG、SVG 和数据库记录。前一项通过不代表图示视觉验收通过。B-089 的 HTTP 状态按契约核对，B-090 同时校验裁定前可撤回、裁定后入口消失和服务端拒绝结果。
