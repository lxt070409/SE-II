package com.xilitai.adjudication.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.adjudication.mapper.FrozenSnapshotMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 教学域派生标准答案时的只读查询：校验并解析冻结快照与原文（UC-19）。 */
@Service
public class FrozenSnapshotQueryService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final FrozenSnapshotMapper frozenSnapshotMapper;

    public FrozenSnapshotQueryService(FrozenSnapshotMapper frozenSnapshotMapper) {
        this.frozenSnapshotMapper = frozenSnapshotMapper;
    }

    /** 列出全部已冻结文书摘要（供教学域「定稿复制」选择来源文书）。 */
    public List<FrozenDocumentSummary> listDocuments() {
        return frozenSnapshotMapper.listFrozenDocuments().stream()
                .map(r -> new FrozenDocumentSummary(r.docId(), r.caseNo(), r.cause(), r.court(),
                        r.guideVersion(), r.frozenAt()))
                .toList();
    }

    public FrozenSampleContent load(long docId) {
        FrozenSnapshotMapper.FrozenSource source = frozenSnapshotMapper.findFrozenSource(docId);
        if (source == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND, "来源文书不存在");
        }
        if (source.freezeId() == null || source.payload() == null || source.payload().isBlank()) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "来源文书尚未定稿冻结，无法派生标准答案");
        }
        if (source.textSnapshot() == null || source.textSnapshot().isBlank()) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "来源文书原文为空，无法派生标准答案");
        }
        String guideVersion = source.guideVersion();
        if (guideVersion == null || guideVersion.isBlank()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照缺少指南版本");
        }
        JsonNode root;
        try {
            root = JSON.readTree(source.payload());
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照无法解析");
        }
        if (root == null || !root.isObject()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照格式错误");
        }
        JsonNode docIdNode = root.get("docId");
        if (docIdNode != null && !docIdNode.isNull() && docIdNode.asLong(-1) != docId) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照与来源文书不一致");
        }
        String payloadGuide = text(root, "guideVersion");
        if (payloadGuide != null && !payloadGuide.equals(guideVersion)) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照指南版本与记录不一致");
        }
        JsonNode propsNode = root.get("propositions");
        JsonNode relsNode = root.get("relations");
        if (propsNode == null || !propsNode.isArray() || relsNode == null || !relsNode.isArray()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照缺少命题集或关系集");
        }
        List<FrozenProposition> propositions = new ArrayList<>();
        for (JsonNode node : propsNode) {
            String labelCode = text(node, "labelCode");
            if (labelCode == null) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照命题缺少标签");
            }
            propositions.add(new FrozenProposition(
                    requiredInt(node, "seqNo"), nullableInt(node, "charStart"), nullableInt(node, "charEnd"),
                    text(node, "text"), labelCode));
        }
        List<FrozenRelation> relations = new ArrayList<>();
        for (JsonNode node : relsNode) {
            String relType = text(node, "relType");
            String fromRef = text(node, "fromRef");
            String toRef = text(node, "toRef");
            String formalExpr = text(node, "formalExpr");
            if (relType == null || fromRef == null || toRef == null || formalExpr == null) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照关系条目格式错误");
            }
            relations.add(new FrozenRelation(requiredInt(node, "seqNo"), relType, fromRef, toRef, formalExpr));
        }
        return new FrozenSampleContent(docId, source.textSnapshot(), guideVersion,
                List.copyOf(propositions), List.copyOf(relations));
    }

    /** 查单条已冻结文书摘要（含元信息）。 */
    public FrozenDocumentSummary findSummary(long docId) {
        FrozenSnapshotMapper.FrozenDocumentRow row = frozenSnapshotMapper.findFrozenDocument(docId);
        if (row == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND, "已冻结文书不存在");
        }
        return new FrozenDocumentSummary(row.docId(), row.caseNo(), row.cause(), row.court(),
                row.guideVersion(), row.frozenAt());
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.canConvertToInt()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照缺少字段：" + field);
        }
        return value.asInt();
    }

    private static Integer nullableInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.canConvertToInt()) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "冻结快照字段格式错误：" + field);
        }
        return value.asInt();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text;
    }

    public record FrozenProposition(int seqNo, Integer charStart, Integer charEnd, String text, String labelCode) {
    }

    public record FrozenRelation(int seqNo, String relType, String fromRef, String toRef, String formalExpr) {
    }

    public record FrozenSampleContent(long docId, String textSnapshot, String guideVersion,
                                       List<FrozenProposition> propositions, List<FrozenRelation> relations) {
    }

    /** 一条已冻结文书摘要。 */
    public record FrozenDocumentSummary(long docId, String caseNo, String cause, String court,
                                        String guideVersion, OffsetDateTime frozenAt) {
    }
}
