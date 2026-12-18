package com.xilitai.task.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A 侧任务冻结联动（W5）的真库验证。
 *
 * <p>验证 C 在冻结事务内写完 res_freeze_snapshot 后调用
 * {@link TaskService#syncFrozenStatusByDocument(Long)} 的持久化语义：全部文书定稿才置 FROZEN、
 * 重复调用幂等，以及 REPEATABLE READ 下并发冻结不会因旧快照漏看对方提交。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")
@TestPropertySource(properties = "spring.main.banner-mode=off")
@DisplayName("任务冻结联动真库验证")
class TaskFreezeLinkageIT {

    private static final long TASK_ID = 991001L;
    private static final long DOC_1 = 991011L;
    private static final long DOC_2 = 991012L;

    @Autowired
    private TaskService taskService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void insertActiveTaskWithTwoDocuments() {
        cleanUp();
        jdbc.update("INSERT INTO res_task(task_id, title, cause, status, guide_version) "
                + "VALUES (?, '任务冻结联动测试', '合同纠纷', 'ACTIVE', 'GUIDE-2026.1')", TASK_ID);
        insertDocument(DOC_1);
        insertDocument(DOC_2);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM res_freeze_snapshot WHERE doc_id IN (?, ?)", DOC_1, DOC_2);
        jdbc.update("DELETE FROM res_document WHERE task_id = ?", TASK_ID);
        jdbc.update("DELETE FROM res_task WHERE task_id = ?", TASK_ID);
    }

    private void insertDocument(long docId) {
        jdbc.update("INSERT INTO res_document(doc_id, task_id, source_format, text_snapshot, extract_status) "
                + "VALUES (?, ?, 'TXT', '本院认为，测试文书。', 'CONFIRMED')", docId, TASK_ID);
    }

    private void insertSnapshot(long docId) {
        jdbc.update("INSERT INTO res_freeze_snapshot(doc_id, prop_version_ref, payload_hash, guide_version, frozen_by) "
                + "VALUES (?, '1:v1,2:v1', ?, 'GUIDE-2026.1', 1)", docId, "a".repeat(64));
    }

    private String taskStatus() {
        return jdbc.queryForObject("SELECT status FROM res_task WHERE task_id = ?", String.class, TASK_ID);
    }

    private static void await(CountDownLatch latch, String label) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("等待超时：" + label);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待被中断：" + label, ex);
        }
    }

    @Test
    @DisplayName("部分文书定稿保持 ACTIVE，全部定稿后置 FROZEN，重复调用幂等")
    void freezesTaskOnlyWhenAllDocumentsHaveSnapshotsAndIsIdempotent() {
        insertSnapshot(DOC_1);

        assertThat(taskService.syncFrozenStatusByDocument(DOC_1)).isFalse();
        assertThat(taskStatus()).isEqualTo("ACTIVE");

        insertSnapshot(DOC_2);

        assertThat(taskService.syncFrozenStatusByDocument(DOC_2)).isTrue();
        assertThat(taskStatus()).isEqualTo("FROZEN");
        assertThat(taskService.syncFrozenStatusByDocument(DOC_2)).isFalse();
    }

    @Test
    @DisplayName("REPEATABLE READ 旧快照下并发冻结不互相等待，最后提交者正确置 FROZEN")
    void concurrentFreezeSeesOtherCommittedSnapshotDespiteStaleReadView() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CountDownLatch secondSnapshotReady = new CountDownLatch(1);
        CountDownLatch firstCommitted = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> second = pool.submit(() -> {
                return tx.execute(status -> {
                    insertSnapshot(DOC_2);
                    // 在另一个冻结事务提交前建立一致性读视图，模拟真实冻结事务中此前的普通查询。
                    jdbc.queryForObject("SELECT COUNT(*) FROM res_task WHERE task_id = ?", Integer.class, TASK_ID);
                    secondSnapshotReady.countDown();
                    await(firstCommitted, "第一个冻结事务提交");
                    return taskService.syncFrozenStatusByDocument(DOC_2);
                });
            });

            await(secondSnapshotReady, "第二个冻结事务写入未提交快照");
            Boolean first = tx.execute(status -> {
                insertSnapshot(DOC_1);
                return taskService.syncFrozenStatusByDocument(DOC_1);
            });
            firstCommitted.countDown();

            assertThat(first).isFalse();
            assertThat(second.get(15, TimeUnit.SECONDS)).isTrue();
            assertThat(taskStatus()).isEqualTo("FROZEN");
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }
    }
}
