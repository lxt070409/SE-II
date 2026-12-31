# D 域教学与认证集成说明（M5）

## 范围

覆盖 D 负责的 UC-19～24 教学域（标准答案、练习发布、学生作答、比对反馈、班级学情）与认证域（登录 JWT 签发/解析、角色拦截），以及 D 的横向跨域边界：教学数据与科研标注库的物理隔离、from-freeze 派生对 C 域冻结快照的只读依赖。浏览器级黑盒脚本见 `tests/e2e/teach-login.md`。

## 本地执行方式

```powershell
# 后端（backend/；JDK 25，编译 release=17）
$env:JAVA_HOME='<JDK 路径>'
mvn -B test

# 若本机 MySQL 8 可用：先建库并导入 schema.sql + seed.sql，再开启真库门控
$env:XILITAI_DB_IT='1'
$env:DB_URL='jdbc:mysql://127.0.0.1:3306/xilitai?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai'
$env:DB_USERNAME='root'
$env:DB_PASSWORD='<本机口令>'
mvn -B test

# 覆盖率（coverage profile，产出 backend/target/site/jacoco/）
mvn -Pcoverage test

# 前端（frontend/）
npm ci
npm run build          # vue-tsc --noEmit && vite build
npm test               # node:test 回归（含 teach-m4.regression.ts 18 项）
```

`backend/src/test/resources/application-test.yml` 默认连接 `127.0.0.1:3306/xilitai`（root/root，可用 `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` 覆盖），与 CI 的 MySQL 8 服务一致。`ResearchTeachingIsolationIT` 使用只读查询验证表前缀隔离，不写数据、无事务回滚诉求。

## D 域自动化测试清单

| 测试类 | 项数 | 门控 | 覆盖内容 |
| --- | --- | --- | --- |
| `backend/src/test/java/com/xilitai/teach/SampleServiceTest.java` | 多项 | 无 | UC-19 样例：创建（自编/from-freeze 派生）、固化、列表/详情、非 owner 访问拒绝 |
| `backend/src/test/java/com/xilitai/teach/ExerciseServiceTest.java` | 多项 | 无 | UC-20 练习：发布/发布草稿/撤回、列表（教师/学生视角）、详情不泄露解释说明、时间窗校验 |
| `backend/src/test/java/com/xilitai/teach/AnswerServiceTest.java` | 多项 | 无 | UC-21/22 作答：保存草稿、提交、重复提交、比对结果（结论分布+逐条结论） |
| `backend/src/test/java/com/xilitai/teach/StatServiceTest.java` | 多项 | 无 | UC-23 学情：提交进度、结论分布、薄弱点、样本不足保护 |
| `backend/src/test/java/com/xilitai/teach/FollowupServiceTest.java` | 8 | 无 | UC-23 跟进练习：候选样例筛选、派生草稿（不自动发布）、时间窗/策略继承 |
| `backend/src/test/java/com/xilitai/teach/compare/DefaultCompareStrategyTest.java` | 9 | 无 | 五类命题结论（OK/MI/MU/LD/RD）+ 四类关系结论（RM/RX/RT/RR） |
| `backend/src/test/java/com/xilitai/teach/TeachAuthorizationTest.java` | 多项 | 无 | 双层权限断言：Controller 角色门禁 + Service 范围断言（非 owner/非本人/跨角色） |
| `backend/src/test/java/com/xilitai/teach/ResearchTeachingIsolationTest.java` | 3 | 无 | 科研/教学物理隔离静态契约（mapper XML 表前缀 tch_/res_/sys_ 不相交） |
| `backend/src/test/java/com/xilitai/teach/ResearchTeachingIsolationIT.java` | 3 | `XILITAI_DB_IT=1` | 真库验证 information_schema 表前缀隔离 + 教学写入只落 tch_ 表 |
| `backend/src/test/java/com/xilitai/adjudication/service/FrozenSnapshotQueryServiceTest.java` | 19 | 无 | from-freeze 只读查询：listDocuments/findSummary/load 映射、空列表、命中/未命中、快照解析异常（C 补 15 用例 + D 补 4 用例） |
| `backend/src/test/java/com/xilitai/auth/AuthServiceTest.java` | 多项 | 无 | UC-24 登录：口令校验、角色、锁定、令牌签发 |
| `backend/src/test/java/com/xilitai/auth/AuthControllerWebTest.java` | 多项 | 无 | 登录/登出/me 接口层（standalone MockMvc） |
| `backend/src/test/java/com/xilitai/common/security/JwtTokenProviderTest.java` | 多项 | 无 | JWT HS256 签发/解析、过期、伪造 |
| `backend/src/test/java/com/xilitai/common/security/JwtAuthInterceptorTest.java` | 多项 | 无 | 拦截器白名单、角色校验 |
| `backend/src/test/java/com/xilitai/common/security/SecurityServiceTest.java` | 多项 | 无 | 角色断言、越权 |
| `backend/src/test/java/com/xilitai/common/web/MockTokenAuthFilterTest.java` | 多项 | 无 | mock token 双轨解析（三段式/旧两段式） |
| `frontend/tests/teach-m4.regression.ts` | 18 | 无 | UC-19～23 API 封装层（MSW inline handler） |

## 跨域集成点

| 交接 | 入口 | 验证 |
| --- | --- | --- |
| C→D from-freeze | `FrozenSnapshotQueryService`（adjudication 域）只读查询 `res_freeze_snapshot` + `res_document`，D 域 `SampleController` 注入后提供 `GET /teach/frozen-documents`（列表）+ `GET /teach/frozen-documents/{docId}`（命题/关系预览）；教师逐条填解释说明后 `POST /teach/samples/from-freeze` 生成 DRAFT 样例 | `FrozenSnapshotQueryServiceTest`、`SampleServiceTest#createFromFreeze*`；只读查询属 C 域，需 C 评审 |
| D↔C 物理隔离 | 教学表 `tch_*`（13 表）与科研表 `res_*`（20 表）、共用 `sys_*`（4 表）物理隔离，教学写入只落 tch_，from-freeze 派生不写科研表 | `ResearchTeachingIsolationTest`（静态）+ `ResearchTeachingIsolationIT`（真库门控） |
| A→D 认证 | 所有 D 域 Controller 调用 `securityService.requireRole`/`requireAnyRole`（TEACHER/STUDENT）；JWT 由 `common/security` 签发解析，mock token 双轨兼容 | `JwtTokenProviderTest`、`JwtAuthInterceptorTest`、`MockTokenAuthFilterTest`、`TeachAuthorizationTest` |
| D→B/C CompareStrategy | D 定义 `CompareStrategy` 接口 + `DefaultCompareStrategy` 默认实现（五类命题+四类关系结论），供 B/C 复用 | `DefaultCompareStrategyTest` |

## CI 执行与本地限制

- `.github/workflows/ci.yml` 的 Backend job 启动 MySQL 8 服务（root/root，库 `xilitai`），导入 `schema.sql` + `seed.sql`，设置 `XILITAI_DB_IT=1` 后执行 `mvn -B test`；随后运行 `tests/contract/check_db_it_executed.py`，要求每个门控测试类都有 surefire 报告且 `tests>0 / skipped=0 / failures=0`，当前共 8 个门控类（含 `ResearchTeachingIsolationIT`）。
- 2026-12-30 本地环境：MySQL 8 root 口令非默认、Docker daemon 未启动，按项目约定不猜测/修改本机数据库口令；因此本地真库门控整类跳过，真库通过结论以 CI 执行结果为准。
- 前端 `npm test` 回归 113 项（含 `teach-m4.regression.ts` 18 项）；`npm run build` 成功。
- 未在本地执行：浏览器黑盒脚本（`tests/e2e/teach-login.md`）与 188 项 CDP/原型基线；这些属于 M5 统一验收材料，由 D 汇总，不在本地伪造通过记录。

## 已知边界

- 教学域浏览器验收和截图/录屏需在集成环境按 `tests/e2e/teach-login.md` 复测并填写记录。
- 真库门控用例（`ResearchTeachingIsolationIT`）在本地未运行，结论以 CI 执行结果为准。
- from-freeze 派生依赖科研侧已有冻结定稿文书；黑盒复测前需按 C 域流程准备一条已冻结文书（`res_freeze_snapshot` 有 payload）。
- 单测覆盖率 ≥70% 尚未接入 CI 门禁；D 域覆盖率在 M5 验收阶段按 `-Pcoverage` 全量重跑归档（见任务 37）。
