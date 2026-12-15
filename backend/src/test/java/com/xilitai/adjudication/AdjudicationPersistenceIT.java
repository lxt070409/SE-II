package com.xilitai.adjudication;

import com.xilitai.adjudication.dto.AdjudicationRequests;
import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.service.AdjudicationService;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.vo.AdjudicationRoundVO;
import com.xilitai.adjudication.vo.ComparisonVO;
import com.xilitai.common.security.AuthUserContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 裁定域真库验证：把 {@link AdjudicationMapper} 的真实 SQL、比对服务与裁定落库打到 MySQL 上跑一遍。
 *
 * <p>运行条件与 {@code SchemaConsistencyIT} 一致：{@code XILITAI_DB_IT=1} + 已导入 schema.sql 与 seed.sql。
 * 未设置该变量时整类跳过。数据写入用 {@code @Transactional} 回滚，不外泄给同库其它验证。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")
@TestPropertySource(properties = "spring.main.banner-mode=off")
@Transactional
@DisplayName("裁定域 mapper SQL 与录入链路的真库验证")
class AdjudicationPersistenceIT {

    private static final long DOC_ID = 1L;
    private static final long TASK_ID = 1L;
    private static final long ANNOTATOR_1 = 2L;
    private static final long ANNOTATOR_2 = 6L;
    private static final long ADJUDICATOR_ID = 3L;
    private static final long DRAFT_1 = 991001L;
    private static final long DRAFT_2 = 991002L;

    private static final AuthUserContext ADJUDICATOR =
            new AuthUserContext(ADJUDICATOR_ID, List.of("ADJUDICATOR"), "ADJUDICATOR");

    /** 两份提交对 P2 的要素标签不同（GF / SF），P1 完全一致。 */
    private static final String SNAPSHOT_A = """
            {"textSnapshot":"甲乙丙丁","charStart":0,"charEnd":4,
             "segments":[{"id":"SG1","charStart":0,"charEnd":2},{"id":"SG2","charStart":2,"charEnd":4}],
             "propositions":[
               {"id":"P1","code":"P1","segmentId":"SG1","text":"甲乙","labelCode":"SF","subLabelCode":null},
               {"id":"P2","code":"P2","segmentId":"SG2","text":"丙丁","labelCode":"GF","subLabelCode":null}],
             "relations":[]}
            """;

    private static final String SNAPSHOT_B = """
            {"textSnapshot":"甲乙丙丁","charStart":0,"charEnd":4,
             "segments":[{"id":"SG1","charStart":0,"charEnd":2},{"id":"SG2","charStart":2,"charEnd":4}],
             "propositions":[
               {"id":"P1","code":"P1","segmentId":"SG1","text":"甲乙","labelCode":"SF","subLabelCode":null},
               {"id":"P2","code":"P2","segmentId":"SG2","text":"丙丁","labelCode":"SF","subLabelCode":null}],
             "relations":[]}
            """;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AdjudicationMapper adjudicationMapper;

    @Autowired
    private ComparisonService comparisonService;

    @Autowired
    private AdjudicationService adjudicationService;

    private long submissionId(long draftId) {
        Long id = jdbc.queryForObject(
                "SELECT submission_id FROM res_annotation_submission WHERE draft_id = ?", Long.class, draftId);
        assertThat(id).isNotNull();
        return id;
    }

    private void insertSubmission(long draftId, long annotatorId) {
        jdbc.update("INSERT INTO res_annotation_submission (draft_id, task_id, doc_id, annotator_id, "
                        + "round_type, version, uniform_text_version, guide_version, snapshot_json) "
                        + "VALUES (?, ?, ?, ?, 'PROPOSITION', 1, 'UV-1', 'GUIDE-2026.1', ?)",
                draftId, TASK_ID, DOC_ID, annotatorId, annotatorId == ANNOTATOR_1 ? SNAPSHOT_A : SNAPSHOT_B);
    }

    @Test
    @DisplayName("有效提交快照读取：只含 current_round 非空的行，按提交时间升序")
    void listSubmissionsReadsValidSnapshots() {
        insertSubmission(DRAFT_1, ANNOTATOR_1);
        insertSubmission(DRAFT_2, ANNOTATOR_2);
        jdbc.update("INSERT INTO res_annotation_submission (draft_id, task_id, doc_id, annotator_id, "
                        + "round_type, version, uniform_text_version, guide_version, snapshot_json, status, withdrawn_at) "
                        + "VALUES (990001, 1, ?, ?, 'PROPOSITION', 2, 'UV-1', 'GUIDE-2026.1', ?, 'WITHDRAWN', "
                        + "CURRENT_TIMESTAMP(3))",
                DOC_ID, ANNOTATOR_1, SNAPSHOT_A);

        List<AdjudicationMapper.SubmissionRow> rows = adjudicationMapper.listSubmissions(DOC_ID);
        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(AdjudicationMapper.SubmissionRow::annotatorId)
                .containsExactly(ANNOTATOR_1, ANNOTATOR_2);
        assertThat(rows.get(0).annotatorName()).isNotBlank();
        assertThat(rows.get(0).snapshotJson()).contains("甲乙");
        assertThat(rows.get(0).roundType()).isEqualTo("PROPOSITION");
    }

    @Test
    @DisplayName("多版本比对：真实快照解析 + 对齐，P1 一致、P2 标签不同各成一条分歧")
    void compareAlignsRealSnapshots() {
        insertSubmission(DRAFT_1, ANNOTATOR_1);
        insertSubmission(DRAFT_2, ANNOTATOR_2);

        ComparisonVO result = comparisonService.compare(ADJUDICATOR, DOC_ID, null, false);

        assertThat(result.docId()).isEqualTo(DOC_ID);
        assertThat(result.round()).isEqualTo(1);
        assertThat(result.versions()).hasSize(2).allMatch(v -> v.round() == 1);
        assertThat(result.items()).hasSize(2).allMatch(i -> i.conflict());
        assertThat(result.summary().propositionConflicts()).isEqualTo(2);
        assertThat(result.summary().relationConflicts()).isZero();

        // includeUnchanged=true 时 P1 也返回，且不是分歧
        ComparisonVO all = comparisonService.compare(ADJUDICATOR, DOC_ID, 1, true);
        assertThat(all.items()).anyMatch(i -> !i.conflict());
        assertThat(all.summary().totalItems()).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("裁定落库：upsert 可重复覆盖同一 item_key，listDecisions 读回最新结论")
    void decideUpsertsDecisionIntoRealTable() {
        insertSubmission(DRAFT_1, ANNOTATOR_1);
        insertSubmission(DRAFT_2, ANNOTATOR_2);
        long versionA = submissionId(DRAFT_1);

        AdjudicationRequests.Decide request = new AdjudicationRequests.Decide(
                AdjudicationRequests.ItemType.PROPOSITION, 1,
                List.of(new AdjudicationRequests.DecisionItem(
                        "P2", AdjudicationRequests.Decision.SELECT_VERSION, versionA,
                        null, "GF", null, null, null, null)));

        AdjudicationRoundVO response = adjudicationService.decide(ADJUDICATOR, DOC_ID, request);

        assertThat(response.round()).isEqualTo(1);
        assertThat(response.itemType()).isEqualTo("PROPOSITION");
        assertThat(response.decidedCount()).isEqualTo(1);
        assertThat(response.allDecided()).isFalse();

        List<AdjudicationMapper.DecisionRow> decisions = adjudicationMapper.listDecisions(DOC_ID, 1, "PROPOSITION");
        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).decision()).isEqualTo("SELECT_VERSION");
        assertThat(decisions.get(0).sourceRef()).isEqualTo(String.valueOf(versionA));
        assertThat(decisions.get(0).labelCode()).isEqualTo("GF");

        // 同一 item_key 再次裁定覆盖，不产生第二行
        AdjudicationRequests.Decide changed = new AdjudicationRequests.Decide(
                AdjudicationRequests.ItemType.PROPOSITION, 1,
                List.of(new AdjudicationRequests.DecisionItem(
                        "P2", AdjudicationRequests.Decision.EXCLUDE, null,
                        null, null, null, null, null, "重复命题")));
        adjudicationService.decide(ADJUDICATOR, DOC_ID, changed);

        List<AdjudicationMapper.DecisionRow> after = adjudicationMapper.listDecisions(DOC_ID, 1, "PROPOSITION");
        assertThat(after).hasSize(1);
        assertThat(after.get(0).decision()).isEqualTo("EXCLUDE");
        assertThat(after.get(0).comment()).isEqualTo("重复命题");
    }

    @Test
    @DisplayName("冻结状态读取：res_freeze_snapshot 有一行时 countFreeze 命中，裁定被 4002 拒绝")
    void freezeBlocksAdjudication() {
        insertSubmission(DRAFT_1, ANNOTATOR_1);
        insertSubmission(DRAFT_2, ANNOTATOR_2);
        jdbc.update("INSERT INTO res_freeze_snapshot (doc_id, prop_version_ref, payload_hash, guide_version, "
                        + "payload, frozen_by) VALUES (?, '1:v1,2:v1', ?, 'GUIDE-2026.1', '{}', ?)",
                DOC_ID, "0".repeat(64), ADJUDICATOR_ID);

        assertThat(adjudicationMapper.countFreeze(DOC_ID)).isEqualTo(1);

        AdjudicationRequests.Decide request = new AdjudicationRequests.Decide(
                AdjudicationRequests.ItemType.PROPOSITION, 1,
                List.of(new AdjudicationRequests.DecisionItem(
                        "P2", AdjudicationRequests.Decision.EXCLUDE, null,
                        null, null, null, null, null, "重复命题")));
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> adjudicationService.decide(ADJUDICATOR, DOC_ID, request))
                .isInstanceOf(com.xilitai.common.web.BusinessException.class)
                .hasMessageContaining("已定稿冻结");
    }
}
