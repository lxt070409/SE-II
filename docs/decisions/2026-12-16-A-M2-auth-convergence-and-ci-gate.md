# 2026-12-16 · A 域 M2：鉴权双通道收口 + CI 真库门禁收紧 + 文档基线同步

## 范围与口径

- 分支：`fix/a-m2-auth-convergence`（基于 develop `d0efa0f`）。
- 分工说明 v1.8 的里程碑表把 M2（W3–4）牵头人定为 B（UC-07～12 标注闭环），A 的三项前置（范围鉴权入口 `AssignmentService#requireActiveAssignment`、`res_guide` 登记校验、草稿 CAS 的真库验证通道）在 M1→M2 阻塞项处置中已就位。本记录只做 **A 在 M2 窗口自有的三件活**：把 2026-12-15 第二轮第 7 条记为「收口随 M2 范围鉴权」的鉴权双通道收口、把备忘为「尚未实施」的 CI 真库门禁收紧、把仓库内文档基线同步到已产出的 Word V1.5／v1.8 与当前实测数字。**不代替 B 接通 10 个 3005 端点**，不改 C／D 域任何文件。

## D1 鉴权双通道收口（实证缺陷，A 域）

1. **缺陷事实（静态证据，两处绑定语义不同）**：`AuthContext.ROLES` 这个请求属性在两条通道下含义不一致——
   - 真实 JWT：`common/security/JwtAuthInterceptor:69-70` 绑为 `List.of(activeRole)`，**只含本次进入角色**；
   - mock 令牌：`common/web/MockTokenAuthFilter:60`（改前）绑为 `listRolesByUserId` 的**全部授权角色并集**。

   而 A 域三个 Controller 各自复制了一份 `private static Long requireAdmin(HttpServletRequest)`，判定条件是 `AuthContext.roles(request).contains("ADMIN")`（`TaskController:188-194`、`UserController:57-63`、`ClassController:76-82`）。于是同一个**兼任 ADMIN+ANNOTATOR** 的账号：走 mock 通道时即便本次以 ANNOTATOR 进入也能通过管理端检查（越权），走真实 JWT 时被拒 1002。同时 MSW 登录页让用户选 `roleCode` 并在响应里回 `activeRole`（`frontend/src/mocks/handlers.ts:93-101`），但令牌只有 `mock.<loginName>.<ts>`，**服务端拿不到这个角色**，`JwtAuthInterceptor:54-56` 只能取 `roles.get(0)`（即角色查询顺序的首个），选定的角色被静默丢弃。
   - 改前 seed 每个账号只有 1 个角色（`sys_user_role` 6 行），所以线上尚未暴露（本轮 D4 已补第 7 行，让兼任态在真库与演示路径上也成立，不再只靠测试桩）；但设计 8.1 与分工说明表 1-4 明确「同一账号可兼任角色，登录时先选本次进入角色」，M2 双人标注演示一旦出现兼任账号即触发。兼任账号不是假设：A 域 UC-05 的 `UserRequests.Create.roleCodes` 本身就是 `List`，管理员在用户管理页勾两个角色即产出；`sys_user_role` 也是一用户多行的表结构，改前 seed 只是恰好每人一行（D4 已补）。
2. **处置（三段，均在 A 的目录内，只有 1 行落在 B 的 mock）**：
   - A 域三个 Controller 收口到 D 的权限集中点：构造注入 `SecurityService`，方法签名把 `HttpServletRequest` 换成 `AuthUserContext`（由 `AuthUserArgumentResolver` 按类型注入，与 C 域 `AdjudicationController` 同一写法），管理端统一 `securityService.requireRole(context, "ADMIN")`、仅需登录的端点统一 `securityService.requireAuthenticated(context)`；三份重复的 `requireAdmin` 删除，角色码提为 `ROLE_ADMIN` 常量（编码规范「禁止魔法数」）。**不改 D 域任何文件**，`SecurityService` 的语义（按 activeRole 判定）原样复用。
   - `MockTokenAuthFilter` 支持 `mock.<loginName>.<activeRole>.<ts>`：指定角色须在本人授权内，否则不绑定身份（下游 `JwtAuthInterceptor` 返回 1001，不静默降级）；绑定到 `AuthContext.ROLES` 的列表把**激活角色置首、其余授权角色保留**，这样 `JwtAuthInterceptor` 现有的 `roles.get(0)` 就取到选定角色，且 `AuthUserContext.roles` 仍是完整授权集合。旧两段式 `mock.<loginName>.<ts>` 继续兼容，激活角色按 `sys_user.user_type` 的主角色解析、无映射时取首个授权角色——与 D 域 `AuthService#resolveActiveRole` 同口径（映射表在本类内以 `TYPE_TO_ROLE` 显式声明，避免读 D 的私有常量）。**该映射表的键本轮一度写错**：初版用角色码（`"ADMIN" -> "ADMIN"`）作键，而 `sys_user.user_type` 是 `CHAR(1)`、schema 有 `ck_sys_user_type CHECK (user_type IN ('A','N','J','T','S'))`，D 域 `AuthService.TYPE_TO_ROLE` 也用单字母码；错键会让映射恒不命中、两段式旧令牌一律退化为首个授权角色（seed 每人一行时看不出差别，兼任账号一出现就与 D 的真实登录口径分叉）。提交前对照 schema CHECK 与 D 域映射表纠正为 `A/N/J/T/S`，两个测试类的 `userType` 桩值同步改为单字母码（原先桩的是 schema 不允许的 `"ADMIN"`，等于把错误假设写进了测试）。
   - `frontend/src/mocks/handlers.ts:99` 一行：令牌带上登录页选定的 `activeRole`（B 域文件，属实证缺陷顺手修；`frontend/tests/annotation-m1.regression.ts` 仍用两段式旧格式，走兼容路径，22 项回归全绿即证未破）。
3. **错误码与契约**：不新增码（复用 1001 未认证、1002 越权）；`contracts/openapi.yaml` 未改，仍是 42 paths / 56 operations / 585 refs、52 码。
4. **残留差异（记清并转交 D，非本轮修）**：真实 JWT 下 `AuthUserContext.roles` 是并集、`activeRole` 是 claim；mock 通道下 `roles` 是「激活角色置首的授权集合」、`activeRole` 由 `roles.get(0)` 推出。两者的 `activeRole` 语义现已一致，仅 `roles` 的**顺序**不同。全仓无任何代码读取该并集（`AuthUserContext#hasRole` 零调用点，`SecurityService` 只用 `activeRole`），故无行为差；若将来要用并集，建议 D 在 `JwtAuthInterceptor` 的 mock 分支改读一个显式的 activeRole 请求属性（A 侧已保证激活角色在首位，改动量一行）。
5. **验证与诚实边界**：新增 `common/web/MockTokenAuthFilterTest`（6 项：四段式置首、两段式按 user_type 解析、越权角色不绑定、无角色不绑定、停用账号不绑定、开关关闭不解析）与 `task/controller/AdminRoleConvergenceTest`（5 项：兼任账号以 ANNOTATOR 进入时任务/用户/班级三处管理端一律 1002 且不触达 Service、以 ADMIN 进入时放行且操作人取 `context.userId()`、仅需登录端点不看激活角色、上下文为 null 时 1001）。另补 `common/web/MockTokenActiveRoleChainTest`（4 项）把「过滤器置首 → 拦截器取 `roles.get(0)` → `AuthUserContext.activeRole`」这条链路端到端断言起来：`MockTokenAuthFilterTest` 只证明置首、D 域 `JwtAuthInterceptorTest` 只用单角色绑定证明取首个，「兼任账号在 mock 通道下也能按选定角色进入」此前无人断言；其中一项还证明令牌角色越权时过滤器不绑定身份、拦截器直接 1001 而非静默降级。该测试按同一表达式取 `AuthUserArgumentResolver` 的请求属性（该常量是包级私有，A 域不改 D 的可见性）。
   三个类的「可回溯性」不同，分开说：`MockTokenAuthFilterTest` 与 `AdminRoleConvergenceTest` 针对**新令牌格式／新控制器签名**编写，在旧实现上无法编译执行，没有「先红后绿」的运行记录，旧实现的越权结论来自上述两处绑定语义的代码事实对照（静态证据）。`MockTokenActiveRoleChainTest` 只依赖 `MockTokenAuthFilter` 的构造签名（未变），在旧实现上可编译可执行，因此已实测出先红后绿：把 `MockTokenAuthFilter` 临时回退到 `HEAD` 版本后单独跑该类 → `Tests run: 4, Failures: 3`（选 ADMIN 时 `activeRole` 仍是 ANNOTATOR、两段式旧令牌未按 `user_type` 主角色解析、令牌角色越权时未被拦为 1001 而是放行走完拦截器），恢复新实现后 → `Tests run: 4, Failures: 0` `BUILD SUCCESS`；回退与恢复均按字节比对确认（`diff` 一致）。即 D1 的越权与「选定角色被丢弃」在运行时可复现，不是纯静态推断。

## D2 CI 门禁收紧：门控真库用例「确实跑过」的断言

1. **要堵的口径漏洞**（2026-12-15 备忘为「尚未实施」）：`SchemaConsistencyIT` 与 C 新增的 `AdjudicationPersistenceIT` 都以 `@EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")` 门控。若哪天 CI 漏注入该变量或 mysql service 被摘掉，两个类整体 skipped 而 Backend job 仍绿——「job 通过」就不等于「真库断言跑过」。
2. **处置**：新增 `tests/contract/check_db_it_executed.py`，**动态发现**门控类（扫描 `backend/src/test/java/**/*.java` 里的该注解，由 package 声明 + 文件名推 FQCN，不硬编码他人类名，将来谁加门控 IT 都自动纳入），再核对 `backend/target/surefire-reports/TEST-<FQCN>.xml`：报告必须存在、`tests > 0`、`skipped = failures = errors = 0`；一个门控类都发现不了时也判失败（说明验证通道被摘）。`.github/workflows/ci.yml` 的 Backend job 在 `mvn -B test` 之后新增一步执行该脚本并显式注入 `XILITAI_DB_IT: "1"`。
3. **本地行为**：未设 `XILITAI_DB_IT` 时脚本只打印发现的门控类并 exit 0，不干扰本地 `mvn -B test` 流程。实测输出：`XILITAI_DB_IT 未设为 1 … 本脚本发现 2 个门控类（AdjudicationPersistenceIT、SchemaConsistencyIT），不做执行断言`。
4. **边界**：门控开启分支（真库执行断言）本机仍无法验证——本机 MySQL 凭据不可用，7 项门控用例在本地恒为 skipped。该分支的首次真实执行发生在 CI，若报错按报错改脚本或改用例，不放宽断言。（2026-12-16 晚已闭合：CI run 49783959774 的 Backend job 三步全绿，断言未放宽，见 D5 第 1 条。）

## D3 文档基线同步

1. **Word 交付件第六轮（仓库外，2026-12-15 产出，本轮补记）**：《项目设计说明书》V1.4 → **V1.5**（`项目设计说明书_v1.5.docx`）、《项目分工与对接说明》V1.7 → **v1.8**（`项目分工与对接说明_v1.8.docx`），内容为第五轮的 CI 首跑失败修复口径：测试基线 18 类 107 tests → 19 类 109 tests（含无库装配自检 `ApplicationContextTest` 2 项）、验证通道由两级改述为三级（静态 SQL 校验 / 装配自检 / 门控真库）、设计书表 12-1 新增装配层一行。证据在仓库外 `C:/Users/24569/SEII_project/out/`：`revise_docs_v15_v18.py`、`verify_docs_v15.py`、`doc_changes_v15_v18.txt`、`design_v14_v15_diff.txt`、`division_v17_v18_diff.txt`。原件不动、新版本号另落盘。（2026-12-16 晚补注：后 3 个 txt 已在 `out/` 清理中删除，两个脚本保留、可重放再生，见 D5 第 5 条。）
2. **仓库内指针同步**：`README.md` 版本行推进为「分工 v1.8 · 设计 V1.5」；`docs/data-dictionary.md`（owner 是 C）只改两处版本指针（设计依据行与 §7 结论句），未动任何表义描述。
3. **实测数字刷新**：README 的测试基线由「19 类 109 tests」改为「27 类 167 tests，本地执行 160 项 + 7 项门控跳过」（补链路测试后再推进为「28 类 171 tests，本地执行 164 项」）——该漂移来自两处：C 的 PR #34 合入裁定域 6 个测试类（含 `AdjudicationPersistenceIT` 4 项门控），以及本轮 A 新增 3 个测试类 15 项。同时刷新 README 的认证行（mock 令牌格式）、本地校验命令（4 个脚本）、DB 侧验证通道（补 CI 执行断言与 C 的真库用例）、目录树裁定域落地状态、当前仓库状态段落（改为 2026-12-16，写明 compare/decide 已落地而 freeze/导出/统计仍占位）。
4. **留待下一版 Word（V1.6／v1.9）的已知陈旧口径**：设计书 V1.5 性能表 T04 R10「并发登录 20 名管理员 …… 当前 M1 为 MockTokenAuthFilter，未实现真实认证」与已落地的 JWT 事实冲突；本轮不改 Word（避免同一版本反复改），与该表及 171 tests 基线一并在下次刷新时推进版本。（**已闭合**，2026-12-16 晚：按用户指示不推进版本号，直接在 V1.6／v1.9 上就地修订 12 处并覆盖上传云盘，见 D5 第 2、3 条。）

## D4 兼任演示账号落地与新发现的「客户端切角色不换令牌」缺口

1. **为什么要落一个兼任账号**：D1 的越权与「选定角色被丢弃」只在兼任账号上暴露，而 seed 原先每人一行角色，回归用例全靠 Mockito 桩造兼任态——真库/演示路径上无人验证过。现给 `admin` 增一行 `ANNOTATOR` 授权（`sys_user_role` 第 7 行，`granted_by=1`，`scope_note='管理员兼任标注员（M2 激活角色演示）'`），账号数仍是 6，不新增账号。
2. **同数口径**：2026-12-15 记录的决定 1 要求「真实登录与 MSW 账号集同数」，故同步改 B 域 `frontend/src/mocks/handlers.ts` 的 admin 账号 `roles: ['ADMIN', 'ANNOTATOR']`（`activeRole` 仍是 `'ADMIN'`，默认进入角色不变）。这是本轮第 2 处落在 B 文件的改动，属实证缺陷的配套数据同步，不改 B 的任何逻辑。前端 `HomeView.vue` 已有 `auth.roles.length > 1` 的角色切换器、`stores/auth.ts` 也校验切换目标在授权内，所以多角色数据不会打破既有 UI；22 项前端回归与 171 项后端单测全绿即证未破。
3. **演示用法（两条通道结论一致）**：以 `admin / admin123` 登录并选 `ANNOTATOR` → 任务/用户/班级管理端一律 1002；选 `ADMIN` → 放行且操作人取本人 `userId`。mock 令牌与真实 JWT 走同一判定（都按 `activeRole`）。
4. **新发现的缺口（转交 D，本轮不修）**：`frontend/src/stores/auth.ts#chooseRole` 只改本地 `session.activeRole` 并 `saveSession`，**不重新换取令牌**；契约里也没有「切换激活角色」的操作（`auth.*` 只有 `login`／`logout`／`me` 三个，`LoginRequest.roleCode` 是选定进入角色的唯一入口）。于是登录后再用切换器换角色，客户端显示的激活角色与服务端令牌里的 `activeRole` 会不一致（服务端仍按登录时选定的角色判定），这与 D1 是同一族问题（客户端选定角色未传达服务端），但落点在 D 的 store 与契约口径上，A 不单方改。两条可选路径：(a) 切换器改为带 `roleCode` 重新调 `auth.login`——不动契约，推荐；(b) 新增 `auth.switchRole` 操作——属契约变更，由 A 落 `openapi.yaml` 并核对错误码（预计仍复用 1001／1002，不新增码），但需 D 先确认语义与失效令牌处理。**在处置前，兼任账号演示一律走「登录时选角色」，不要用登录后的切换器。**
5. **本机验证边界**：seed 第 7 行的真库落库本机无法验证（无 MySQL 凭据），首次生效在 CI 的 `Initialize schema and seed` 步骤；该行满足 `uk_sys_user_role (user_id, role_code)` 与 `ck_sys_user_role_code`，且 `INSERT IGNORE` 幂等，重复执行不会产生第 8 行。（2026-12-16 晚已闭合：该步骤在 CI run 49783959774 中 `success`，见 D5 第 1 条。）

## D5 合并后收尾（2026-12-16 晚，develop `172fddd` → `859ca6b`）

本节是 D1～D4 之后的同日续作，闭合其中三处「本机无法验证／留待下一版」的备忘，并记录 Word 就地修订、云盘覆盖上传与 `out/` 清理对证据链的影响。

1. **集成与 CI 实证（闭合 D2 第 4 条、D4 第 5 条的本机边界）**：A 的三项经 **PR #36** 合入 develop（merge `3486d16`，A 侧提交 `84ecda0`）；D 的 M2 收尾经 **PR #39** 合入（merge `172fddd`）。develop run **49783959774**（`head_sha=172fddd`，event `push`）三个 job（Backend／Frontend／Contract）全 `success`，其中 Backend job 的 `Initialize schema and seed`(step 5) → `Run tests`(6) → `Assert gated DB integration tests executed`(7) 三步均 `success`。⇒ `check_db_it_executed.py` 的**门控开启分支首次真实执行通过**，「job 绿」现在等于「7 项真库断言确实跑过」；seed 第 7 行（admin 兼任 ANNOTATOR）也随该 run 的建库灌数步骤首次真实落库。证据取得方式：`GET https://api.github.com/repos/lxt070409/SE-II/actions/runs/49783959774` 与 `/jobs`（本节撰写时重新取，原 `out/runs.json` 快照已清理，见第 5 条）。
2. **Word 交付件就地修订（闭合 D3 第 4 条）**：按用户指示**不推进版本号**，在既有《项目设计说明书》V1.6／《项目分工与对接说明》v1.9 上就地补 **12 处**（设计书 7、分工书 5），文件名与版本号不变：
   - 设计书：8.1 补 mock 令牌四段式 `mock.<loginName>.<activeRole>.<ts>`（指定角色须在授权内否则不绑定身份、由拦截器回 1001，激活角色置首）与旧两段式兼容（按 `user_type` 主角色解析，映射键为 schema `ck_sys_user_type` 的单字母码 A/N/J/T/S，与 D 域 `AuthService#resolveActiveRole` 同口径）；性能表 T04 R10 由「当前 M1 为 MockTokenAuthFilter，未实现真实认证」改为已落地 JWT HS256 8h + BCrypt cost=10 + 连续 5 次失败锁定 15 分钟、双轨并存且 `application-prod.yml` 固定关闭 mock，20 名管理员并发明确标注为**未压测的设计目标**；角色权限表注记 `stores/auth.ts#chooseRole` 只改本地会话、不换令牌的已知差异（转交 D，处置前演示一律走「登录时选角色」）；实现基线补 seed 兼任演示账号（`sys_user_role` 7 行、账号仍 6 个、MSW 同数）；验证通道补 `check_db_it_executed.py` 的 CI 实证；目录树 CI 流程补「门控真库用例执行断言」一步；附录 D 修订记录追加一行（`1.6 / 2026-12-16 / A / 就地修订说明 + run 号`）。
   - 分工书：基线行补角色授权 7 行与 admin 兼任；认证行补 mock 四段式与兼容口径；认证行补 `chooseRole` 已知差异；环境行「CI 已注入」改为「已注入并实证通过（run 49783959774 三步全绿）」；M2 行补 A 的三项已合入 develop（PR #36）。
   - 做法与复查：`out/revise_docs_v16_v19_inplace.py` 每处带命中数断言（段落/表格锚点命中必须恰为 1，不符即抛错不落盘），改前把原件备份为 `out/*.before-inplace`；`out/verify_docs_v16_v19_inplace.py` 复查**全部通过（失败 0 项）**：zip 完整性、设计书 66 表／655 段、分工书 12 表／118 段、新口径逐条命中、陈旧口径清零、旧两段式仅出现在「兼容」语境、与备份 diff（设计书改动 3 段、正文 +1468 字符、修订记录 10 → 11 行且末行含 run 号；分工书 +567 字符）。`out/` 清理后重跑该复查仍全绿。
3. **云盘覆盖上传（团队权威存放处）**：南大云盘分享 `https://box.nju.edu.cn/d/2d42eb07a36741d984c1/` 的 `canUpload=true`，**免登录**上传：`GET /api/v2.1/share-links/<token>/upload/` 取一次性 `seafhttp/upload-api/<uuid>` → multipart POST `?ret-json=1`（`parent_dir=/`、`replace=1`）。覆盖前先核对云端 mtime 与下载时一致（19:20:41／19:20:49，确认无他人并发改动）；上传后云端 967160／42034 字节、mtime 19:43:45／19:43:47，目录仍 11 个文件、无「(1)」副本；回环下载 sha256[:16] `f74b4c9d8bfcf11d`／`563cd0e7cfbba760` 与本地一致。脚本 `out/upload_docs_to_box.py`，原件备份保留可回滚。
4. **仓库指针第二次同步（与队友改动重叠，已去重）**：A 本地把 `README.md` 版本行改为「分工 v1.9 · 设计 V1.6（2026-12-16）」、`docs/data-dictionary.md`（owner 是 C）两处版本指针改为 V1.6，未动任何表义描述。推送前 fetch 发现队友已由 **PR #41**（`f89eae0` Update version numbers in README.md）与 **PR #42**（`5547507` Update design document version to V1.6，merge `859ca6b`）把 **README 版本行与字典「设计依据」行同步到同一口径，且与 A 本地改动同字节**（README 结果 blob 一致）。故 A 的净增量只剩字典 **§7 结论句**那一处指针（`当前文档版本 V1.5` → `V1.6`）与本记录；**未覆盖队友任何改动**，按净增量合并为单个文档提交推送 develop（A 原先两个本地提交因与上游重叠而并入该提交，不再单独保留）。D3 第 2 条的 V1.5／v1.8 指针属 `84ecda0`，已被本次取代；提交前扫描两文件已无 `V1.5`／`v1.8` 残留，被引用 docx 实存且字节与云端一致。
5. **`out/` 清理与证据链影响**：按用户逐项批准删除 **31 个中间产物（2.58 MB）**，`out/` 46 → 15：保留 13 个带断言、可重放的脚本（`m2_*.py` 6 个、`revise_docs_v14_v17.py`、`revise_docs_v15_v18.py`、`revise_docs_v16_v19_inplace.py`、`verify_docs_v15.py`、`verify_docs_v16_v19_inplace.py`、`scan_stale_docs.py`、`upload_docs_to_box.py`）＋2 个 `*.before-inplace` 回滚备份。**D3 第 1 条引用的 3 个 txt（`doc_changes_v15_v18.txt`、`design_v14_v15_diff.txt`、`division_v17_v18_diff.txt`）已删**，生成脚本仍在、可重放再生；`runs.json` 亦删，CI 证据改由 API 现取（第 1 条）。构建产物（`backend/target`、`frontend/dist`、`frontend/node_modules`）未动，仓库工作区未受影响。
6. **develop 当前实测基线**（取代下方分支基线表的数字，均已实跑；远端 `172fddd..859ca6b` 的新增只改 README 与字典各 1 行版本指针，不触代码与契约，故基线数字不变）：

| 检查 | 命令 | 结果 |
| --- | --- | --- |
| 契约 | `python tests/contract/check_openapi.py` | `OK: 45 paths, 59 operations, 59 unique operationIds, 623 refs resolved` |
| 错误码 | `python tests/contract/check_error_codes.py` | `OK: 52 error codes match ErrorCode.java exactly` |
| mapper／seed 对 schema | `python tests/contract/check_mapper_sql.py` | `schema 表 37 张；mapper 文件 15 个、语句 112 条；seed INSERT 19 处；res_guide 已登记版本 2 个` → `[OK]` |
| 后端 | `cd backend && mvn -B test` | `Tests run: 182, Failures: 0, Errors: 0, Skipped: 7` → `BUILD SUCCESS`（29 个测试类，本地执行 175 项） |
| 前端 | `cd frontend && npm run build && npm test` | `✓ built in 1.53s`；`tests 22 / pass 22 / fail 0` |
| CI | run 49783959774（develop `172fddd`） | Backend／Frontend／Contract 全 `success`，门控执行断言 step 7 `success` |

7. **M2 剩余（只列阻塞，不展开他域任务）**：唯一功能阻塞仍是 **B 的 10 个标注端点**——`annotation/controller/AnnotationController.java` 全部方法 `throw unavailable()`（含 helper 共 11 处）→ 3005，只有路由与 `AnnotationDraftValidator` 调用；**D 的 `chooseRole` 口径**（D4 第 4 条）需在 M2 演示前定；B 的 `frontend/package.json` 仍缺 `esbuild` 显式声明。C 与 A 无 M2 缺口（C 的 compare/decide 已落地，A 的三项已合入并获 CI 实证）。

## 实测基线（2026-12-16，分支 `fix/a-m2-auth-convergence`；历史留痕，develop 现值见 D5 第 6 条）

| 检查 | 命令 | 结果 |
| --- | --- | --- |
| 契约 | `python tests/contract/check_openapi.py` | `OK: 42 paths, 56 operations, 56 unique operationIds, 585 refs resolved` |
| 错误码 | `python tests/contract/check_error_codes.py` | `OK: 52 error codes match ErrorCode.java exactly` |
| mapper／seed 对 schema | `python tests/contract/check_mapper_sql.py` | `schema 表 37 张；mapper 文件 14 个、语句 108 条；seed INSERT 19 处；res_guide 已登记版本 2 个` → `[OK]` |
| 真库门禁断言 | `python tests/contract/check_db_it_executed.py` | 未开门控：发现 2 个门控类，exit 0 |
| 后端 | `cd backend && mvn -B -o test` | `Tests run: 171, Failures: 0, Errors: 0, Skipped: 7` → `BUILD SUCCESS`（28 个测试类；skipped 为两个门控 IT 的 3+4 项） |
| 先红后绿 | 临时把 `MockTokenAuthFilter` 回退到 `HEAD` 后 `mvn -B -o test -Dtest=MockTokenActiveRoleChainTest` | 旧实现 `Tests run: 4, Failures: 3` → `BUILD FAILURE`；恢复新实现后 `Tests run: 4, Failures: 0` → `BUILD SUCCESS` |
| 前端 | `cd frontend && npm run build && npm test` | `✓ built in 1.74s`；`tests 22 / pass 22 / fail 0` |

## 修订文件

- 后端（A 域）：`backend/src/main/java/com/xilitai/common/web/MockTokenAuthFilter.java`、`task/controller/TaskController.java`、`user/controller/UserController.java`、`classes/controller/ClassController.java`。
- 后端测试（新增）：`backend/src/test/java/com/xilitai/common/web/MockTokenAuthFilterTest.java`、`backend/src/test/java/com/xilitai/common/web/MockTokenActiveRoleChainTest.java`、`backend/src/test/java/com/xilitai/task/controller/AdminRoleConvergenceTest.java`（共 15 项）。
- 契约校验（A 域，新增）：`tests/contract/check_db_it_executed.py`；CI：`.github/workflows/ci.yml`（Backend job 新增执行断言步骤）。
- 演示数据（A 域）：`backend/src/main/resources/db/seed.sql`（`sys_user_role` 增第 7 行：admin 兼任 ANNOTATOR）。
- 前端（B 域，2 处配套改动）：`frontend/src/mocks/handlers.ts`（登录令牌携带 `activeRole`；admin 账号 `roles` 与 seed 同数为 `['ADMIN', 'ANNOTATOR']`）。
- 文档：`README.md`（9 处）、`docs/data-dictionary.md`（2 处版本指针）、本记录。
- 仓库外证据：`C:/Users/24569/SEII_project/out/m2_auth_convergence.py`、`m2_ci_and_mock_token.py`、`m2_readme_sync.py`、`m2_chain_test_sync.py`、`m2_chain_redgreen_record.py`、`m2_seed_dual_role_record.py`（均带命中数断言，可重放）。
- 合并后收尾（D5，develop）：`docs/data-dictionary.md`（§7 结论句 1 处版本指针；README 版本行与字典「设计依据」行已由队友 PR #41／#42 同口径落地，A 侧去重后不再重复改）、本记录新增 D5 与 D2 第 4 条／D3 第 1／4 条／D4 第 5 条的闭合补注——按净增量合并为单个文档提交推送 develop。仓库外证据：`out/revise_docs_v16_v19_inplace.py`、`out/verify_docs_v16_v19_inplace.py`、`out/upload_docs_to_box.py`，以及 `out/项目设计说明书_v1.6.docx.before-inplace`、`out/项目分工与对接说明_v1.9.docx.before-inplace`（回滚备份）。Word 交付件本体在课程目录与南大云盘（仓库外，不入版本控制）。

## 转交与未完成

- **B（M2 主责）**：10 个 3005 端点接通；范围鉴权调 `AssignmentService#requireActiveAssignment`，不要自行查 `res_assignment`；新增 mapper 接口须带 `@Mapper` 且 XML 放 `backend/src/main/resources/mapper/<domain>/`（装配由 `ApplicationContextTest` 把关，表列由 `check_mapper_sql.py` 把关）；工作台原文快照与标签可照 C 的先例直接注入 A 域 `DocumentMapper#findById`（含 `text_snapshot`／`char_start`／`char_end`）与 `LabelConfigMapper#listByTask`；`frontend/package.json` 仍缺 `esbuild` 显式声明（2026-12-15「后续」第 2 条，未处置）。
- **D**：`stores/auth.ts#chooseRole` 与服务端激活角色的一致性（见 D4 第 4 条，**M2 演示前需定口径**，推荐改为带 `roleCode` 重新登录）；mock 通道 activeRole 属性化（见 D1 第 4 条，可选）；`relType` 的 Service 层白名单；`teach.*` 与 `auth.logout` 的响应建模。
- **C**：`adjudication.freeze`、导出与质量统计（M3／M4）。
- **A 自身未完成**：门控真库断言的「开启分支」本机无法验证，需 CI 首跑确认；Word V1.6／v1.9 待下次刷新（含 T04 R10 陈旧口径与 171 tests 基线）；seed 第 7 行的真库落库本机无法验证（首次生效在 CI，见 D4 第 5 条）。本轮改动按用户授权在 `fix/a-m2-auth-convergence` 上**本地提交、未推送**，等集成窗合并与 CI 首跑。（2026-12-16 晚更新：上述三项备忘均已闭合——门控断言与 seed 第 7 行由 CI run 49783959774 实证、Word 已在 V1.6／v1.9 上就地修订并覆盖上传云盘，见 D5；分支已经 PR #36 合入 develop，A 侧文档指针与本记录已按净增量提交并推送 develop，与队友 PR #41／#42 的同口径改动去重，见 D5 第 4 条。）
