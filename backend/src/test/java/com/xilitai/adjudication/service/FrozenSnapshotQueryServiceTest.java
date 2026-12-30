package com.xilitai.adjudication.service;

import com.xilitai.adjudication.mapper.FrozenSnapshotMapper;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 已冻结科研文书只读查询（UC-19 定稿复制的来源选择）单测。
 *
 * <p>覆盖 {@link FrozenSnapshotQueryService#listDocuments()}、{@link FrozenSnapshotQueryService#findSummary(long)}
 * 以及 {@link FrozenSnapshotQueryService#load(long)}：正常解析与各类损坏快照的拒绝分支。
 * 教学域通过 {@code load} 读取冻结快照，快照缺字段或与记录不一致时必须显式失败，不能带病派生标准答案。</p>
 */
@DisplayName("已冻结文书只读查询（列表 + 单条摘要 + 快照加载）")
class FrozenSnapshotQueryServiceTest {

    private final FrozenSnapshotMapper mapper = mock(FrozenSnapshotMapper.class);
    private final FrozenSnapshotQueryService service = new FrozenSnapshotQueryService(mapper);

    private static FrozenSnapshotMapper.FrozenDocumentRow row(
            long docId, String caseNo, String cause, String court, String guideVersion) {
        return new FrozenSnapshotMapper.FrozenDocumentRow(
                docId, caseNo, cause, court, guideVersion, OffsetDateTime.parse("2026-12-22T10:00:00+08:00"));
    }

    private static FrozenSnapshotMapper.FrozenSource source(String payload) {
        return new FrozenSnapshotMapper.FrozenSource(7L, "原文", 10L, "g1", payload);
    }

    private static String payload(String propositions, String relations) {
        return "{\"schemaVersion\":1,\"docId\":7,\"guideVersion\":\"g1\",\"propositions\":"
                + propositions + ",\"relations\":" + relations + "}";
    }

    private void assertLoadFails(int code, String message) {
        assertThatThrownBy(() -> service.load(7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(message)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("listDocuments 正确映射为摘要列表")
    void listDocumentsMapsRows() {
        when(mapper.listFrozenDocuments()).thenReturn(List.of(
                row(1L, "(2026)民初1号", "合同纠纷", "某法院", "v1"),
                row(2L, "(2026)民初2号", null, null, "v2")));

        List<FrozenSnapshotQueryService.FrozenDocumentSummary> result = service.listDocuments();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).docId()).isEqualTo(1L);
        assertThat(result.get(0).caseNo()).isEqualTo("(2026)民初1号");
        assertThat(result.get(0).cause()).isEqualTo("合同纠纷");
        assertThat(result.get(0).court()).isEqualTo("某法院");
        assertThat(result.get(0).guideVersion()).isEqualTo("v1");
        assertThat(result.get(0).frozenAt()).isNotNull();
        assertThat(result.get(1).cause()).isNull();
        verify(mapper).listFrozenDocuments();
    }

    @Test
    @DisplayName("listDocuments 空列表返回空集合")
    void listDocumentsEmpty() {
        when(mapper.listFrozenDocuments()).thenReturn(List.of());
        assertThat(service.listDocuments()).isEmpty();
    }

    @Test
    @DisplayName("findSummary 命中返回摘要")
    void findSummaryHit() {
        when(mapper.findFrozenDocument(1L)).thenReturn(row(1L, "案号A", "案由A", "法院A", "v1"));

        FrozenSnapshotQueryService.FrozenDocumentSummary summary = service.findSummary(1L);

        assertThat(summary.docId()).isEqualTo(1L);
        assertThat(summary.caseNo()).isEqualTo("案号A");
        verify(mapper).findFrozenDocument(1L);
    }

    @Test
    @DisplayName("findSummary 未命中抛 DOCUMENT_NOT_FOUND")
    void findSummaryMiss() {
        when(mapper.findFrozenDocument(999L)).thenReturn(null);

        assertThatThrownBy(() -> service.findSummary(999L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode())
                        .isEqualTo(2004));
    }

    @Test
    @DisplayName("load 解析冻结快照中的命题与关系")
    void loadParsesFrozenPayload() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(payload(
                "[{\"seqNo\":1,\"charStart\":0,\"charEnd\":2,\"text\":\"甲说\",\"labelCode\":\"SF\"},"
                        + "{\"seqNo\":2,\"charStart\":null,\"charEnd\":null,\"text\":\"  \",\"labelCode\":\"GF\"}]",
                "[{\"seqNo\":1,\"relType\":\"S\",\"fromRef\":\"1\",\"toRef\":\"2\",\"formalExpr\":\"S(1,2)\"}]")));

        FrozenSnapshotQueryService.FrozenSampleContent content = service.load(7L);

        assertThat(content.docId()).isEqualTo(7L);
        assertThat(content.textSnapshot()).isEqualTo("原文");
        assertThat(content.guideVersion()).isEqualTo("g1");
        assertThat(content.propositions()).hasSize(2);
        FrozenSnapshotQueryService.FrozenProposition first = content.propositions().get(0);
        assertThat(first.seqNo()).isEqualTo(1);
        assertThat(first.charStart()).isEqualTo(0);
        assertThat(first.charEnd()).isEqualTo(2);
        assertThat(first.text()).isEqualTo("甲说");
        assertThat(first.labelCode()).isEqualTo("SF");
        FrozenSnapshotQueryService.FrozenProposition second = content.propositions().get(1);
        assertThat(second.charStart()).isNull();
        assertThat(second.charEnd()).isNull();
        assertThat(second.text()).isNull();
        assertThat(second.labelCode()).isEqualTo("GF");
        assertThat(content.relations()).hasSize(1);
        FrozenSnapshotQueryService.FrozenRelation rel = content.relations().get(0);
        assertThat(rel.seqNo()).isEqualTo(1);
        assertThat(rel.relType()).isEqualTo("S");
        assertThat(rel.fromRef()).isEqualTo("1");
        assertThat(rel.toRef()).isEqualTo("2");
        assertThat(rel.formalExpr()).isEqualTo("S(1,2)");
        verify(mapper).findFrozenSource(7L);
    }

    @Test
    @DisplayName("load 允许快照不带 docId/guideVersion，也允许空命题集与关系集")
    void loadToleratesOptionalMetaFields() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(
                "{\"propositions\":[],\"relations\":[]}"));

        FrozenSnapshotQueryService.FrozenSampleContent content = service.load(7L);

        assertThat(content.docId()).isEqualTo(7L);
        assertThat(content.guideVersion()).isEqualTo("g1");
        assertThat(content.propositions()).isEmpty();
        assertThat(content.relations()).isEmpty();
    }

    @Test
    @DisplayName("load 未命中来源文书抛 DOCUMENT_NOT_FOUND")
    void loadRejectsMissingDocument() {
        when(mapper.findFrozenSource(7L)).thenReturn(null);

        assertLoadFails(2004, "来源文书不存在");
    }

    @Test
    @DisplayName("load 未冻结或无快照抛 4002")
    void loadRejectsUnfrozenDocument() {
        when(mapper.findFrozenSource(7L)).thenReturn(
                new FrozenSnapshotMapper.FrozenSource(7L, "原文", null, "g1", null));
        assertLoadFails(4002, "来源文书尚未定稿冻结");

        when(mapper.findFrozenSource(7L)).thenReturn(
                new FrozenSnapshotMapper.FrozenSource(7L, "原文", 10L, "g1", "   "));
        assertLoadFails(4002, "来源文书尚未定稿冻结");
    }

    @Test
    @DisplayName("load 原文为空抛 4002")
    void loadRejectsBlankTextSnapshot() {
        when(mapper.findFrozenSource(7L)).thenReturn(
                new FrozenSnapshotMapper.FrozenSource(7L, "  ", 10L, "g1", payload("[]", "[]")));

        assertLoadFails(4002, "来源文书原文为空");
    }

    @Test
    @DisplayName("load 快照缺指南版本抛 9001")
    void loadRejectsMissingGuideVersion() {
        when(mapper.findFrozenSource(7L)).thenReturn(
                new FrozenSnapshotMapper.FrozenSource(7L, "原文", 10L, null, payload("[]", "[]")));

        assertLoadFails(9001, "冻结快照缺少指南版本");
    }

    @Test
    @DisplayName("load 快照不是合法 JSON 或不是对象抛 9001")
    void loadRejectsMalformedJson() {
        when(mapper.findFrozenSource(7L)).thenReturn(source("{oops"));
        assertLoadFails(9001, "冻结快照无法解析");

        when(mapper.findFrozenSource(7L)).thenReturn(source("[]"));
        assertLoadFails(9001, "冻结快照格式错误");

        when(mapper.findFrozenSource(7L)).thenReturn(source("null"));
        assertLoadFails(9001, "冻结快照格式错误");
    }

    @Test
    @DisplayName("load 快照 docId 与来源文书不一致抛 9001")
    void loadRejectsDocIdMismatch() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(
                "{\"docId\":8,\"guideVersion\":\"g1\",\"propositions\":[],\"relations\":[]}"));

        assertLoadFails(9001, "冻结快照与来源文书不一致");
    }

    @Test
    @DisplayName("load 快照指南版本与记录不一致抛 9001")
    void loadRejectsGuideVersionMismatch() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(
                "{\"docId\":7,\"guideVersion\":\"g2\",\"propositions\":[],\"relations\":[]}"));

        assertLoadFails(9001, "冻结快照指南版本与记录不一致");
    }

    @Test
    @DisplayName("load 缺命题集或关系集、或数组类型不对抛 9001")
    void loadRejectsMissingCollection() {
        when(mapper.findFrozenSource(7L)).thenReturn(source("{\"docId\":7,\"guideVersion\":\"g1\"}"));
        assertLoadFails(9001, "冻结快照缺少命题集或关系集");

        when(mapper.findFrozenSource(7L)).thenReturn(source(
                "{\"docId\":7,\"guideVersion\":\"g1\",\"propositions\":{},\"relations\":[]}"));
        assertLoadFails(9001, "冻结快照缺少命题集或关系集");

        when(mapper.findFrozenSource(7L)).thenReturn(source(
                "{\"docId\":7,\"guideVersion\":\"g1\",\"propositions\":[],\"relations\":\"x\"}"));
        assertLoadFails(9001, "冻结快照缺少命题集或关系集");
    }

    @Test
    @DisplayName("load 命题缺标签抛 9001")
    void loadRejectsPropositionWithoutLabel() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(payload(
                "[{\"seqNo\":1,\"charStart\":0,\"charEnd\":2,\"text\":\"甲说\"}]", "[]")));

        assertLoadFails(9001, "冻结快照命题缺少标签");

        when(mapper.findFrozenSource(7L)).thenReturn(source(payload(
                "[{\"seqNo\":1,\"charStart\":0,\"charEnd\":2,\"text\":\"甲说\",\"labelCode\":\"  \"}]", "[]")));
        assertLoadFails(9001, "冻结快照命题缺少标签");
    }

    @Test
    @DisplayName("load 关系缺类型、端点或形式化表达抛 9001")
    void loadRejectsIncompleteRelation() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(payload("[]",
                "[{\"seqNo\":1,\"relType\":\"S\",\"fromRef\":\"1\",\"toRef\":\"2\"}]")));
        assertLoadFails(9001, "冻结快照关系条目格式错误");

        when(mapper.findFrozenSource(7L)).thenReturn(source(payload("[]",
                "[{\"seqNo\":1,\"relType\":\"S\",\"fromRef\":\"1\",\"formalExpr\":\"S(1,2)\"}]")));
        assertLoadFails(9001, "冻结快照关系条目格式错误");
    }

    @Test
    @DisplayName("load 条目的 seqNo 缺失或非整数抛 9001")
    void loadRejectsBadSeqNo() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(payload(
                "[{\"charStart\":0,\"charEnd\":2,\"text\":\"甲说\",\"labelCode\":\"SF\"}]", "[]")));
        assertLoadFails(9001, "冻结快照缺少字段：seqNo");

        when(mapper.findFrozenSource(7L)).thenReturn(source(payload("[]",
                "[{\"seqNo\":\"一\",\"relType\":\"S\",\"fromRef\":\"1\",\"toRef\":\"2\",\"formalExpr\":\"S(1,2)\"}]")));
        assertLoadFails(9001, "冻结快照缺少字段：seqNo");
    }

    @Test
    @DisplayName("load 命题的 charStart/charEnd 不是整数抛 9001")
    void loadRejectsBadCharRange() {
        when(mapper.findFrozenSource(7L)).thenReturn(source(payload(
                "[{\"seqNo\":1,\"charStart\":\"起点\",\"charEnd\":2,\"text\":\"甲说\",\"labelCode\":\"SF\"}]", "[]")));

        assertLoadFails(9001, "冻结快照字段格式错误：charStart");

        when(mapper.findFrozenSource(7L)).thenReturn(source(payload(
                "[{\"seqNo\":1,\"charStart\":0,\"charEnd\":99999999999,\"text\":\"甲说\",\"labelCode\":\"SF\"}]", "[]")));
        assertLoadFails(9001, "冻结快照字段格式错误：charEnd");
    }
}
