package com.xilitai.teach;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 已冻结科研文书视图对象（D 域，UC-19 定稿复制的来源选择）。
 *
 * <p>只读：供教师选择来源文书、预览命题与关系，以逐条填写解释说明。</p>
 */
public final class FrozenDocumentVO {

    private FrozenDocumentVO() {
    }

    /** 已冻结文书摘要（列表用）。 */
    public record Summary(
            long docId,
            String caseNo,
            String cause,
            String court,
            String guideVersion,
            OffsetDateTime frozenAt) {
    }

    /** 已冻结文书详情（预览命题与关系，供教师填解释说明）。 */
    public record Detail(
            long docId,
            String caseNo,
            String cause,
            String court,
            String guideVersion,
            String textSnapshot,
            List<ItemVO> propositions,
            List<ItemVO> relations) {
    }

    /** 命题或关系条目。 */
    public record ItemVO(
            int seqNo,
            Integer charStart,
            Integer charEnd,
            String text,
            String labelCode,
            String relType,
            String fromRef,
            String toRef,
            String formalExpr) {
    }
}
