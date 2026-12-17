package com.xilitai.annotation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 首轮命题定稿 → 关系轮 → 最终冻结的全链路（真库、MockMvc）。
 *
 * <p>覆盖：定稿后旧页面的第一轮裁定请求被拒且不改数据；定稿后的阶段与可裁定性；
 * 存在未裁定/区间不完整时首轮定稿被拒；最终冻结写出的关系、快照与后续写接口的 4002。</p>
 */
@EnabledIf("com.xilitai.annotation.AnnotationDatabaseFixture#databaseTestsEnabled")
class AdjudicationFreezeDatabaseTest extends AnnotationDatabaseFixture {

    private static final String PROPS_SIX_GF = """
        {"expectedVersion":1,"propositions":[
        {"id":"p","code":"P1","segmentId":"a","text":"甲。","labelCode":"GF","subLabelCode":null},
        {"id":"q","code":"P2","segmentId":"b","text":"乙。","labelCode":"SF","subLabelCode":null}]}""";

    private static final String TWO_LABELS = """
        {"guideVersion":"g1","labels":[
        {"code":"SF","displayName":"事实","level":1,"category":"PROPOSITION","sortNo":1},
        {"code":"GF","displayName":"规范","level":1,"category":"PROPOSITION","sortNo":2}]}""";

    private JsonNode result(ResultActions action) throws Exception {
        var response = action.andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray()).get("data");
    }

    private ResultActions postAs(long owner, String suffix, Object body) throws Exception {
        return mvc.perform(post(path + "/submissions" + suffix).header("Authorization", token(owner))
                .contentType("application/json").content(json.writeValueAsString(body)));
    }

    private ResultActions submit(long owner, int version, String round) throws Exception {
        return postAs(owner, "", Map.of("expectedVersion", version, "round", round));
    }

    private String reviewerToken() {
        return "Bearer " + jwt.createToken(3, List.of("ADJUDICATOR"), "ADJUDICATOR");
    }

    private ResultActions postReviewer(String suffix, Object body) throws Exception {
        var builder = post(path + suffix).header("Authorization", reviewerToken());
        if (body != null) {
            builder = builder.contentType("application/json").content(json.writeValueAsString(body));
        }
        return mvc.perform(builder);
    }

    private JsonNode comparison() throws Exception {
        return result(mvc.perform(get(path + "/comparison").header("Authorization", reviewerToken())));
    }

    private JsonNode candidatesHttp() throws Exception {
        return result(mvc.perform(get(path + "/segmentation-candidates").header("Authorization", reviewerToken())));
    }

    private ObjectNode publishBody(JsonNode cuts, JsonNode segments) {
        ObjectNode body = json.createObjectNode();
        ObjectNode expected = body.putObject("expectedVersions");
        cuts.get("candidates").forEach(c -> expected.put(Long.toString(c.get("annotatorId").asLong()),
                c.get("version").asInt()));
        body.set("segments", segments);
        return body;
    }

    /** 两位标注员保存切分与命题（6 号用传入的命题），裁定者发布统一切分。返回发布的段版本 ID。 */
    private long prepare(String propsForSix) throws Exception {
        for (long owner : List.of(2L, 6L)) {
            mvc.perform(put(path + "/segments").header("Authorization", token(owner))
                    .contentType("application/json").content(CUTS)).andExpect(status().isOk());
            mvc.perform(put(path + "/propositions").header("Authorization", token(owner))
                    .contentType("application/json").content(owner == 6L ? propsForSix : PROPS))
                    .andExpect(status().isOk());
        }
        JsonNode cuts = candidatesHttp();
        assertThat(cuts.get("candidates")).hasSize(2);
        assertThat(cuts.get("consistency").decimalValue()).isEqualByComparingTo("100.00");
        return result(mvc.perform(post(path + "/segmentation").header("Authorization", reviewerToken())
                .contentType("application/json").content(json.writeValueAsString(
                        publishBody(cuts, cuts.at("/candidates/0/segments"))))))
                .get("segmentVersionId").asLong();
    }

    private static String sha256(String text) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }

    @Test
    void firstRoundFreezeThenFinalFreezeLocksAdjudication() throws Exception {
        prepare(PROPS);
        result(submit(2, 3, "PROPOSITION"));
        result(submit(6, 3, "PROPOSITION"));

        JsonNode before = comparison();
        assertThat(before.get("round").asInt()).isEqualTo(1);
        assertThat(before.get("stage").asText()).isEqualTo("PROPOSITION_ADJUDICATION");
        assertThat(before.get("adjudicable").asBoolean()).isTrue();
        assertThat(before.get("remainingCount").asInt()).isZero();
        assertThat(before.at("/intervalCheck/complete").asBoolean()).isTrue();
        assertThat(before.at("/intervalCheck/segmentCount").asInt()).isEqualTo(2);
        assertThat(before.at("/intervalCheck/propositionCount").asInt()).isEqualTo(2);

        // 两位标注员完全一致，仍是显式确认才定稿
        JsonNode frozen = result(postReviewer("/proposition-freeze", null));
        long version = frozen.get("propSetVersionId").asLong();
        assertThat(frozen.get("propositionCount").asInt()).isEqualTo(2);
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM res_prop_set_version
                WHERE prop_set_version_id=? AND doc_id=? AND round=1 AND is_final=1
                """, Integer.class, version, doc)).isEqualTo(1);
        var rows = db.queryForList("""
                SELECT seq_no, char_start, char_end, label_l1, label_l2, segment_id
                FROM res_proposition WHERE prop_set_version_id=? ORDER BY seq_no
                """, version);
        assertThat(rows).hasSize(2);
        assertThat(((Number) rows.get(0).get("seq_no")).intValue()).isEqualTo(1);
        assertThat(((Number) rows.get(0).get("char_start")).intValue()).isEqualTo(1);
        assertThat(((Number) rows.get(0).get("char_end")).intValue()).isEqualTo(3);
        assertThat(rows.get(0).get("label_l1")).isEqualTo("SF");
        assertThat(rows.get(0).get("label_l2")).isNull();
        assertThat(rows.get(0).get("segment_id")).isNotNull();
        assertThat(((Number) rows.get(1).get("seq_no")).intValue()).isEqualTo(2);
        assertThat(((Number) rows.get(1).get("char_start")).intValue()).isEqualTo(3);
        assertThat(((Number) rows.get(1).get("char_end")).intValue()).isEqualTo(5);

        // 重复点击定稿：409 / 4002
        postReviewer("/proposition-freeze", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));

        JsonNode awaiting = comparison();
        assertThat(awaiting.get("round").asInt()).isEqualTo(1);
        assertThat(awaiting.get("stage").asText()).isEqualTo("AWAITING_RELATION_SUBMISSION");
        assertThat(awaiting.get("adjudicable").asBoolean()).isFalse();
        assertThat(awaiting.get("remainingCount").asInt()).isZero();
        assertThat(awaiting.get("intervalCheck").isNull()).isTrue();

        // 旧页面的第一轮裁定请求：409 / 4002，且不改任何裁定数据
        postReviewer("/adjudications", Map.of("itemType", "PROPOSITION", "expectedRound", 1,
                "decisions", List.of(Map.of("itemKey", "P1", "decision", "EXCLUDE", "comment", "修改旧裁定"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM res_adjudication WHERE doc_id=?", Integer.class, doc))
                .isZero();

        // 关系轮：B 的关系草稿已用 fp_ 命题引用，版本已从 4 升到 5
        JsonNode wb = result(read(workbench, 2));
        int draftVersion = wb.get("version").asInt();
        JsonNode props = wb.get("propositions");
        assertThat(props).hasSize(2);
        assertThat(props.get(0).get("id").asText()).startsWith("fp_");
        String from = props.get(0).get("id").asText();
        String to = props.get(1).get("id").asText();

        for (long owner : List.of(2L, 6L)) {
            JsonNode put = result(mvc.perform(put(path + "/relations").header("Authorization", token(owner))
                    .contentType("application/json").content(json.writeValueAsString(Map.of(
                            "expectedVersion", draftVersion,
                            "relations", List.of(Map.of("id", "r", "code", "R1", "type", "S",
                                    "fromRef", Map.of("kind", "PROPOSITION", "id", from),
                                    "toRef", Map.of("kind", "PROPOSITION", "id", to))))))));
            result(submit(owner, put.get("version").asInt(), "RELATION"));
        }

        JsonNode relationRound = comparison();
        assertThat(relationRound.get("round").asInt()).isEqualTo(2);
        assertThat(relationRound.get("stage").asText()).isEqualTo("RELATION_ADJUDICATION");
        assertThat(relationRound.get("adjudicable").asBoolean()).isTrue();
        assertThat(relationRound.get("remainingCount").asInt()).isZero();
        assertThat(relationRound.get("intervalCheck").isNull()).isTrue();

        JsonNode freeze = result(postReviewer("/freeze", Map.of("comment", "双人标注完成")));
        assertThat(freeze.get("docId").asLong()).isEqualTo(doc);
        assertThat(freeze.get("round").asInt()).isEqualTo(2);
        assertThat(freeze.get("propositionCount").asInt()).isEqualTo(2);
        assertThat(freeze.get("relationCount").asInt()).isEqualTo(1);
        assertThat(freeze.get("snapshotHash").asText()).hasSize(64);
        assertThat(freeze.get("taskStatus").asText()).isEqualTo("ACTIVE");

        Long round2 = db.queryForObject("""
                SELECT prop_set_version_id FROM res_prop_set_version
                WHERE doc_id=? AND round=2 AND is_final=1""", Long.class, doc);
        assertThat(round2).isNotNull();
        var snapshot = db.queryForMap("""
                SELECT prop_version_ref, payload_hash, payload, guide_version, frozen_by
                FROM res_freeze_snapshot WHERE doc_id=?""", doc);
        assertThat(snapshot.get("prop_version_ref")).isEqualTo("1:" + version + ",2:" + round2);
        assertThat(snapshot.get("payload_hash")).isEqualTo(sha256((String) snapshot.get("payload")));
        assertThat(snapshot.get("guide_version")).isEqualTo("g1");
        assertThat(((Number) snapshot.get("frozen_by")).longValue()).isEqualTo(3L);

        var relation = db.queryForMap("""
                SELECT rel_type, from_ref, to_ref, formal_expr,
                       is_nested + 0 AS nested_num, direction_locked + 0 AS locked_num
                FROM res_relation WHERE prop_set_version_id=?""", round2);
        assertThat(relation.get("rel_type")).isEqualTo("S");
        assertThat(relation.get("from_ref")).isEqualTo("1");
        assertThat(relation.get("to_ref")).isEqualTo("2");
        assertThat(relation.get("formal_expr")).isEqualTo("S(1,2)");
        assertThat(((Number) relation.get("nested_num")).intValue()).isZero();
        assertThat(((Number) relation.get("locked_num")).intValue()).isEqualTo(1);

        JsonNode stage = comparison();
        assertThat(stage.get("stage").asText()).isEqualTo("FROZEN");
        assertThat(stage.get("adjudicable").asBoolean()).isFalse();
        assertThat(stage.get("intervalCheck").isNull()).isTrue();

        postReviewer("/adjudications", Map.of("itemType", "RELATION", "expectedRound", 2,
                "decisions", List.of(Map.of("itemKey", "R1", "decision", "EXCLUDE", "comment", "冻结后改写"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        postReviewer("/freeze", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        postReviewer("/proposition-freeze", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
    }

    @Test
    void conflictMustBeAdjudicatedBeforePropositionFreezeAndStaysLocked() throws Exception {
        db.update("UPDATE res_task SET label_snapshot=? WHERE task_id=?", TWO_LABELS, task);
        prepare(PROPS_SIX_GF);
        result(submit(2, 3, "PROPOSITION"));
        result(submit(6, 3, "PROPOSITION"));

        JsonNode cmp = comparison();
        assertThat(cmp.get("stage").asText()).isEqualTo("PROPOSITION_ADJUDICATION");
        assertThat(cmp.get("adjudicable").asBoolean()).isTrue();
        int conflicts = cmp.at("/summary/conflictItems").asInt();
        assertThat(conflicts).isEqualTo(2);
        assertThat(cmp.get("remainingCount").asInt()).isEqualTo(conflicts);
        assertThat(cmp.at("/intervalCheck/complete").asBoolean()).isFalse();

        postReviewer("/proposition-freeze", null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM res_prop_set_version WHERE doc_id=?",
                Integer.class, doc)).isZero();

        String sfKey = null;
        for (JsonNode item : cmp.get("items")) {
            if (!item.get("conflict").asBoolean()) {
                continue;
            }
            Map<String, Object> decision = new LinkedHashMap<>();
            decision.put("itemKey", item.get("itemKey").asText());
            long sfVersion = 0;
            for (JsonNode form : item.get("forms")) {
                if (form.get("present").asBoolean() && "SF".equals(form.get("labelCode").asText())) {
                    sfVersion = form.get("versionId").asLong();
                }
            }
            if (sfVersion > 0) {
                sfKey = item.get("itemKey").asText();
                decision.put("decision", "SELECT_VERSION");
                decision.put("sourceVersionId", sfVersion);
            } else {
                decision.put("decision", "EXCLUDE");
                decision.put("comment", "与同一区间的 SF 命题重复");
            }
            result(postReviewer("/adjudications", Map.of("itemType", "PROPOSITION", "expectedRound", 1,
                    "decisions", List.of(decision))));
        }
        assertThat(sfKey).isNotNull();

        JsonNode afterDecisions = comparison();
        assertThat(afterDecisions.get("remainingCount").asInt()).isZero();
        assertThat(afterDecisions.at("/intervalCheck/complete").asBoolean()).isTrue();

        JsonNode frozen = result(postReviewer("/proposition-freeze", null));
        long version = frozen.get("propSetVersionId").asLong();
        assertThat(frozen.get("propositionCount").asInt()).isEqualTo(2);

        // 首轮已定稿：旧页面再改第一轮结论（即使 expectedRound 仍是 1）→ 409 / 4002，原裁定不变
        postReviewer("/adjudications", Map.of("itemType", "PROPOSITION", "expectedRound", 1,
                "decisions", List.of(Map.of("itemKey", sfKey, "decision", "EXCLUDE", "comment", "旧页面改结论"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        assertThat(db.queryForObject("""
                SELECT decision FROM res_adjudication
                WHERE doc_id=? AND round=1 AND item_type='PROPOSITION' AND item_key=?""",
                String.class, doc, sfKey)).isEqualTo("SELECT_VERSION");
    }
}
