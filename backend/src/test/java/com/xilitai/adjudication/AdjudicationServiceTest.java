package com.xilitai.adjudication;

import com.xilitai.adjudication.dto.AdjudicationRequests;
import com.xilitai.adjudication.dto.AdjudicationRequests.Decision;
import com.xilitai.adjudication.dto.AdjudicationRequests.DecisionItem;
import com.xilitai.adjudication.dto.AdjudicationRequests.ItemType;
import com.xilitai.adjudication.dto.AdjudicationRequests.RelationType;
import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.mapper.FrozenSnapshotMapper;
import com.xilitai.adjudication.service.AdjudicationService;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.vo.AdjudicationRoundVO;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import com.xilitai.task.vo.AssignmentVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 命题轮 / 关系轮裁定（UC-14、UC-15，设计说明书 7.4、7.5）行为测试。
 */
@ExtendWith(MockitoExtension.class)
class AdjudicationServiceTest {

    private static final AuthUserContext ADJUDICATOR =
            new AuthUserContext(9L, List.of("ADJUDICATOR"), "ADJUDICATOR");

    private static final String LABEL_SNAPSHOT = """
            {"guideVersion":"GUIDE-2026.1","codes":["SF","GF","SM","SM-C","GM","GM-L","GM-I","GM-U","GM-M","GM-O","IS","AS","SS","JG","JD","Non-O"]}""";

    private static final String PROP_V1 = """
            {"textSnapshot":"text","charStart":0,"charEnd":100,
             "segments":[{"id":"s1","charStart":0,"charEnd":10}],
             "propositions":[{"id":"p1","code":"P1","segmentId":"s1","text":"甲","labelCode":"SF"}],
             "relations":[]}""";

    private static final String PROP_V2 = """
            {"textSnapshot":"text","charStart":0,"charEnd":100,
             "segments":[{"id":"s1","charStart":0,"charEnd":12}],
             "propositions":[{"id":"p1","code":"P1","segmentId":"s1","text":"甲","labelCode":"SF"}],
             "relations":[]}""";

    private static final String REL_V1 = """
            {"textSnapshot":"text","charStart":0,"charEnd":100,
             "segments":[{"id":"s1","charStart":0,"charEnd":10},{"id":"s2","charStart":10,"charEnd":20}],
             "propositions":[{"id":"p1","code":"P1","segmentId":"s1","text":"甲","labelCode":"SF"},
                             {"id":"p2","code":"P2","segmentId":"s2","text":"乙","labelCode":"SF"}],
             "relations":[{"id":"r1","code":"R1","type":"S",
                           "fromRef":{"kind":"PROPOSITION","id":"p1"},
                           "toRef":{"kind":"PROPOSITION","id":"p2"}}]}""";

    private static final String REL_V2 = REL_V1.replace("\"type\":\"S\"", "\"type\":\"A\"");

    private static final String REL_I_V1 = """
            {"textSnapshot":"text","charStart":0,"charEnd":100,
             "segments":[{"id":"s1","charStart":0,"charEnd":10},{"id":"s2","charStart":10,"charEnd":20}],
             "propositions":[{"id":"p1","code":"P1","segmentId":"s1","text":"甲","labelCode":"SF"},
                             {"id":"p2","code":"P2","segmentId":"s2","text":"乙","labelCode":"SF"}],
             "relations":[{"id":"r1","code":"R1","type":"I","memberRefs":[
                           {"kind":"PROPOSITION","id":"p1"},{"kind":"PROPOSITION","id":"p2"}]}]}""";

    private static final String CYCLE_V1 = """
            {"textSnapshot":"text","charStart":0,"charEnd":100,
             "segments":[{"id":"s1","charStart":0,"charEnd":10},{"id":"s2","charStart":10,"charEnd":20},
                         {"id":"s3","charStart":20,"charEnd":30}],
             "propositions":[{"id":"p1","code":"P1","segmentId":"s1","text":"甲","labelCode":"SF"},
                             {"id":"p2","code":"P2","segmentId":"s2","text":"乙","labelCode":"SF"},
                             {"id":"p3","code":"P3","segmentId":"s3","text":"丙","labelCode":"SF"}],
             "relations":[{"id":"r1","code":"R1","type":"S",
                           "fromRef":{"kind":"PROPOSITION","id":"p1"},
                           "toRef":{"kind":"PROPOSITION","id":"p2"}},
                          {"id":"r2","code":"R2","type":"S",
                           "fromRef":{"kind":"PROPOSITION","id":"p2"},
                           "toRef":{"kind":"PROPOSITION","id":"p3"}},
                          {"id":"r3","code":"R3","type":"S",
                           "fromRef":{"kind":"PROPOSITION","id":"p3"},
                           "toRef":{"kind":"PROPOSITION","id":"p1"}}]}""";

    private static final String CYCLE_V2 = CYCLE_V1
            .replaceFirst("\"id\":\"r3\",\"code\":\"R3\",\"type\":\"S\"", "\"id\":\"r3\",\"code\":\"R3\",\"type\":\"A\"");

    @Mock
    private AdjudicationMapper adjudicationMapper;
    @Mock
    private DocumentMapper documentMapper;
    @Mock
    private AssignmentService assignmentService;
    @Mock
    private SecurityService securityService;
    @Mock
    private FrozenSnapshotMapper frozenSnapshotMapper;

    private AdjudicationService service;

    @BeforeEach
    void setUp() {
        ComparisonService comparisonService =
                new ComparisonService(adjudicationMapper, documentMapper, assignmentService, securityService,
                        frozenSnapshotMapper);
        service = new AdjudicationService(adjudicationMapper, documentMapper, assignmentService,
                securityService, comparisonService);
    }

    private static DocumentRecord document() {
        DocumentRecord record = new DocumentRecord();
        record.setDocId(1L);
        record.setTaskId(10L);
        record.setCaseNo("CASE-1");
        return record;
    }

    private static SubmissionRow submission(long submissionId, String roundType, String snapshotJson) {
        return new SubmissionRow(submissionId, 10L, 1L, 2L, "甲", roundType, 1, snapshotJson,
                LocalDateTime.of(2026, 12, 15, 10, 0));
    }

    private static DecisionItem selectVersion(String itemKey, long sourceVersionId) {
        return new DecisionItem(itemKey, Decision.SELECT_VERSION, sourceVersionId,
                null, null, null, null, null, null);
    }

    private static DecisionItem exclude(String itemKey) {
        return new DecisionItem(itemKey, Decision.EXCLUDE, null, null, null, null, null, null, "重复标注");
    }

    private static AdjudicationRequests.Decide decide(ItemType type, Integer expectedRound,
                                                       DecisionItem... items) {
        return new AdjudicationRequests.Decide(type, expectedRound, List.of(items));
    }

    private void stubDocument() {
        when(documentMapper.findById(1L)).thenReturn(document());
        when(assignmentService.requireAnnotationDocument(eq(10L), eq(1L), eq(9L), eq("ADJUDICATOR"), eq(true)))
                .thenReturn(new AssignmentVO.AnnotationDocument(10L, 1L, 5L, "ACTIVE", "GUIDE-2026.1",
                        LABEL_SNAPSHOT, "V1", "text", 0, 4));
        lenient().when(adjudicationMapper.countFreeze(1L)).thenReturn(0);
        // Mockito 对包装类型 Long 的默认答案是 0L（非 null），这里显式声明「该轮尚未定稿」。
        lenient().when(adjudicationMapper.findFinalVersionId(1L, 1)).thenReturn(null);
        lenient().when(adjudicationMapper.findFinalVersionId(1L, 2)).thenReturn(null);
        lenient().when(adjudicationMapper.listDecisions(1L, 1, "PROPOSITION")).thenReturn(List.of());
        lenient().when(adjudicationMapper.listDecisions(1L, 2, "RELATION")).thenReturn(List.of());
    }

    private BusinessException decideError(AdjudicationRequests.Decide request) {
        return catchThrowableOfType(BusinessException.class, () -> service.decide(ADJUDICATOR, 1L, request));
    }

    @Test
    void 选版本结论落库并返回本轮统计() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        AdjudicationRoundVO response = service.decide(ADJUDICATOR, 1L,
                decide(ItemType.PROPOSITION, 1, selectVersion("P1", 101)));

        verify(adjudicationMapper).upsertDecision(eq(1L), eq(1), eq("PROPOSITION"), eq("P1"),
                eq("SELECT_VERSION"), eq("101"), isNull(), eq("SF"), isNull(), isNull(), isNull(), isNull(),
                isNull(), eq(9L));
        assertThat(response.round()).isEqualTo(1);
        assertThat(response.itemType()).isEqualTo("PROPOSITION");
        assertThat(response.decidedCount()).isEqualTo(1);
        assertThat(response.remainingCount()).isZero();
        assertThat(response.allDecided()).isFalse();
    }

    @Test
    void 已冻结文书不可再裁定() {
        stubDocument();
        when(adjudicationMapper.countFreeze(1L)).thenReturn(1);

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1, exclude("P1")));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("已定稿冻结");
    }

    @Test
    void 期望轮次与实际轮次不符返回4002() {
        stubDocument();

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 2, exclude("P1")));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("轮次已变化");
    }

    @Test
    void 该轮尚无有效提交返回4002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of());

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1, exclude("P1")));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("命题轮尚无有效提交快照");
    }

    @Test
    void 条目不存在返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1, exclude("NOT-EXIST")));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("不存在于本轮比对");
    }

    @Test
    void 同一请求内条目重复返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1,
                exclude("P1"), exclude("P1")));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("重复");
    }

    @Test
    void 选版本缺少版本号返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1,
                new DecisionItem("P1", Decision.SELECT_VERSION, null, null, null, null, null, null, null)));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("sourceVersionId");
    }

    @Test
    void 所选版本不包含该条目返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1, selectVersion("P1", 999)));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("不包含该条目");
    }

    @Test
    void 合并缺少合并文本返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1,
                new DecisionItem("P1", Decision.MERGE, null, " ", null, null, null, null, null)));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("mergedText");
    }

    @Test
    void 新建命题缺少标签返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1,
                new DecisionItem("P1", Decision.CREATE_NEW, null, null, null, null, null, null, null)));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("labelCode");
    }

    @Test
    void 剔除缺少原因返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException ex = decideError(decide(ItemType.PROPOSITION, 1,
                new DecisionItem("P1", Decision.EXCLUDE, null, null, null, null, null, null, null)));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("comment");
    }

    @Test
    void 关系裁定端点不存在返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_V1),
                submission(202, "RELATION", REL_V2)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.MERGE, null, "合并关系", null, RelationType.S,
                        "P9", "P1", null)));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("关系起点不存在");
    }

    @Test
    void 关系裁定自环返回3002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_V1),
                submission(202, "RELATION", REL_V2)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.MERGE, null, "合并关系", null, RelationType.S,
                        "P1", "P1", null)));

        assertThat(ex.getCode()).isEqualTo(3002);
        assertThat(ex.getMessage()).contains("不能自环");
    }

    @ParameterizedTest
    @CsvSource({"A,P1,P2", "M,P2,P1", "M,P3,R1"})
    void 同向平行边和无向匹配不构成有向环(RelationType type, String from, String to) {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", CYCLE_V1),
                submission(202, "RELATION", CYCLE_V2)));

        // R1=S(P1,P2)、R2=S(P2,P3) 为一致项，仅调整分歧项 R3。
        AdjudicationRoundVO result = service.decide(ADJUDICATOR, 1L,
                decide(ItemType.RELATION, 2, new DecisionItem("R3", Decision.CREATE_NEW,
                        null, null, null, type, from, to, null)));
        assertThat(result.decidedCount()).isEqualTo(1);
        assertThat(result.remainingCount()).isZero();
    }

    @Test
    void 无向匹配仍拒绝自环和嵌套引用环() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", CYCLE_V1),
                submission(202, "RELATION", CYCLE_V2)));

        DecisionItem self = new DecisionItem("R3", Decision.CREATE_NEW,
                null, null, null, RelationType.M, "P1", "P1", null);
        assertThat(decideError(decide(ItemType.RELATION, 2, self)).getCode()).isEqualTo(3002);
        DecisionItem first = new DecisionItem("R1", Decision.CREATE_NEW,
                null, null, null, RelationType.S, "R3", "P2", null);
        DecisionItem third = new DecisionItem("R3", Decision.CREATE_NEW,
                null, null, null, RelationType.M, "P3", "R1", null);
        assertThat(decideError(decide(ItemType.RELATION, 2, first, third)).getCode()).isEqualTo(3002);
        DecisionItem identity = new DecisionItem("R1", Decision.CREATE_NEW,
                null, null, null, RelationType.I, null, null, null, List.of("P2", "R3"));
        assertThat(decideError(decide(ItemType.RELATION, 2, identity, third)).getCode()).isEqualTo(3002);
    }

    @Test
    void 裁定后的关系成环返回3002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", CYCLE_V1),
                submission(202, "RELATION", CYCLE_V2)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R3", Decision.MERGE, null, "合并关系", null, RelationType.S,
                        "P3", "P1", null)));

        assertThat(ex.getCode()).isEqualTo(3002);
        assertThat(ex.getMessage()).contains("存在环");
    }

    @Test
    void 关系裁定合并成功落库() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_V1),
                submission(202, "RELATION", REL_V2)));

        AdjudicationRoundVO response = service.decide(ADJUDICATOR, 1L,
                decide(ItemType.RELATION, 2,
                        new DecisionItem("R1", Decision.MERGE, null, "合并关系", null, RelationType.S,
                                "P1", "P2", null)));

        verify(adjudicationMapper).upsertDecision(eq(1L), eq(2), eq("RELATION"), eq("R1"),
                eq("MERGE"), isNull(), eq("合并关系"), isNull(), eq("S"), eq("P1"), eq("P2"), isNull(),
                isNull(), eq(9L));
        assertThat(response.itemType()).isEqualTo("RELATION");
        assertThat(response.decidedCount()).isEqualTo(1);
    }

    @Test
    void 命题裁定非法标签返回9002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        BusinessException unknown = decideError(decide(ItemType.PROPOSITION, 1,
                new DecisionItem("P1", Decision.CREATE_NEW, null, null, "XX", null, null, null, null)));
        assertThat(unknown.getCode()).isEqualTo(9002);
        assertThat(unknown.getMessage()).contains("不在任务标签快照中");

        BusinessException gmWithoutChild = decideError(decide(ItemType.PROPOSITION, 1,
                new DecisionItem("P1", Decision.CREATE_NEW, null, null, "GM", null, null, null, null)));
        assertThat(gmWithoutChild.getCode()).isEqualTo(9002);
        assertThat(gmWithoutChild.getMessage()).contains("GM 必须选择二级标签");
    }

    @Test
    void 命题裁定二级标签GM_L合法落库() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, "PROPOSITION", PROP_V1),
                submission(102, "PROPOSITION", PROP_V2)));

        service.decide(ADJUDICATOR, 1L, decide(ItemType.PROPOSITION, 1,
                new DecisionItem("P1", Decision.CREATE_NEW, null, null, "GM-L", null, null, null, null)));

        verify(adjudicationMapper).upsertDecision(eq(1L), eq(1), eq("PROPOSITION"), eq("P1"),
                eq("CREATE_NEW"), isNull(), isNull(), eq("GM-L"), isNull(), isNull(), isNull(), isNull(),
                isNull(), eq(9L));
    }

    @Test
    void 采纳I关系版本把成员键写入裁定结论() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_I_V1)));

        service.decide(ADJUDICATOR, 1L, decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.SELECT_VERSION, 201L, null, null, null, null, null, null, null)));

        verify(adjudicationMapper).upsertDecision(eq(1L), eq(2), eq("RELATION"), eq("R1"),
                eq("SELECT_VERSION"), eq("201"), isNull(), isNull(), eq("I"), isNull(), isNull(),
                eq("[\"P1\",\"P2\"]"), isNull(), eq(9L));
    }

    @Test
    void 新建I关系时成员键规范排序后落库() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_I_V1)));

        service.decide(ADJUDICATOR, 1L, decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.CREATE_NEW, null, "同一关系", null, RelationType.I,
                        null, null, null, List.of("P2", "P1"))));

        verify(adjudicationMapper).upsertDecision(eq(1L), eq(2), eq("RELATION"), eq("R1"),
                eq("CREATE_NEW"), isNull(), isNull(), isNull(), eq("I"), isNull(), isNull(),
                eq("[\"P1\",\"P2\"]"), isNull(), eq(9L));
    }

    @Test
    void I关系成员不足两个返回9002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_I_V1)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.CREATE_NEW, null, "同一关系", null, RelationType.I,
                        null, null, null, List.of("P1"))));

        assertThat(ex.getCode()).isEqualTo(9002);
        assertThat(ex.getMessage()).contains("至少需要两个不同成员");
    }

    @Test
    void I关系成员重复返回9002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_I_V1)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.CREATE_NEW, null, "同一关系", null, RelationType.I,
                        null, null, null, List.of("P1", "P1"))));

        assertThat(ex.getCode()).isEqualTo(9002);
        assertThat(ex.getMessage()).contains("不能重复");
    }

    @Test
    void I关系引用不存在成员返回3004() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_I_V1)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.CREATE_NEW, null, "同一关系", null, RelationType.I,
                        null, null, null, List.of("P1", "P9"))));

        assertThat(ex.getCode()).isEqualTo(3004);
        assertThat(ex.getMessage()).contains("关系成员不存在");
    }

    @Test
    void 非I关系填写成员键返回9002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_V1),
                submission(202, "RELATION", REL_V2)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.CREATE_NEW, null, "合并关系", null, RelationType.S,
                        "P1", "P2", null, List.of("P1", "P2"))));

        assertThat(ex.getCode()).isEqualTo(9002);
        assertThat(ex.getMessage()).contains("非 I 关系不得填写成员");
    }

    @Test
    void I关系填写端点返回9002() {
        stubDocument();
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(201, "RELATION", REL_I_V1)));

        BusinessException ex = decideError(decide(ItemType.RELATION, 2,
                new DecisionItem("R1", Decision.CREATE_NEW, null, "同一关系", null, RelationType.I,
                        "P1", "P2", null, List.of("P1", "P2"))));

        assertThat(ex.getCode()).isEqualTo(9002);
        assertThat(ex.getMessage()).contains("I 关系不得填写");
    }
}
