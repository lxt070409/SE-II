package com.xilitai.teach;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 教学样例数据访问（D 域，UC-19）。
 *
 * <p>跨聚合：tch_sample / tch_sample_version / tch_sample_item。
 * 查询结果用 record（不可变行），插入实体用可变 class 以支持 useGeneratedKeys 回填主键。</p>
 */
@Mapper
public interface SampleMapper {

    // ---- 样例 ----

    List<SampleRow> listSamples(@Param("ownerId") long ownerId,
                                @Param("offset") int offset,
                                @Param("size") int size);

    long countSamples(@Param("ownerId") long ownerId);

    SampleRow findSample(@Param("sampleId") long sampleId);

    int insertSample(SampleEntity sample);

    int updateSampleStatus(@Param("sampleId") long sampleId, @Param("status") int status);

    // ---- 版本 ----

    SampleVersionRow findLatestVersion(@Param("sampleId") long sampleId);

    SampleVersionRow findVersion(@Param("sampleVersionId") long sampleVersionId);

    int insertVersion(SampleVersionEntity version);

    int freezeVersion(@Param("sampleVersionId") long sampleVersionId,
                      @Param("frozenBy") long frozenBy,
                      @Param("frozenAt") OffsetDateTime frozenAt);

    // ---- 条目 ----

    List<SampleItemRow> listItems(@Param("sampleVersionId") long sampleVersionId);

    int insertItem(SampleItemEntity item);

    int deleteItemsByVersion(@Param("sampleVersionId") long sampleVersionId);

    // ---- 查询行（不可变） ----

    record SampleRow(
            long sampleId,
            String sampleName,
            long ownerId,
            String sourceType,
            Long sourceDocId,
            int status,
            int latestVersionNo,
            OffsetDateTime sourceCopiedAt) {
    }

    record SampleVersionRow(
            long sampleVersionId,
            long sampleId,
            int versionNo,
            String guideVersion,
            String textSnapshot,
            Long frozenBy,
            OffsetDateTime frozenAt,
            int refCount) {
    }

    record SampleItemRow(
            long itemId,
            long sampleVersionId,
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

    // ---- 插入实体（可变，用于回填主键） ----

    class SampleEntity {
        private long sampleId;
        private String sampleName;
        private long ownerId;
        private String sourceType;
        private Long sourceDocId;
        private int status;
        private int latestVersionNo;
        private OffsetDateTime sourceCopiedAt;

        public long getSampleId() { return sampleId; }
        public void setSampleId(long sampleId) { this.sampleId = sampleId; }
        public String getSampleName() { return sampleName; }
        public void setSampleName(String sampleName) { this.sampleName = sampleName; }
        public long getOwnerId() { return ownerId; }
        public void setOwnerId(long ownerId) { this.ownerId = ownerId; }
        public String getSourceType() { return sourceType; }
        public void setSourceType(String sourceType) { this.sourceType = sourceType; }
        public Long getSourceDocId() { return sourceDocId; }
        public void setSourceDocId(Long sourceDocId) { this.sourceDocId = sourceDocId; }
        public int getStatus() { return status; }
        public void setStatus(int status) { this.status = status; }
        public int getLatestVersionNo() { return latestVersionNo; }
        public void setLatestVersionNo(int latestVersionNo) { this.latestVersionNo = latestVersionNo; }
        public OffsetDateTime getSourceCopiedAt() { return sourceCopiedAt; }
        public void setSourceCopiedAt(OffsetDateTime sourceCopiedAt) { this.sourceCopiedAt = sourceCopiedAt; }
    }

    class SampleVersionEntity {
        private long sampleVersionId;
        private long sampleId;
        private int versionNo;
        private String guideVersion;
        private String textSnapshot;
        private Long frozenBy;
        private OffsetDateTime frozenAt;
        private int refCount;

        public long getSampleVersionId() { return sampleVersionId; }
        public void setSampleVersionId(long sampleVersionId) { this.sampleVersionId = sampleVersionId; }
        public long getSampleId() { return sampleId; }
        public void setSampleId(long sampleId) { this.sampleId = sampleId; }
        public int getVersionNo() { return versionNo; }
        public void setVersionNo(int versionNo) { this.versionNo = versionNo; }
        public String getGuideVersion() { return guideVersion; }
        public void setGuideVersion(String guideVersion) { this.guideVersion = guideVersion; }
        public String getTextSnapshot() { return textSnapshot; }
        public void setTextSnapshot(String textSnapshot) { this.textSnapshot = textSnapshot; }
        public Long getFrozenBy() { return frozenBy; }
        public void setFrozenBy(Long frozenBy) { this.frozenBy = frozenBy; }
        public OffsetDateTime getFrozenAt() { return frozenAt; }
        public void setFrozenAt(OffsetDateTime frozenAt) { this.frozenAt = frozenAt; }
        public int getRefCount() { return refCount; }
        public void setRefCount(int refCount) { this.refCount = refCount; }
    }

    class SampleItemEntity {
        private long itemId;
        private long sampleVersionId;
        private String itemType;
        private int seqNo;
        private Integer charStart;
        private Integer charEnd;
        private String labelL1;
        private String labelL2;
        private String relType;
        private String fromSeq;
        private String toSeq;
        private String explanation;

        public long getItemId() { return itemId; }
        public void setItemId(long itemId) { this.itemId = itemId; }
        public long getSampleVersionId() { return sampleVersionId; }
        public void setSampleVersionId(long sampleVersionId) { this.sampleVersionId = sampleVersionId; }
        public String getItemType() { return itemType; }
        public void setItemType(String itemType) { this.itemType = itemType; }
        public int getSeqNo() { return seqNo; }
        public void setSeqNo(int seqNo) { this.seqNo = seqNo; }
        public Integer getCharStart() { return charStart; }
        public void setCharStart(Integer charStart) { this.charStart = charStart; }
        public Integer getCharEnd() { return charEnd; }
        public void setCharEnd(Integer charEnd) { this.charEnd = charEnd; }
        public String getLabelL1() { return labelL1; }
        public void setLabelL1(String labelL1) { this.labelL1 = labelL1; }
        public String getLabelL2() { return labelL2; }
        public void setLabelL2(String labelL2) { this.labelL2 = labelL2; }
        public String getRelType() { return relType; }
        public void setRelType(String relType) { this.relType = relType; }
        public String getFromSeq() { return fromSeq; }
        public void setFromSeq(String fromSeq) { this.fromSeq = fromSeq; }
        public String getToSeq() { return toSeq; }
        public void setToSeq(String toSeq) { this.toSeq = toSeq; }
        public String getExplanation() { return explanation; }
        public void setExplanation(String explanation) { this.explanation = explanation; }
    }
}
