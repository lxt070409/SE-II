package com.xilitai.adjudication.service;

import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * I 类关系成员键的规范化（字典序）与 JSON 列序列化单测。
 *
 * <p>成员键必须先排序再入库/比较，否则同一组命题因选择顺序不同会被当作两条关系；
 * 坏 JSON 必须显式为 9001 而不是悄悄变成空集合。</p>
 */
@DisplayName("I 类关系成员键规范化和序列化")
class RelationMembersTest {

    @Test
    @DisplayName("canonical 按字典序排序且不修改入参")
    void canonicalSortsWithoutMutatingInput() {
        List<String> input = new ArrayList<>(List.of("fp_10", "fp_2", "fp_1"));

        List<String> result = RelationMembers.canonical(input);

        assertThat(result).containsExactly("fp_1", "fp_10", "fp_2");
        assertThat(input).containsExactly("fp_10", "fp_2", "fp_1");
        assertThat(result).isUnmodifiable();
    }

    @Test
    @DisplayName("canonical 接受 null、空集合和单元素")
    void canonicalHandlesEdgeCases() {
        assertThat(RelationMembers.canonical(null)).isNull();
        assertThat(RelationMembers.canonical(List.of())).isNotNull().isEmpty();
        assertThat(RelationMembers.canonical(List.of("fp_9"))).containsExactly("fp_9");
    }

    @Test
    @DisplayName("toJson 以排序后的键写出 JSON，null 返回 null")
    void toJsonSortsKeys() {
        assertThat(RelationMembers.toJson(List.of("fp_3", "fp_1", "fp_2")))
                .isEqualTo("[\"fp_1\",\"fp_2\",\"fp_3\"]");
        assertThat(RelationMembers.toJson(List.of())).isEqualTo("[]");
        assertThat(RelationMembers.toJson(null)).isNull();
    }

    @Test
    @DisplayName("fromJson 读回后仍为字典序并容错 null 与空白")
    void fromJsonCanonicalizes() {
        assertThat(RelationMembers.fromJson("[\"fp_3\",\"fp_1\"]"))
                .containsExactly("fp_1", "fp_3");
        assertThat(RelationMembers.fromJson("[]")).isNotNull().isEmpty();
        assertThat(RelationMembers.fromJson(null)).isNull();
        assertThat(RelationMembers.fromJson("   ")).isNull();
        assertThat(RelationMembers.fromJson("null")).isNull();
    }

    @Test
    @DisplayName("fromJson 遇到非法 JSON 或非字符串数组抛 9001")
    void fromJsonRejectsMalformedJson() {
        assertThatThrownBy(() -> RelationMembers.fromJson("[oops"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("关系成员键解析失败")
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(9001));

        assertThatThrownBy(() -> RelationMembers.fromJson("{\"a\":1}"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getCode()).isEqualTo(9001));
    }

    @Test
    @DisplayName("toJson 与 fromJson 往返一致")
    void roundTrip() {
        List<String> keys = List.of("fp_21", "fp_4");

        assertThat(RelationMembers.fromJson(RelationMembers.toJson(keys)))
                .isEqualTo(RelationMembers.canonical(keys));
    }
}
