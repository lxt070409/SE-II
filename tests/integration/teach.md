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
| `backend/src/test/java/com/xilitai/teach/SampleServiceTest.java` | 7 | 无 | UC-19 样例：详情 owner 校验、固化五项校验（通过/失败聚合 5004/已固化拒绝）、from-freeze 派生（复制标签与解释/解释缺失重复越界 9002/零关系可固化） |
| `backend/src/test/java/com/xilitai/teach/ExerciseServiceTest.java` | 11 | 无 | UC-20 练习：发布/发布草稿/撤回、列表（教师/学生视角）、详情不泄露解释说明、时间窗校验 |
| `backend/src/test/java/com/xilitai/teach/AnswerServiceTest.java` | 9 | 无 | UC-21/22 作答：保存草稿、提交、次数用尽、比对结果（结论分布+逐条结论） |
| `backend/src/test/java/com/xilitai/teach/StatServiceTest.java` | 5 | 无 | UC-23 学情：提交进度、结论分布、薄弱点、样本不足保护 |
| `backend/src/test/java/com/xilitai/teach/FollowupServiceTest.java` | 8 | 无 | UC-23 跟进练习：候选样例筛选、派生草稿（不自动发布）、时间窗/策略继承 |
| `backend/src/test/java/com/xilitai/teach/compare/DefaultCompareStrategyTest.java` | 10 | 无 | 五类命题结论（OK/MI/MU/LD/RD）+ 四类关系结论（RM/RX/RT/RR）+ 范围偏移标签不同优先判 LD |
| `backend/src/test/java/com/xilitai/teach/TeachAuthorizationTest.java` | 8 | 无 | 双层权限断言：Controller 角色门禁 + Service 范围断言（非 owner/非本人/跨角色） |
| `backend/src/test/java/com/xilitai/teach/ResearchTeachingIsolationTest.java` | 3 | 无 | 科研/教学物理隔离静态契约（mapper XML 表前缀 tch_/res_/sys_ 不相交） |
| `backend/src/test/java/com/xilitai/teach/ResearchTeachingIsolationIT.java` | 3 | `XILITAI_DB_IT=1` | 真库验证 information_schema 表前缀隔离 + 教学写入只落 tch_ 表 |
| `backend/src/test/java/com/xilitai/adjudication/service/FrozenSnapshotQueryServiceTest.java` | 18 | 无 | from-freeze 只读查询：listDocuments/findSummary/load 映射、空列表、命中/未命中、快照解析异常（D 补 4 用例 + C 补 14 用例） |
| `backend/src/test/java/com/xilitai/auth/AuthServiceTest.java` | 8 | 无 | UC-24 登录：口令校验、角色、锁定、令牌签发 |
| `backend/src/test/java/com/xilitai/auth/AuthControllerWebTest.java` | 3 | 无 | 登录返回令牌、/me 返回当前用户（有效 JWT）、登录缺字段校验错误（standalone MockMvc） |
| `backend/src/test/java/com/xilitai/common/security/JwtTokenProviderTest.java` | 2 | 无 | JWT HS256 往返签发/解析（sub/roles/activeRole）+ 短密钥拒绝 |
| `backend/src/test/java/com/xilitai/common/security/JwtAuthInterceptorTest.java` | 5 | 无 | JWT 解析绑定上下文/清理、mock token 双轨（启用/禁用/无绑定上下文 1001）、无效 token 拒绝 |
| `backend/src/test/java/com/xilitai/common/security/SecurityServiceTest.java` | 3 | 无 | requireRole/requireAnyRole 按激活角色断言（非角色并集）+ null 上下文 1001 |
| `backend/src/test/java/com/xilitai/common/web/MockTokenAuthFilterTest.java` | 6 | 无 | mock token 双轨：三段式激活角色优先、旧两段式按 userType 解析主角色、越权/无角色/停用用户拒绝、开关禁用 |
| `frontend/tests/teach-m4.regression.ts` | 18 | 无 | UC-19～23 API 封装层（MSW inline handler） |

## 跨域集成点

| 交接 | 入口 | 验证 |
| --- | --- | --- |
| C→D from-freeze | `FrozenSnapshotQueryService`（adjudication 域）只读查询 `res_freeze_snapshot` + `res_document`，D 域 `SampleController` 注入后提供 `GET /teach/frozen-documents`（列表）+ `GET /teach/frozen-documents/{docId}`（命题/关系预览）；教师逐条填解释说明后 `POST /teach/samples/from-freeze` 生成 DRAFT 样例 | `FrozenSnapshotQueryServiceTest`、`SampleServiceTest#createFromFreeze*`；只读查询属 C 域，需 C 评审 |
| D↔C 物理隔离 | 教学表 `tch_*`（13 表）与科研表 `res_*`（22 表）、共用 `sys_*`（4 表）物理隔离，教学写入只落 tch_，from-freeze 派生不写科研表 | `ResearchTeachingIsolationTest`（静态）+ `ResearchTeachingIsolationIT`（真库门控） |
| A→D 认证 | 所有 D 域 Controller 调用 `securityService.requireRole`/`requireAnyRole`（TEACHER/STUDENT）；JWT 由 `common/security` 签发解析，mock token 双轨兼容 | `JwtTokenProviderTest`、`JwtAuthInterceptorTest`、`MockTokenAuthFilterTest`、`TeachAuthorizationTest` |
| D→B/C CompareStrategy | D 定义 `CompareStrategy` 接口 + `DefaultCompareStrategy` 默认实现（五类命题+四类关系结论）。设计意图（接口注释）为 B/C 复用同一策略族做版本差异高亮；**当前现状**：仅教学域 `AnswerService`（学生作答 vs 标准答案）调用，C 域裁定比对使用自有的 `ComparisonService`/`ComparisonAligner`，尚未接入 `CompareStrategy` | `DefaultCompareStrategyTest` |

## CI 执行与本地限制

- `.github/workflows/ci.yml` 的 Backend job 启动 MySQL 8 服务（root/root，库 `xilitai`），导入 `schema.sql` + `seed.sql`，设置 `XILITAI_DB_IT=1` 后执行 `mvn -B test`；随后运行 `tests/contract/check_db_it_executed.py`，要求每个门控测试类都有 surefire 报告且 `tests>0 / skipped=0 / failures=0`，当前共 8 个门控类（含 `ResearchTeachingIsolationIT`）。
- 2026-12-31 本机未设 `XILITAI_DB_IT=1`（本机无可用 MySQL 客户端，未启用真库门控），因此 `mvn -Pcoverage test` 的 45 项门控真库用例按设计整类跳过；真库通过结论以 CI 的 MySQL 8 服务执行结果为准。
- 前端 `npm test` 回归 113 项（含 `teach-m4.regression.ts` 18 项）；`npm run build` 成功。
- 未在本地执行：浏览器黑盒脚本（`tests/e2e/teach-login.md`）与 188 项 CDP/原型基线；这些属于 M5 统一验收材料，由 D 汇总，不在本地伪造通过记录。

## 已知边界

- 教学域浏览器验收和截图/录屏需在集成环境按 `tests/e2e/teach-login.md` 复测并填写记录。
- 真库门控用例（`ResearchTeachingIsolationIT`）在本地未运行，结论以 CI 执行结果为准。
- from-freeze 派生依赖科研侧已有冻结定稿文书；黑盒复测前需按 C 域流程准备一条已冻结文书（`res_freeze_snapshot` 有 payload）。
- 单测覆盖率 ≥70% 尚未接入 CI 门禁；D 域覆盖率在 M5 验收阶段按 `-Pcoverage` 全量重跑归档（见任务 37）。
