package com.xilitai.teach;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 教学样例视图对象（D 域，UC-19）。
 */
public final class SampleVO {

    private SampleVO() {
    }

    /** 样例摘要（列表用）。 */
    public record SampleSummary(
            long sampleId,
            String sampleName,
            String sourceType,
            int status,
            int latestVersionNo,
            OffsetDateTime sourceCopiedAt) {
    }

    /** 样例详情（含最新版本与条目）。 */
    public record SampleDetail(
            long sampleId,
            String sampleName,
            String sourceType,
            int status,
            SampleVersionDetail version) {
    }

    /** 版本详情。 */
    public record SampleVersionDetail(
            long sampleVersionId,
            int versionNo,
            String guideVersion,
            String textSnapshot,
            boolean frozen,
            OffsetDateTime frozenAt,
            int refCount,
            List<SampleItemVO> items) {
    }

    /** 条目视图。 */
    public record SampleItemVO(
            long itemId,
            String itemType,
            int seqNo,
            Integer charStart,
            Integer charEnd,
            String labelL1,
            String labelL2,
            String relType,
            String fromSeq,
            String toSeq,
            String explanation) {
    }
}
