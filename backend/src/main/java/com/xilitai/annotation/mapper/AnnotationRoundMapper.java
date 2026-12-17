package com.xilitai.annotation.mapper;

import com.xilitai.annotation.dto.AnnotationRequests.Segment;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.util.List;

@Mapper
public interface AnnotationRoundMapper {
    record Frozen(long propId, Long segmentId, int seqNo, int charStart, int charEnd, String label, String subLabel) {}
    record PublishedRef(long docId, long segmentVersionId) {}

    int insertPublication(long docId, String guide, long actor, BigDecimal consistency);
    long findByPublishedDoc(long docId);
    void insertSegments(long publishedId, long actor, List<Segment> segments);
    int updateAlignment(long id, int version, String segments, long publishedId, long actor);
    List<Frozen> findByFrozenVersion(long versionId, String guide);
    List<PublishedRef> findPublishedByDocIds(@Param("docIds") List<Long> docIds);
    int updateAdjudicated(long draftId);
    int updateRelationRound(long id, int version, String segments, long actor);
}
