# D 域 M0 空壳占位（与现有完整实现并存）

## 这是什么

本目录是 **D（教学 + 认证）在 M0 里程碑的「名义职责」空壳占位**，严格对应
`docs/decisions/2026-12-13-A-M0.md` 中 D5（后端骨架）、第 155-157 行（10 端点占位）的口径。

- **目的**：把 A 决策里「D 在 M0 应交付的空壳骨架」单独落成一份可查的占位文件，供验收/评审时对照。
- **性质**：**只作占位，不参与编译、不参与构建、不被任何代码 import**。它是「如果 D 只做到 M0 就停手」时应有的样子。

## 与现有完整实现的关系

D 的实际工作**已远超 M0 占位**，完成了完整实现（真实 JWT 登录 + 教学域闭环），位于：

- 后端：`backend/src/main/java/com/xilitai/auth/`、`.../teach/`、`.../common/security/`
- 前端：`frontend/src/views/teach/`、`frontend/src/api/teach.ts`
- 契约：`contracts/openapi.yaml`（D 域 11 端点已补具体 schema）

**本目录的空壳与上述完整实现并存、互不覆盖、互不影响。** 本目录仅作为 M0 口径的存档证据。

## 目录内容

- `backend/auth/`：auth 域空壳占位（Controller/Service/Mapper 接口，方法体抛 `UnsupportedOperationException`，不实现登录）
- `backend/teach/`：teach 域空壳占位（10 端点空签名，对应 A 决策第 157 行的端点清单）
- `frontend/teach/`：前端 teach 占位页（空壳 `.vue`）

## 说明

按 A 决策第 79 行：M0「不写 Mapper/Entity，只保证启动、健康检查、统一响应可验证」。
因此本空壳的 Mapper 只有接口签名、无 XML、无 SQL；Service 只有方法签名、无业务逻辑。

> 注：本目录不是 D 的正式交付物，仅为 M0 口径存档。若 Master / A 认为无需落盘，可整体删除，不影响任何实际功能。
