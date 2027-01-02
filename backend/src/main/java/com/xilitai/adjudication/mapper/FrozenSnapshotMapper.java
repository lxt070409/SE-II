package com.xilitai.adjudication.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

/** 科研侧只读查询：供教学域派生标准答案时读取冻结快照与原文。 */
@Mapper
public interface FrozenSnapshotMapper {

    FrozenSource findFrozenSource(@Param("docId") long docId);

    /** 列出全部已冻结文书（供教学域「定稿复制」选择来源文书）。 */
    List<FrozenDocumentRow> listFrozenDocuments();

    /** 按文书 ID 查单条已冻结文书摘要。 */
    FrozenDocumentRow findFrozenDocument(@Param("docId") long docId);

    /** 查询已冻结文书的快照元数据摘要（供比对结果还原冻结面板）。 */
    FreezeSummaryRow findFreezeSummary(@Param("docId") long docId);

    record FrozenSource(long docId, String textSnapshot, Long freezeId, String guideVersion, String payload) {
    }

    /** 冻结快照元数据行（命题/关系数由 payload JSON 长度推导）。 */
    record FreezeSummaryRow(long freezeId, String snapshotHash, int propositionCount,
                            int relationCount, LocalDateTime frozenAt, String taskStatus) {
    }

    /** 一条可派生标准答案的已冻结文书摘要。 */
    record FrozenDocumentRow(long docId, String caseNo, String cause, String court,
                             String guideVersion, OffsetDateTime frozenAt) {
    }
}
