# 2026-12-14 设计说明书与契约对齐修复

## 背景

《项目设计说明书_v1.1.docx》与仓库 `contracts/openapi.yaml`、`README.md`、CI 配置存在 9 处口径不一致。本次以仓库契约为准修订设计说明书（版本仍为 V1.1，表 D-1 追加校核行），并将决定固化在本记录中。

## 决定

1. **响应与错误码以仓库为准**：统一 `{code, message, data}`，成功 `code=0`，失败为非零 4 位业务码 + `message` + `data=null`；不使用 `error` 字段、不在响应体返回 `traceId`；错误码分段为 10xx 认证、20xx 任务、30xx 标注、40xx 裁定与成果、50xx 教学、90xx 通用。
2. **契约先行**：`contracts/openapi.yaml` 为唯一事实源；`operationId` 统一 `域.动词`；CI 生成 `contracts/generated` 与 `frontend/src/api/generated`；表 4-2 按契约重写为 51 条，路径参数使用描述名 `{taskId}` / `{docId}` 等。
3. **裁定与导出接口口径**：关系裁定复用 `adjudication.decide`（`itemType=RELATION`）；单文书导出统一 `POST /documents/{docId}/exports`；质量统计统一 `GET /quality/stats`；批量导出、统计报表导出、关系布局持久化、学情读接口由对应 owner 在 v1 冻结前补契约。
4. **数据表与裁定枚举**：关系布局表统一 `res_relation_layout`；`res_adjudication.item_type` 为 `VARCHAR(16)`，取值 `PROPOSITION/RELATION`；`item_key` 为 `VARCHAR(64)`；`decision` 统一 `SELECT_VERSION/MERGE/CREATE_NEW/EXCLUDE`，移除专家裁决；提交索引改为非唯一普通索引以保留同轮历史。
5. **工具链与职责**：JDK 25（编译 `release 17`）、Node.js 24，与 README/CI 一致；C 负责第 7.1—7.8 节及比对、导出统计服务，A 负责管理端（含导出统计页）与契约。

## 后续

- 设计说明书主键/引用列仍为 `CHAR(32)`，契约 ID 为 `int64`（`BIGINT`），需 C 确定 schema 口径后统一。
- 待补契约：UC-10 布局持久化、UC-23 学情读接口、批量导出与统计报表导出。

## 修订文件

- `C:/Users/24569/Desktop/大二/软件工程与计算II/项目设计说明书_v1.1.docx`（仓库外文档，未纳入 Git）。
- 备份：`C:/Users/24569/AppData/Local/Temp/项目设计说明书_v1.1.docx.before-docfix-20261214.docx`。
