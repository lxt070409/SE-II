# SE-II · 法律论证标注与教学支持系统

软件工程与计算 II 课程项目 · 四人小组 · Vue 3 + Spring Boot 3

把法律论证的标注、裁定与教学练习从 Word 批注搬到一个可追溯、可比对、可导出的 Web 系统：教师建任务并指派，标注员切分文本、标注命题与关系，裁定员并排比对多份标注并冻结定稿，教学侧用标准答案组织练习、自动比对、给出一致率与班级学情。

> **当前状态**：设计与分工已完成，代码骨架开发中。仓库目前只有本文档与架构图，`web/`、`server/` 将按下方结构落地；快速开始中的命令是骨架完成后的目标形态。

## 功能范围

| 业务线 | 使用角色 | 主要内容 |
| --- | --- | --- |
| 任务与分配 | 教师 | 建任务、录入材料（纯文本粘贴或 txt）、指派标注员与裁定员、查看进度 |
| 标注执行 | 标注员 | 文本切分为片段、标注命题、打两级标签、拖拽连 S/A/J/M 关系、提交前校验 |
| 裁定与导出 | 裁定员 | 多版本并排、跨版本命题聚类、逐条采纳、冻结定稿、导出 JSON / CSV / Markdown |
| 教学支持 | 教师、学生 | 建标准答案、发布练习、学生作答、自动比对、一致率与班级学情 |

**本期不做**：PDF / Word 解析与 OCR、自动语义标注与模型推荐、学术级自动布局、Word / PDF 排版导出、成绩管理与排名、统一身份认证 / 短信 / 找回密码、Redis / 消息队列 / 集群与性能压测。

## 技术栈

| 层次 | 选型 | 说明 |
| --- | --- | --- |
| 前端 | Vue 3.4 · Vite 5 · Element Plus · Pinia · Axios · ECharts | 单页应用，hash 路由，打包后由后端托管 |
| 后端 | Java 17 · Spring Boot 3.3 · MyBatis-Plus · JWT | 按业务域分包，Controller / Service / Mapper 分层 |
| 数据库 | H2 文件库（默认）· MySQL 8（可选 profile） | H2 随包走，答辩机不用装数据库 |
| 构建 | Maven 3.9 · Node 20 | 依赖版本锁在 `pom.xml` 与 `package-lock.json` |
| 交付 | 前端 `dist` 打进 jar 的 `static/` | 目标机只需 JDK 17，`java -jar` 一条命令起 8080 |

## 系统架构

![系统分层与模块负责人](docs/architecture.png)

- 四层单向依赖：Vue 视图层 → Spring MVC 接口层 → Service 业务与算法层 → MyBatis-Plus 数据层。
- 开发期两个进程：Vite 5173 把 `/api` 代理到 8080，前后端各自热更新；交付期合成一个 jar。
- 前后端只通过 JSON 通信，谁都不 import 对方的代码；接口契约以 `docs/api.md` 为唯一依据。
- 切分、表达式、聚类、比对四类算法只用 JDK 集合，不依赖 Spring，可单独跑 `main` 验证。

## 目录结构

```text
SE-II/
├─ web/                          Vue 3 前端（dev 5173）
│  ├─ src/
│  │  ├─ api/                    axios 实例与按域封装的接口（auth/task/annotate/adjudicate/teaching）
│  │  ├─ components/             表达式输入、版本切换、空态等公共组件
│  │  ├─ router/                 路由表与登录/角色守卫
│  │  ├─ stores/                 Pinia：token、当前用户
│  │  ├─ views/                  login / task / annotate / adjudicate / teaching
│  │  └─ mock/                   接口未就绪时的 JSON 夹具
│  └─ vite.config.js             /api 代理到 8080
├─ server/                       Spring Boot 后端（dev 8080）
│  ├─ src/main/java/com/legal/annot/
│  │  ├─ common/                 Result、全局异常、JWT 拦截器、鉴权注解
│  │  ├─ task/                   controller / service / mapper / entity
│  │  ├─ annotate/
│  │  ├─ adjudicate/
│  │  └─ teaching/
│  ├─ src/main/resources/
│  │  ├─ application.yml         开发档（H2）
│  │  ├─ application-mysql.yml   MySQL 8 可选档
│  │  ├─ db/                     schema.sql、demo-data.sql
│  │  ├─ mapper/                 跨表查询 XML，按域分目录
│  │  └─ static/                 前端 dist 拷入位置
│  └─ pom.xml
├─ docs/                         接口契约与设计文档
├─ scripts/smoke.mjs             冒烟脚本：23 个接口跑一遍
├─ build.bat                     前端 build → 拷 static → mvn package
├─ start.bat                     开发拉起前后端 / 交付 java -jar
└─ README.md
```

## 快速开始

**环境要求**：开发机 JDK 17、Maven 3.9、Node 20；演示机只需 JDK 17。

后端（8080）：

```bash
cd server
mvn spring-boot:run
# 健康检查：http://localhost:8080/api/health
```

前端（5173，`/api` 已代理到 8080）：

```bash
cd web
npm install
npm run dev
# 打开 http://localhost:5173
```

交付打包与启动：

```bat
build.bat   :: 前端 build + 拷入 static + mvn package，产出 legal-annot.jar
start.bat   :: java -jar legal-annot.jar（默认 H2 demo 档），浏览器访问 8080
```

演示数据：教师 1 个、标注员 3 个、裁定员 2 个、学生 2 个，密码统一 `demo1234`；账号清单与种子数据将由 D0 的 `server/src/main/resources/db/demo-data.sql` 提供。

## 接口约定

| 前缀 | 归属 | 内容 |
| --- | --- | --- |
| `/api/auth/**`、`/api/tasks/**`、`/api/meta` | A | 登录、当前用户、任务 CRUD、指派、标签树 |
| `/api/annotate/**` | B | 版本片段、命题、关系、提交校验 |
| `/api/adjudicate/**` | C | 裁定台数据、冻结、三格式导出 |
| `/api/teaching/**` | D | 标准答案、练习、作答、比对与学情 |

- 统一响应：`{"code":0,"msg":"ok","data":...}`；`code` 非 0 表示业务失败，`data` 为 `null`。
- HTTP 状态码只表达传输与权限（401 / 403 / 404 / 409 / 500），业务错误一律 200 + `code`。
- 分页：请求 `page`（从 1 开始）、`size`（默认 20，最大 100）；响应 `data: {list, total}`。
- 时间格式 `yyyy-MM-dd HH:mm:ss`；数据库 `BIGINT` 主键在 JSON 中序列化为字符串。
- 鉴权：除登录外都带 `Authorization: Bearer <token>`，8 小时过期，401 由前端拦截器统一跳登录。

完整字段、示例与错误码将写入 `docs/api.md`（23 个接口，D0 冻结）。

## 分工

| 成员 | 业务线 | 模块（人时） | 交付 |
| --- | --- | --- | --- |
| A | 任务与分配 | M1 工程骨架与公共层（6h）<br>M2 认证·任务·分配（6h） | 两个工程能启动、登录与路由守卫、任务 CRUD 与指派 |
| B | 标注执行 | M3 标注工作台（8h）<br>M4 标注接口与算法（4h） | 切分、两级标签、关系拖拽、提交校验 |
| C | 裁定与导出 | M5 裁定台与导出（8h）<br>M6 聚类与比对（4h） | 并排比对、逐条采纳、冻结、三格式导出 |
| D | 教学与交付 | M7 教学模块（8h）<br>M8 测试与交付（4h） | 标准答案、练习、作答、比对、打包与冒烟 |

每人 12 人时、合计 48 人时；姓名以课程提交版为准。

## 开发节奏

六个开发日，每天 18:00 合一次主干；合入标准不是“写完了”，而是“主干还能启动、当天的动作能演一遍”。

| 日 | 目标 | 当天结束能跑通 |
| --- | --- | --- |
| D0 | 契约日：两个工程、`Result<T>`、错误码、表结构、`docs/api.md`、种子数据 | 8080 健康检查；5173 登录并看到空任务台 |
| D1 | 骨架日：任务创建/指派/任务台；切分与命题列表；教学页骨架 | 建任务 → 指派 → 标注员看到 → 切出 6 个片段 |
| D2 | 标注日：标签、关系表达式与拖拽、提交校验；标准答案表单 | 标 6 条命题、4 条关系，提交通过 |
| D3 | 裁定日：并排、聚类、逐条采纳；练习发布 | 两版并排 → 采纳一条 → 差异清单更新 |
| D4 | 定稿日：冻结、三格式导出；学生作答、比对、学情 | 冻结 → 导出三份 → 学生提交 → 一致率 |
| D5 | 交付日：全链路联调、演示档、jar 打包、README 与演示脚本 | 陌生目录一键起 8080，六步主流程 + 五步教学走通 |

## 开发约定

- 分支：`main` 保持可启动；功能在 `feat/<域>` 上做，每天 18:00 合入。
- 提交信息：`feat|fix|docs(<域>): 一句话`，一次提交只做一件事。
- 按域建包、按域建目录，不建全局 `controllers/`、`services/`、`api.js`。
- 公共件（`common/`、`router/`、`stores/`、`api/request.js`、`components/`）由 A 单人维护。
- 依赖锁版本，新增依赖先报备；单文件上限 Java 400 行、Vue 300 行。
- 契约先改文档：路径、字段、错误码先改 `docs/api.md`，前后端当天一起改完。

## 文档

- `docs/api.md`：接口契约（字段、示例、错误码），D0 冻结。
- 《代码系统层任务分工与接口设计（Vue + Spring Boot 版）》v2.0：模块划分、六处接缝、里程碑、验收与降级预案，随课程提交。

## 说明

课程项目，仅用于教学与学习；第三方素材与数据以课程提供为准。
