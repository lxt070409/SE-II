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
 * <p>覆盖 {@link FrozenSnapshotQueryService#listDocuments()} 与 {@link FrozenSnapshotQueryService#findSummary(long)}：
 * 列表映射、空列表、单条查询命中与未命中。</p>
 */
@DisplayName("已冻结文书只读查询（列表 + 单条摘要）")
class FrozenSnapshotQueryServiceTest {

    private final FrozenSnapshotMapper mapper = mock(FrozenSnapshotMapper.class);
    private final FrozenSnapshotQueryService service = new FrozenSnapshotQueryService(mapper);

    private static FrozenSnapshotMapper.FrozenDocumentRow row(
            long docId, String caseNo, String cause, String court, String guideVersion) {
        return new FrozenSnapshotMapper.FrozenDocumentRow(
                docId, caseNo, cause, court, guideVersion, OffsetDateTime.parse("2026-12-22T10:00:00+08:00"));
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
}
