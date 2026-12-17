package com.xilitai.annotation.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.annotation.dto.AnnotationRequests.*;
import com.xilitai.annotation.dto.AnnotationResponses.Label;
import com.xilitai.annotation.mapper.AnnotationWorkspaceMapper.RelationRow;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Component;

import java.util.List;

/** 在数据库 JSON 列和契约对象之间转换，区分空数组与 SQL NULL。 */
@Component
final class AnnotationData {
    private final ObjectMapper json;

    AnnotationData(ObjectMapper json) {
        this.json = json;
    }

    record Snapshot(List<String> codes, List<Label> labels) {}

    String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "标注数据序列化失败");
        }
    }

    <T> T decode(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "标注快照格式异常");
        }
    }

    RelationRow toRow(Relation item) {
        Ref from = item.fromRef(), to = item.toRef();
        return new RelationRow(item.id(), item.code(), item.type(),
                from == null ? null : from.kind(), from == null ? null : from.id(),
                to == null ? null : to.kind(), to == null ? null : to.id(),
                item.memberRefs() == null ? null : encode(item.memberRefs()));
    }

    Relation fromRow(RelationRow row) {
        return new Relation(row.id(), row.code(), row.type(),
                row.fromKind() == null ? null : new Ref(row.fromKind(), row.fromId()),
                row.toKind() == null ? null : new Ref(row.toKind(), row.toId()),
                row.membersJson() == null ? null : List.of(decode(row.membersJson(), Ref[].class)));
    }
}
