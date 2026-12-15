package com.xilitai.persistence;

import com.xilitai.annotation.mapper.AnnotationDraftMapper;
import com.xilitai.task.mapper.GuideMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;


import static org.assertj.core.api.Assertions.assertThat;

/**
 * DB 侧最小验证通道（M2 阻塞项 B1 的处置）。
 *
 * <p>M1 的 17 个测试类全是纯单元测试，没有上下文、没有数据库，所以
 * {@code AnnotationDraftMapper.xml} 里查询不存在的表 {@code segment_version} 也能全绿。
 * 本类把 mapper 的真实 SQL、seed 的引用闭环、JSON 列读写三件事打到真库上跑一遍。
 *
 * <p>运行条件：环境变量 {@code XILITAI_DB_IT=1} + 一个已导入 schema.sql 与 seed.sql 的 MySQL 8
 * （CI 的 Backend job 已注入，见 .github/workflows/ci.yml）。未设置该变量时整类跳过，
 * 因此本地无可用数据库也不会让 {@code mvn -B test} 失败。
 *
 * <p>写操作用 {@code @Transactional} 回滚，测试数据不外泄给同库的其他验证。
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")
@TestPropertySource(properties = "spring.main.banner-mode=off")
@Transactional
@DisplayName("mapper SQL 与 seed 数据的真库验证")
class SchemaConsistencyIT {

    private static final long DOC_ID = 1L;
    private static final long ANNOTATOR_ID = 2L;
    private static final long IT_DRAFT_ID = 990001L;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private GuideMapper guideMapper;

    @Autowired
    private AnnotationDraftMapper draftMapper;

    @Test
    @DisplayName("seed 引用的 guide_version 均已登记，GuideMapper 的真实 SQL 可用")
    void guideVersionsUsedBySeedAreRegistered() {
        String taskGuide = jdbc.queryForObject(
                "SELECT guide_version FROM res_task WHERE task_id = 1", String.class);
        String sampleGuide = jdbc.queryForObject(
                "SELECT guide_version FROM tch_sample_version WHERE sample_version_id = 1", String.class);

        assertThat(guideMapper.countByVersion(taskGuide)).isEqualTo(1);
        assertThat(guideMapper.countByVersion(sampleGuide)).isEqualTo(1);
        assertThat(guideMapper.countByVersion("GUIDE-NOT-SEEDED")).isZero();
    }

    @Test
    @DisplayName("草稿 CAS：仅 expectedVersion 命中时推进版本，锁查询返回同一行状态")
    void draftVersionCasHitsRealTable() {
        jdbc.update("INSERT INTO res_annotation_draft (draft_id, task_id, doc_id, assignment_id, "
                        + "annotator_id, guide_version, round_type, draft_status, version, segments_json, "
                        + "created_by, updated_by) "
                        + "VALUES (?, 1, ?, 1, ?, 'GUIDE-2026.1', 'PROPOSITION', 'DRAFT', 0, "
                        + "JSON_ARRAY(JSON_OBJECT('id', 'P1', 'charStart', 0, 'charEnd', 12)), ?, ?)",
                IT_DRAFT_ID, DOC_ID, ANNOTATOR_ID, ANNOTATOR_ID, ANNOTATOR_ID);

        AnnotationDraftMapper.DraftState locked = draftMapper.findForUpdate(DOC_ID, ANNOTATOR_ID);
        assertThat(locked).isNotNull();
        assertThat(locked.version()).isZero();
        assertThat(locked.status()).isEqualTo("DRAFT");
        assertThat(locked.updatedBy()).isEqualTo(ANNOTATOR_ID);
        assertThat(locked.updatedAt()).isNotNull();

        assertThat(draftMapper.advanceVersion(DOC_ID, ANNOTATOR_ID, 0)).isEqualTo(1);
        assertThat(draftMapper.advanceVersion(DOC_ID, ANNOTATOR_ID, 0)).as("陈旧版本 CAS 失败")
                .isZero();
        assertThat(draftMapper.findForUpdate(DOC_ID, ANNOTATOR_ID).version()).isEqualTo(1);

        // 已提交的草稿不得再被 CAS 推进（draft_status 条件）
        jdbc.update("UPDATE res_annotation_draft SET draft_status = 'SUBMITTED' WHERE draft_id = ?",
                IT_DRAFT_ID);
        assertThat(draftMapper.advanceVersion(DOC_ID, ANNOTATOR_ID, 1)).isZero();
    }

    @Test
    @DisplayName("segments_json 以 JSON 列存储且可在服务层用文本往返（M2 阻塞项 B3 的口径）")
    void segmentsJsonRoundTrip() {
        jdbc.update("INSERT INTO res_annotation_draft (draft_id, task_id, doc_id, assignment_id, "
                        + "annotator_id, guide_version, round_type, draft_status, version, segments_json, "
                        + "created_by, updated_by) "
                        + "VALUES (?, 1, ?, 1, ?, 'GUIDE-2026.1', 'PROPOSITION', 'DRAFT', 0, "
                        + "JSON_ARRAY(JSON_OBJECT('id', 'P1', 'charStart', 0, 'charEnd', 12), "
                        + "JSON_OBJECT('id', 'P2', 'charStart', 12, 'charEnd', 25)), ?, ?)",
                IT_DRAFT_ID, DOC_ID, ANNOTATOR_ID, ANNOTATOR_ID, ANNOTATOR_ID);

        String raw = jdbc.queryForObject(
                "SELECT segments_json FROM res_annotation_draft WHERE draft_id = ?",
                String.class, IT_DRAFT_ID);
        assertThat(raw).contains("\"P1\"").contains("charStart");

        // JSON 标量取回显式 CAST，避免驱动把 JSON number 映射成非 Integer 类型
        Long secondStart = jdbc.queryForObject(
                "SELECT CAST(JSON_EXTRACT(segments_json, '$[1].charStart') AS SIGNED) "
                        + "FROM res_annotation_draft WHERE draft_id = ?", Long.class, IT_DRAFT_ID);
        assertThat(secondStart).isEqualTo(12L);

        assertThat(jdbc.queryForObject(
                "SELECT JSON_TYPE(segments_json) FROM res_annotation_draft WHERE draft_id = ?",
                String.class, IT_DRAFT_ID)).isEqualTo("ARRAY");
    }
}
