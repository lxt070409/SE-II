# 2026-12-30 基线口径矛盾修复（前端 113 项 / 4002 HTTP 409 / 占位清理）

- 日期：2026-12-30
- 负责人：A（契约 owner / 文档基线）
- 基线：develop `a73a818`（分歧文档同步 v2.4 / 设计说明书 V2.1 提交）
- Box 文档：项目分工与对接说明 v2.4、项目设计说明书 V2.1（同版本号就地更新并重传，旧版本文件保留）

## 修复内容
1. 前端回归计数统一为 113 项：`adjudication-m3.regression.ts` 实际为 22 项（此前多处按 21 项统计），7 个回归文件合计 113 项；同步更新 `README.md`、`tests/integration/admin-m5.md`、`docs/decisions/2026-12-30-doc-sync-v2.4.md` 及两份 Box 文档（分工说明表 0/表 6/正文目录树，设计说明书测试/目录树/表 3-2/表 12-x 与修订记录 2.1 行）。
2. 4002（裁定状态不允许该操作）HTTP 状态统一为 409：`ErrorCode.ADJUDICATION_STATUS_INVALID` 映射 `HttpStatus.CONFLICT`；修正 `tests/e2e/adjudication-export.md`、`tests/contract/adjudication-export-cases.md`、`docs/decisions/2026-12-23-M4-gap-closure.md` 中残留的 400/4002；同步前端 MSW `frontend/src/mocks/exportHandlers.ts` 未冻结、无冻结文书、未完成下载/多分片下载等分支 400→409，并同步 `frontend/tests/admin-m4.regression.ts` 的 4 处状态断言；保持导出过期 410 与既有 `quality.stats`/导出参数 400/9002 不变。
3. 清理错误码/契约占位描述：`ErrorCode.java` 类注释由“M1 冻结/M0 最小集合”改为 52 个已落地错误码说明，`40xx 裁定（C 域占位）` 改为 `40xx 裁定（C 域）`；删除 `contracts/openapi.yaml` 中未被引用的 `ObjectBody`（M0 占位请求体）schema。
4. 前端本地下载地址校验将误用的业务码 4002 改为 9002（参数校验失败），与同函数其他非法 URL 分支一致；无测试依赖该本地 code。
5. 检索确认：源码/文档无 `400/4002`、`40xx 占位`、`M3 待补`、`M0 占位请求体` 等过时口径；`M0 占位` 仅保留在 `docs/placeholder-m0-d/` 历史存档与 README 说明中；`docs/decisions/2026-12-24-single-doc-export-freeze.md` 中 112 项为历史快照，按决策记录只追加原则保留不改。

## 验证（2026-12-30）
- 后端：`mvn -B test`（JDK 25，release=17）通过，53 个测试类、502 tests，0 failures / 0 errors，执行 457 项、跳过 8 个门控真库类共 45 项（本地未设 `XILITAI_DB_IT=1`，ci.yml 注入 MySQL 8 服务后执行并断言）。
- 前端：`npm run build` 成功；`npm test` 为 113 tests、113 pass、0 fail（本轮已重跑 `admin-m4.regression.ts` 等全部回归）。
- 契约/静态校验（5 脚本均 exit 0）：`check_openapi.py` 58 paths / 72 operations / 72 unique operationIds / 732 refs；`check_error_codes.py` 52 codes 与 `ErrorCode.java` 完全一致；`check_mapper_sql.py` 39 表 / 20 mapper / 180 语句 / 19 处 seed INSERT / 2 个指南版本；`check_security.py` 通过（610 文件）；`check_db_it_executed.py` 发现 8 个门控类（未设 DB_IT 不做执行断言）。
- Box：`项目设计说明书_v2.1.docx`（974531B）与 `项目分工与对接说明_v2.4.docx`（45556B）上传成功，云端 size 与本地一致、mtime 更新、无 `(1)` 副本；两份文档转出文本核对无 `112 项`、无 `adjudication-m3 21 项`，设计说明书 `T1120` 未被误改。

## 未覆盖项
- 本地未执行真库门控 45 项（本机 MySQL root 口令非默认、Docker daemon 未启动，按约定不猜测/修改口令），以 CI 的 MySQL 8 服务为准。
- 浏览器黑盒验收、原型 188 项 CDP 基线、演示录屏不在本轮口径修复范围，仍由 D 在 M5 统一组织。