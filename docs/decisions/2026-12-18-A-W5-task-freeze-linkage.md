# A 侧 W5：任务状态机与 C 冻结联动

- 日期：2026-12-18
- 对象：成员 A，W5『任务状态机与 C 冻结联动』
- 状态：用户已确认；实施基线
- 文档基线：《项目分工与对接说明》v2.0、《项目设计说明书》v1.7

## 一、已确认决策

1. **只做 A 侧联动，不改 C 的冻结实现。** C 负责快照与定稿事务，A 只提供任务状态同步入口。
2. **同一任务全部文书存在 `res_freeze_snapshot` 后，任务自动 `ACTIVE → FROZEN`。** 判定不看两轮命题集 `is_final`。
3. **A 暴露同事务幂等方法，由 C 在冻结事务内调用。** 不采用提交后 Spring 事件（会短暂不一致），也不让 C 直接更新 `res_task`（跨域越界）。
4. **不新增返回字段、不改 OpenAPI / TaskVO / 前端类型。** 只更新任务 `status`。
5. **测试采用单元测试 + `XILITAI_DB_IT=1` 门控真库测试。** 覆盖并发冻结与幂等。
6. **新增本决策记录，并同步已有 README / data-dictionary 的文档版本指针。**

## 二、接口与行为

```java
/** 仅供 C 的冻结事务在写完 res_freeze_snapshot 后调用，必须处于调用方事务内。 */
@Transactional(rollbackFor = Exception.class)
public boolean syncFrozenStatusByDocument(Long docId)
```

- `docId` 为空或文书不存在：抛 `DOCUMENT_NOT_FOUND`。
- 任务已 `FROZEN`：幂等返回 `false`。
- 任务为 `DRAFT` / `ARCHIVED`：抛 `TASK_STATUS_INVALID`。
- 任务 `ACTIVE` 且仍有文书无定稿快照：返回 `false`，保持 `ACTIVE`。
- 任务 `ACTIVE` 且全部文书均有定稿快照：置 `FROZEN`，返回 `true`；清零文书的已发布任务不做空集合冻结。
- 不新增 HTTP 端点，不修改 `contracts/openapi.yaml`。

## 三、并发与事务要点

1. 先 `SELECT ... FOR UPDATE` 锁 `res_task` 行，串行化同一任务的全部冻结联动。
2. MySQL REPEATABLE READ 下，事务内此前的普通 SELECT 会建立旧一致性读视图；因此锁任务后查询文书 ID 与定稿快照均使用 `FOR UPDATE` 当前读，避免漏看并发事务刚提交的快照。
3. 定稿快照查询使用 `FOR UPDATE SKIP LOCKED`：并发冻结事务未提交的快照会被跳过并视为“尚未冻结”，本事务不会等待对方；对方随后取得任务行锁时能看到本事务已提交的快照并完成置位。这样避免任务行锁与未提交快照插入互相等待形成死锁。
4. 调用顺序（C 侧）：写 `res_freeze_snapshot` → 将两轮命题集置 `is_final=1` → 调 `syncFrozenStatusByDocument(docId)`；三步必须在同一事务。
5. A 侧读取 `res_freeze_snapshot` 仅为任务状态判定所需的只读引用；该表仍由 C 所有，C 合入冻结事务时需按上述契约调用。

## 四、验证

- 单元测试：`backend/src/test/java/com/xilitai/task/service/TaskServiceTest.java`（缺失文书、非 ACTIVE、部分定稿、全部定稿、FROZEN 幂等）；本次执行 13 项全绿。
- 真库测试：`backend/src/test/java/com/xilitai/task/service/TaskFreezeLinkageIT.java`（顺序冻结与幂等；并发事务旧读视图与未提交快照场景）；本次在临时 MySQL 8.0.44 上开启 `XILITAI_DB_IT=1` 执行 2 项全绿。
- 全量后端测试：开启 `XILITAI_DB_IT=1` 在临时 MySQL 上 `mvn -B test`，229 项全部通过（含全部既有门控真库用例）；本记录修改的决策文件随本次变更一并提交。
- 真库用例仅在 `XILITAI_DB_IT=1` 且 MySQL 已导入 schema/seed 时执行。
