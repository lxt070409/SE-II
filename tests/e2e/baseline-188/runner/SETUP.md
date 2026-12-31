# 验收环境启动清单（D1）

> 按顺序执行。目标：本机 MySQL 8 + 后端 + 前端 + Edge 全部就绪，跑通真实登录与 Playwright 冒烟。
> 环境基线：JDK 25（编译 release=17）、Maven 3.9、Node ≥20.19、MySQL 8、Edge。

## 0. 环境变量（可选覆盖，口令仅用环境变量，不写进任何文件）

```bash
export DB_URL=jdbc:mysql://127.0.0.1:3306/xilitai?useUnicode=true&characterEncoding=utf8mb4
export DB_USERNAME=root
export DB_PASSWORD=你的本机root口令   # 若 root 为空口令则跳过这行
```

## 1. 初始化数据库

```bash
mysql -u root -p -e "CREATE DATABASE IF NOT EXISTS xilitai DEFAULT CHARACTER SET utf8mb4;"
mysql -u root -p --default-character-set=utf8mb4 xilitai < backend/src/main/resources/db/schema.sql
mysql -u root -p --default-character-set=utf8mb4 xilitai < backend/src/main/resources/db/seed.sql
```

## 2. 启动后端（终端 A，保持运行）

```bash
cd backend
mvn spring-boot:run
```

就绪标志：日志出现 `Started ... on port(s): 8080`，可访问 `http://localhost:8080/api/v1/auth/me`（返回 401 即服务已起）。

## 3. 启动前端（终端 B，保持运行）

```bash
cd frontend
VITE_USE_MOCK=false npm run dev
```

就绪标志：`http://localhost:5173` 可打开登录页。`VITE_USE_MOCK=false` 关闭 MSW，走真实后端。

## 4. 真实登录自检

浏览器打开 `http://localhost:5173`，用演示账号登录：

| 账号 | 口令 | 角色 |
| --- | --- | --- |
| admin | admin123 | ADMIN + ANNOTATOR |
| annotator | annotator123 | ANNOTATOR |
| adjudicator | adjudicator123 | ADJUDICATOR |
| teacher | teacher123 | TEACHER |
| student | student123 | STUDENT |

四人各自登录一次，确认能进各自默认首页（D1 出口要求之一）。

## 5. Playwright 冒烟（终端 C）

```bash
cd tests/e2e/baseline-188/runner
npm install                 # 首次或依赖变化时执行
npx playwright install msedge   # 首次，准备 Edge 驱动
npm run smoke               # 页面可达性冒烟（验证骨架通）
SMOKE_FULL=1 SMOKE_USER=teacher SMOKE_PASS=teacher123 npm run smoke   # 登录冒烟（走真实后端）
```

## 6. 完成标志

- 四人均真实登录成功
- `npm run smoke` 通过
- （可选）`SMOKE_FULL=1` 登录冒烟通过

## 备注

- 后端默认连 `localhost:3306/xilitai`（root 空口令）；本机 root 口令非空时必须用第 0 步的环境变量覆盖。
- 验收用真实登录（关闭 mock），不依赖 mock token 通道。
- 若 `mysql` 命令不在 PATH，用完整路径或 MySQL 客户端工具导入 SQL。
