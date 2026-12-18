package com.xilitai.adjudication.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** I 类关系成员键的规范化（字典序）与 JSON 列序列化。 */
final class RelationMembers {

    private static final ObjectMapper JSON = new ObjectMapper();

    private RelationMembers() {
    }

    static List<String> canonical(List<String> keys) {
        if (keys == null) {
            return null;
        }
        List<String> sorted = new ArrayList<>(keys);
        sorted.sort(Comparator.naturalOrder());
        return List.copyOf(sorted);
    }

    static String toJson(List<String> keys) {
        if (keys == null) {
            return null;
        }
        try {
            return JSON.writeValueAsString(canonical(keys));
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "关系成员键序列化失败");
        }
    }

    static List<String> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            List<String> keys = JSON.readValue(json, new TypeReference<List<String>>() { });
            return keys == null ? null : canonical(keys);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "关系成员键解析失败");
        }
    }
}
