package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SampleServiceTest {

    private SampleMapper sampleMapper;
    private FrozenSnapshotQueryService frozenSnapshotQueryService;
    private SampleService sampleService;

    @BeforeEach
    void setUp() {
        sampleMapper = mock(SampleMapper.class);
        frozenSnapshotQueryService = mock(FrozenSnapshotQueryService.class);
        sampleService = new SampleService(sampleMapper, frozenSnapshotQueryService);
    }

    private SampleMapper.SampleRow sample(long teacherId) {
        return sample(teacherId, "A");
    }

    private SampleMapper.SampleRow sample(long teacherId, String sourceType) {
        return new SampleMapper.SampleRow(1, "样例", teacherId, sourceType, null, "DRAFT", 1);
    }

    private SampleMapper.SampleVersionRow version(OffsetDateTime frozenAt) {
        return new SampleMapper.SampleVersionRow(
                10, 1, 1, "v1", "原文".repeat(120), frozenAt == null ? null : 4L, frozenAt, 0);
    }

    private List<SampleMapper.SampleItemRow> validItems() {
        return List.of(
                new SampleMapper.SampleItemRow(1, 10, "P", 1, 0, 10, "AS", null, null, null, null, "主张解释"),
                new SampleMapper.SampleItemRow(2, 10, "P", 2, 10, 20, "SM", "SM-C", null, null, null, "理由解释"),
                new SampleMapper.SampleItemRow(3, 10, "P", 3, 20, 30, "GM", "GM-L", null, null, null, "形式理由解释"),
                new SampleMapper.SampleItemRow(4, 10, "R", 1, null, null, null, null, "S", "2", "1", "关系解释"));
    }

    @Test
    void 样例详情仅owner可查看() {
        when(sampleMapper.findSample(1)).thenReturn(sample(4L));
        when(sampleMapper.findLatestVersion(1)).thenReturn(version(null));
        when(sampleMapper.listItems(10)).thenReturn(validItems());

        var detail = sampleService.getSample(1, 4L);
        assertThat(detail.version().items()).hasSize(4);

        assertThatThrownBy(() -> sampleService.getSample(1, 9L))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));
    }

    @Test
    void 固化五项校验通过写入指南版本并置已固化() {
        when(sampleMapper.findSample(1)).thenReturn(sample(4L));
        when(sampleMapper.findLatestVersion(1)).thenReturn(version(null));
        when(sampleMapper.listItems(10)).thenReturn(validItems());

        sampleService.freezeSample(1, 4L, "  v1.2  ");

        verify(sampleMapper).freezeVersion(eq(10L), eq("v1.2"), eq(4L), any());
        verify(sampleMapper).updateSampleStatus(1L, TeachStatus.SAMPLE_SOLIDIFIED);
    }

    @Test
    void 固化五项校验失败聚合明细并返回5004() {
        when(sampleMapper.findSample(1)).thenReturn(sample(4L));
        when(sampleMapper.findLatestVersion(1)).thenReturn(new SampleMapper.SampleVersionRow(
                10, 1, 1, "v1", "太短", null, null, 0));
        when(sampleMapper.listItems(10)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 10, "P", 1, 0, 10, null, null, null, null, null, null),
                new SampleMapper.SampleItemRow(2, 10, "P", 2, 10, 20, "GM", null, null, null, null, "有解释"),
                new SampleMapper.SampleItemRow(3, 10, "R", 1, null, null, null, null, "S", "2", "9", null)));

        assertThatThrownBy(() -> sampleService.freezeSample(1, 4L, " "))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("原文快照须超过 200 字")
                .hasMessageContaining("至少 3 条命题")
                .hasMessageContaining("缺一级标签")
                .hasMessageContaining("GM 缺二级标签")
                .hasMessageContaining("不存在的命题序号")
                .hasMessageContaining("缺少解释说明")
                .hasMessageContaining("指南版本不能为空")
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5004));
        verify(sampleMapper, never()).freezeVersion(anyLong(), anyString(), anyLong(), any());
    }

    @Test
    void 已固化或非owner拒绝固化() {
        when(sampleMapper.findSample(1)).thenReturn(sample(4L));
        when(sampleMapper.findLatestVersion(1)).thenReturn(version(OffsetDateTime.now()));

        assertThatThrownBy(() -> sampleService.freezeSample(1, 4L, "v1"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(5004));

        when(sampleMapper.findLatestVersion(1)).thenReturn(version(null));
        assertThatThrownBy(() -> sampleService.freezeSample(1, 9L, "v1"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(1002));
    }

    @Test
    void 从冻结快照派生F类草稿并复制标签与解释说明() {
        when(frozenSnapshotQueryService.load(1L)).thenReturn(new FrozenSnapshotQueryService.FrozenSampleContent(
                1L, "原文".repeat(120), "GUIDE-2026.1",
                List.of(
                        new FrozenSnapshotQueryService.FrozenProposition(1, 0, 10, "甲", "GM-L"),
                        new FrozenSnapshotQueryService.FrozenProposition(2, 10, 20, "乙", "SM-C"),
                        new FrozenSnapshotQueryService.FrozenProposition(3, 20, 30, "丙", "SF")),
                List.of(new FrozenSnapshotQueryService.FrozenRelation(1, "I", "{1,2}", "{1,2}", "I(1,2)"))));
        doAnswerForSampleAndVersion();

        long sampleId = sampleService.createSampleFromFreeze(4L, new SampleRequest.FromFreeze("派生样例", 1L,
                List.of(new SampleRequest.Explanation("P", 1, "命题一解释"),
                        new SampleRequest.Explanation("P", 2, "命题二解释"),
                        new SampleRequest.Explanation("P", 3, "命题三解释"),
                        new SampleRequest.Explanation("R", 1, "关系解释"))));

        assertThat(sampleId).isEqualTo(88L);
        ArgumentCaptor<SampleMapper.SampleEntity> sampleCaptor =
                ArgumentCaptor.forClass(SampleMapper.SampleEntity.class);
        verify(sampleMapper).insertSample(sampleCaptor.capture());
        SampleMapper.SampleEntity entity = sampleCaptor.getValue();
        assertThat(entity.getTitle()).isEqualTo("派生样例");
        assertThat(entity.getCreatedBy()).isEqualTo(4L);
        assertThat(entity.getSourceType()).isEqualTo("F");
        assertThat(entity.getSourceDocId()).isEqualTo(1L);
        assertThat(entity.getStatus()).isEqualTo(TeachStatus.SAMPLE_DRAFT);
        ArgumentCaptor<SampleMapper.SampleVersionEntity> versionCaptor =
                ArgumentCaptor.forClass(SampleMapper.SampleVersionEntity.class);
        verify(sampleMapper).insertVersion(versionCaptor.capture());
        assertThat(versionCaptor.getValue().getVersionNo()).isEqualTo(1);
        assertThat(versionCaptor.getValue().getGuideVersion()).isEqualTo("GUIDE-2026.1");
        ArgumentCaptor<SampleMapper.SampleItemEntity> itemCaptor =
                ArgumentCaptor.forClass(SampleMapper.SampleItemEntity.class);
        verify(sampleMapper, times(4)).insertItem(itemCaptor.capture());
        List<SampleMapper.SampleItemEntity> items = itemCaptor.getAllValues();
        assertThat(items.get(0).getLabelL1()).isEqualTo("GM");
        assertThat(items.get(0).getLabelL2()).isEqualTo("GM-L");
        assertThat(items.get(1).getLabelL1()).isEqualTo("SM");
        assertThat(items.get(1).getLabelL2()).isEqualTo("SM-C");
        assertThat(items.get(2).getLabelL1()).isEqualTo("SF");
        assertThat(items.get(2).getLabelL2()).isNull();
        assertThat(items.get(3).getRelType()).isEqualTo("I");
        assertThat(items.get(3).getFromSeq()).isEqualTo("{1,2}");
        assertThat(items.get(3).getToSeq()).isEqualTo("{1,2}");
        assertThat(items.get(3).getExplanation()).isEqualTo("关系解释");
    }

    @Test
    void 派生样例解释说明缺失重复或越界返回9002() {
        when(frozenSnapshotQueryService.load(1L)).thenReturn(new FrozenSnapshotQueryService.FrozenSampleContent(
                1L, "原文", "GUIDE-2026.1",
                List.of(new FrozenSnapshotQueryService.FrozenProposition(1, 0, 10, "甲", "SF")),
                List.of(new FrozenSnapshotQueryService.FrozenRelation(1, "S", "1", "1", "S(1,1)"))));

        assertThatThrownBy(() -> sampleService.createSampleFromFreeze(4L, new SampleRequest.FromFreeze(
                "派生样例", 1L, List.of(new SampleRequest.Explanation("P", 1, "命题解释")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("缺少解释说明");
        assertThatThrownBy(() -> sampleService.createSampleFromFreeze(4L, new SampleRequest.FromFreeze(
                "派生样例", 1L, List.of(new SampleRequest.Explanation("P", 1, "a"),
                        new SampleRequest.Explanation("P", 1, "b"),
                        new SampleRequest.Explanation("R", 1, "c")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("重复");
        assertThatThrownBy(() -> sampleService.createSampleFromFreeze(4L, new SampleRequest.FromFreeze(
                "派生样例", 1L, List.of(new SampleRequest.Explanation("P", 1, "a"),
                        new SampleRequest.Explanation("R", 1, "c"),
                        new SampleRequest.Explanation("P", 2, "d")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("冻结快照之外");
        verify(sampleMapper, never()).insertSample(any());
    }

    @Test
    void F类派生样例零关系或I关系可固化() {
        when(sampleMapper.findSample(1)).thenReturn(sample(4L, "F"));
        when(sampleMapper.findLatestVersion(1)).thenReturn(version(null));
        when(sampleMapper.listItems(10)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 10, "P", 1, 0, 10, "AS", null, null, null, null, "主张解释"),
                new SampleMapper.SampleItemRow(2, 10, "P", 2, 10, 20, "SM", "SM-C", null, null, null, "理由解释"),
                new SampleMapper.SampleItemRow(3, 10, "P", 3, 20, 30, "GM", "GM-L", null, null, null, "形式理由解释"),
                new SampleMapper.SampleItemRow(4, 10, "R", 1, null, null, null, null, "I",
                        "{1,2}", "{1,2}", "同一关系解释")));

        sampleService.freezeSample(1, 4L, "GUIDE-2026.1");
        verify(sampleMapper).freezeVersion(eq(10L), eq("GUIDE-2026.1"), eq(4L), any());
        verify(sampleMapper).updateSampleStatus(1L, TeachStatus.SAMPLE_SOLIDIFIED);

        when(sampleMapper.listItems(10)).thenReturn(List.of(
                new SampleMapper.SampleItemRow(1, 10, "P", 1, 0, 10, "AS", null, null, null, null, "主张解释"),
                new SampleMapper.SampleItemRow(2, 10, "P", 2, 10, 20, "SM", "SM-C", null, null, null, "理由解释"),
                new SampleMapper.SampleItemRow(3, 10, "P", 3, 20, 30, "GM", "GM-L", null, null, null, "形式理由解释")));
        sampleService.freezeSample(1, 4L, "GUIDE-2026.1");
        verify(sampleMapper, times(2)).freezeVersion(eq(10L), eq("GUIDE-2026.1"), eq(4L), any());
    }

    private void doAnswerForSampleAndVersion() {
        org.mockito.Mockito.doAnswer(invocation -> {
            SampleMapper.SampleEntity entity = invocation.getArgument(0);
            entity.setSampleId(88L);
            return 1;
        }).when(sampleMapper).insertSample(any(SampleMapper.SampleEntity.class));
        org.mockito.Mockito.doAnswer(invocation -> {
            SampleMapper.SampleVersionEntity entity = invocation.getArgument(0);
            entity.setSampleVersionId(99L);
            return 1;
        }).when(sampleMapper).insertVersion(any(SampleMapper.SampleVersionEntity.class));
    }
}
