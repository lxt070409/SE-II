# 法律论证标注与教学支持系统 · 析理台

软件工程与计算 II · 项目分工与对接说明 v1.4（2026-12-08）

面向法学论证教学与研究的标注平台：管理员创建任务、导入文书并确认提取结果；标注员把文书切分为片段、标注命题与关系、绘制论证图示并提交；裁定者对多轮标注做比对、逐条裁定并冻结定稿；成果侧导出数据与质量统计。教学侧用标准答案组织练习、自动比对并给出一致率与班级学情，教学数据与科研标注库相互隔离。

> **当前状态**：仓库目录已按《项目分工与对接说明》第 12 章建好（空目录用 `.gitkeep` 占位），代码从 M0 起按里程碑落地。快速开始中的命令是 M0 的目标形态。

## 用例与分工

| 成员 | 用例包 | 用例 | 业务域 | 主责交付 |
| --- | --- | --- | --- | --- |
| A | P1 用户与任务管理 | UC-01～06 | 任务创建、文书导入与提取确认、标签体系、分配、用户与班级、领取工作台 | 任务域 API + 管理端前端 + 解析模块 |
| B | P2 正式标注 | UC-07～12 | 切分、命题标注、关系标注、论证图示、提交、待裁定清单 | 标注工作台前端 + 标注域 API + 图示组件 |
| C | P3 冲突裁定 + P4 成果与质量 | UC-13～18 | 多版本比对、命题/关系裁定、冻结定稿、导出、质量统计 | 裁定域 API + 导出引擎 + 统计服务（裁定页面由 B 实现） |
| D | P5 教学练习 + 登录 | UC-19～24 | 标准答案、练习发布、学生作答、比对反馈、班级学情、登录 | 教学域全栈 + 认证服务 + 测试体系 |

科研侧流程不可逆，按 A→B→C 交接：创建 → 标注 → 裁定 → 冻结 → 导出。教学侧（D）数据独立，不进入科研标注库。

横向职责与备份：A 项目负责人（契约 owner、CI、里程碑），备份 C；B 前端负责人（组件库、视觉规范），备份 D；C 数据负责人（数据模型、导出格式、持久化规范），备份 A；D 质量负责人（测试计划、188 项回归基线、验收），备份 B。每个 UC 的 PR 由备份成员评审。

## 技术选型

| 层 | 选型 | 说明 |
| --- | --- | --- |
| 前端 | Vue 3 + Vite + Pinia + Vue Router，TypeScript，SVG 自绘图示 | 组件化与状态管理；视觉 token 与组件样式继承原型 `DESIGN.md`（天青浅蓝玻璃版） |
| 后端 | Spring Boot 3 + MyBatis + MySQL 8 | Controller / Service / Mapper 三层；统一响应、全局异常、参数校验、事务与权限拦截 |
| 文件解析 | 独立 `parse` 模块：TXT / DOCX / PDF | PDF 尽力提取，不完整时返回可读原文供管理员人工修正，不阻塞任务创建 |
| 认证 | JWT Bearer + `role` claim | 角色 `ADMIN` / `ANNOTATOR` / `ADJUDICATOR` / `TEACHER` / `STUDENT`；同一账号可兼任，授权以任务/班级为范围 |
| 契约 | `contracts/openapi.yaml` | 契约先行，唯一事实源；前端未冻结前用 msw mock |
| 测试 | JUnit 5 · Vitest · CDP 回归 | 白盒覆盖 ≥70%，黑盒 24 用例，原型 188 项交互基线 |

## 仓库结构

第 12 章的 `xilitai/` 即本仓库根目录；方括号内为目录 Owner，路径同时作为 CODEOWNERS 条目。

```text
SE-II/
├─ frontend/                      Vue 3 + Vite
│  ├─ src/api/                    [各域] auth/task/annotation/adjudication/export/teach.ts
│  ├─ src/styles/                 [B] tokens.css
│  ├─ src/components/             [B] GlassCard / Drawer / Modal / Toast / SegTools
│  │  └─ diagram/                 [B] SVG 论证图示组件
│  ├─ src/stores/                 [各域] Pinia：auth=D，其余=域 Owner
│  ├─ src/router/                 [B] 路由与角色守卫（消费 D 认证）
│  └─ src/views/
│     ├─ admin/                   [A] UC-01～06、17
│     ├─ workbench/               [B] UC-07～12
│     ├─ adjudication/            [B] UC-13～16 页面（API 由 C 提供）
│     └─ teach/                   [D] UC-19～23
├─ backend/                       Spring Boot 3，包根 com.xilitai
│  └─ src/main/
│     ├─ java/com/xilitai/
│     │  ├─ common/web/           [A] 统一响应 / 全局异常 / ErrorCode
│     │  ├─ common/security/      [D] JWT 解析 / role 拦截器
│     │  ├─ auth/                 [D] 登录 UC-24
│     │  ├─ task/                 [A] 任务域 UC-01～06
│     │  ├─ parse/                [A] ParserFactory + Txt/Docx/PdfParser
│     │  ├─ annotation/           [B] 标注域 UC-07～12
│     │  ├─ adjudication/         [C] 裁定域 UC-13～16 + AdjudicationFlow
│     │  ├─ export/               [C] 导出引擎 + 质量统计 UC-17、18
│     │  └─ teach/                [D] 教学域 UC-19～23 + CompareStrategy
│     └─ resources/
│        ├─ mapper/               [各域] MyBatis XML，按域分子目录
│        └─ db/                   [C] schema.sql + 迁移脚本
├─ contracts/
│  ├─ openapi.yaml                [A] 契约唯一事实源（第 11 章清单）
│  └─ generated/                  [CI] TS 类型 / DTO 接口，禁止手改
├─ docs/                          [A] 需求 / 用例 / 本说明 / 里程碑报告
│  ├─ DESIGN.md                   [B] 视觉规范
│  └─ data-dictionary.md          [C] 数据字典
├─ tests/
│  ├─ unit/                       [各成员] 本域白盒单测 ≥70%
│  ├─ integration/                [D 牵头] B+C / A+D / C+A 结对脚本
│  └─ e2e/                        [D] 黑盒 24 用例 + CDP 188 项基线
├─ .github/workflows/             [A] lint → 单测 → 契约校验 → 集成 → e2e
├─ .gitignore
└─ README.md
```

## 快速开始（M0 目标）

环境：JDK 17、Maven 3.9、Node 20、MySQL 8。

```bash
# 1. 初始化数据库（schema 由 C 维护，seed 脚本随 M0 提供）
mysql -u root -p < backend/src/main/resources/db/schema.sql

# 2. 后端：http://localhost:8080/api/v1
cd backend
mvn spring-boot:run

# 3. 前端：http://localhost:5173，/api 代理到 8080
cd frontend
npm install
npm run dev
```

契约冻结（M1）前，前端在 `frontend/src/api/` 用 msw mock 开发；契约冻结后逐个域切真实接口。

## 接口契约

- 统一前缀 `/api/v1`；响应体 `{code, message, data}`，分页 `data` 为 `PageVO`。
- 错误码分段：`10xx` 认证、`20xx` 任务、`30xx` 标注、`40xx` 裁定、`50xx` 教学、`90xx` 通用；常量集中在 `ErrorCode` 枚举。
- 认证：`Authorization: Bearer <token>`，JWT 携带 `role` claim；授权按任务/班级范围判断。
- 分页 `page` / `size`；时间统一 ISO 8601。
- 命名：`operationId` 为「域.动词」（如 `task.create`、`annotation.submit`），CI 据此生成前端函数名与后端 Controller 方法名；请求体 `XxxRequest`，响应 `XxxVO`，枚举全大写、类型 PascalCase。
- 契约变更只改 `contracts/openapi.yaml`，由 A 评审合入并周知全员；`contracts/generated/` 只允许 CI 写入。

## 数据归属

| 聚合 / 表 | Owner | 说明 |
| --- | --- | --- |
| task、document、label_config、assignment、user、class | A | 任务与资源；标签体系绑定指南版本 |
| segment_version、proposition、relation、submission_round | B | 切分版本与标注轮次；提交后进入待裁定 |
| adjudication_decision、freeze_snapshot、export_record、quality_stat | C | 裁定与冻结不可变快照；导出记录保留指南版本 |
| teach_answer、exercise、student_submission、compare_report | D | 教学独立库表，不与科研表互写 |

跨聚合只引用 ID，不做跨 owner 联表；统计类跨域读取由 C 提供视图或读接口。`schema.sql` 由 C 维护，各域提交本域 DDL 变更 PR。

## 里程碑

| 里程碑 | 周 | 内容 | 出口条件 |
| --- | --- | --- | --- |
| M0 | W1 | 仓库骨架、schema v1、openapi v0、登录 mock、CI | 四人本地跑通前后端空壳，CI 绿 |
| M1 | W2 | 契约冻结 v1；UC-24 真实登录；UC-01～06 任务域 | 契约冻结；任务可建、文书可导入并完成提取确认 |
| M2 | W3–4 | UC-07～12 标注闭环 | 两人独立标注同一文书可提交并进入待裁定；B+C 结对演示通过 |
| M3 | W5 | UC-13～16 比对、两轮裁定、冻结 | 冻结后命题集不可变，统计可读，全流程演示通过 |
| M4 | W6 | UC-17～18 导出与统计；UC-19～23 教学闭环 | 导出含指南版本；科研/教学隔离验证；24 用例全部可演示 |
| M5 | W7 | 全量回归与验收 | 黑盒 24 用例逐条过、单测 ≥70%、188 项基线回归、演示录屏 |

单个 UC 的完成定义：代码合入 `develop` + 单测绿 + 黑盒用例脚本留档 + openapi 与文档同步 + 备份成员评审通过。

## 协作约定

- 分支：`main`（验收）/ `develop`（集成）/ `feat-成员-UC号`（如 `feat-b-uc08`）。
- 提交：`feat(UC-08): 命题标注保存`；PR 评审人固定为该 UC 的备份成员。
- 节奏：每日 15 分钟站会；周三、周日晚集成窗合 `develop`，跑集成测试与冒烟；每个里程碑打 tag `M0`～`M5`。
- 跟踪：每个 UC 一个 issue，状态为待开发/开发中/待评审/待验收/完成；阻塞超过一天升级给 A。
- 环境：`docs`/`backend` 的 schema 与 seed 统一初始化；前端 dev 代理 `/api` → 8080；CI 跑单测 + openapi 校验。

## 测试与验收

- 白盒：各成员本域单测，覆盖 ≥70%；重点边界为切分引号保护、关系循环检测、一致率取整、冻结不可变、导出文件名保留。
- 黑盒：按 UC 主流程与分支写等价类/边界/判定表用例，随 PR 提交，共 24 条。
- 集成：B+C 标注→裁定交接、A+D 权限矩阵与科研/教学隔离、C+A 导出携带指南版本，结对脚本放 `tests/integration/`。
- 回归：D 维护 CDP 回归跑器，按需求附录 C 反向索引逐 REQ 核对，M5 出验收报告与演示录屏。

## 目录归属规则

目录树路径即 CODEOWNERS 条目；跨域修改他人目录必须经该目录 Owner 评审。`contracts/generated/` 只由 CI 写入；`schema` 变更由各域 Owner 提 DDL PR、C 合入 `schema.sql`；前端新增页面先落对应 `views/` 子目录，公共组件下沉 `components/` 并由 B 评审。

## 文档

- `contracts/openapi.yaml`：接口契约唯一事实源（第 11 章端点清单）。
- `docs/DESIGN.md`：视觉规范（天青浅蓝玻璃版）。
- `docs/data-dictionary.md`：数据字典。
- 本 README：仓库结构、分工、里程碑与协作口径。

## 说明

课程项目，仅用于教学与学习。
