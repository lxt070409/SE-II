package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SampleServiceTest {

    private SampleMapper sampleMapper;
    private SampleService sampleService;

    @BeforeEach
    void setUp() {
        sampleMapper = mock(SampleMapper.class);
        sampleService = new SampleService(sampleMapper);
    }

    private SampleMapper.SampleRow sample(long teacherId) {
        return new SampleMapper.SampleRow(1, "样例", teacherId, "A", null, "DRAFT", 1);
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
}
