package com.xilitai.annotation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xilitai.annotation.service.AnnotationRoundService;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIf("com.xilitai.annotation.AnnotationDatabaseFixture#databaseTestsEnabled")
class AnnotationSubmissionDatabaseTest extends AnnotationDatabaseFixture {
    private final AuthUserContext reviewer = new AuthUserContext(3, List.of("ADJUDICATOR"), "ADJUDICATOR");
    @Autowired AnnotationRoundService rounds;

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

    private ResultActions withdraw(long owner, int version, long id) throws Exception {
        return postAs(owner, "/withdraw", Map.of("expectedVersion", version, "submissionId", id));
    }

    private JsonNode queue(long actor, String cause, int page) throws Exception {
        return result(mvc.perform(get("/adjudication/queue").param("taskId", Long.toString(task))
                .param("cause", cause).param("page", Integer.toString(page)).param("size", "1")
                .header("Authorization", "Bearer " + jwt.createToken(actor, List.of("ADJUDICATOR"), "ADJUDICATOR"))));
    }

    private String reviewerToken() {
        return "Bearer " + jwt.createToken(3, List.of("ADJUDICATOR"), "ADJUDICATOR");
    }

    private JsonNode reviewHttp() throws Exception {
        return result(mvc.perform(get("/documents/review").param("taskId", Long.toString(task))
                .header("Authorization", reviewerToken())));
    }

    private JsonNode candidatesHttp() throws Exception {
        return result(mvc.perform(get(path + "/segmentation-candidates").header("Authorization", reviewerToken())));
    }

    private ResultActions publishHttp(ObjectNode body) throws Exception {
        return mvc.perform(post(path + "/segmentation").header("Authorization", reviewerToken())
                .contentType("application/json").content(json.writeValueAsString(body)));
    }

    private ObjectNode publishBody(JsonNode cuts, JsonNode segments, Long overrideVersion) {
        ObjectNode body = json.createObjectNode();
        ObjectNode expected = body.putObject("expectedVersions");
        cuts.get("candidates").forEach(c -> expected.put(Long.toString(c.get("annotatorId").asLong()),
                c.get("annotatorId").asLong() == 2L && overrideVersion != null ? overrideVersion
                        : c.get("version").asInt()));
        body.set("segments", segments);
        return body;
    }

    private void saveBothDrafts(String propositions) throws Exception {
        for (long owner : List.of(2L, 6L)) {
            mvc.perform(put(path + "/segments").header("Authorization", token(owner))
                    .contentType("application/json").content(CUTS)).andExpect(status().isOk());
            mvc.perform(put(path + "/propositions").header("Authorization", token(owner))
                    .contentType("application/json").content(propositions)).andExpect(status().isOk());
        }
    }

    private long prepare() throws Exception {
        saveBothDrafts(PROPS);
        JsonNode review = reviewHttp();
        assertThat(review.get("items")).hasSize(1);
        assertThat(review.at("/items/0/docId").asLong()).isEqualTo(doc);
        assertThat(review.at("/items/0/annotatorCount").asInt()).isEqualTo(2);
        assertThat(review.at("/items/0/segmentVersionId").isNull()).isTrue();
        JsonNode cuts = candidatesHttp();
        assertThat(cuts.get("candidates")).hasSize(2);
        assertThat(cuts.get("consistency").decimalValue()).isEqualByComparingTo("100.00");
        long published = result(publishHttp(publishBody(cuts, cuts.at("/candidates/0/segments"), null)))
                .get("segmentVersionId").asLong();
        assertThat(reviewHttp().at("/items/0/segmentVersionId").asLong()).isEqualTo(published);
        for (long owner : List.of(2L, 6L)) {
            read(workbench, owner).andExpect(jsonPath("$.data.version").value(3))
                    .andExpect(jsonPath("$.data.uniformTextVersion").value(Long.toString(published)))
                    .andExpect(jsonPath("$.data.propositions[0].labelCode").value("SF"));
        }
        return published;
    }

    @Test
    void publishRequiresResponsibleAdjudicator() {
        var stranger = new AuthUserContext(42, List.of("ADJUDICATOR"), "ADJUDICATOR");
        assertThatThrownBy(() -> rounds.candidates(stranger, doc)).isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(1002);
    }

    @Test
    void incompleteDraftIsSavedButNotSubmittable() throws Exception {
        save("segments", CUTS.replace("\"charEnd\":3", "\"charEnd\":2")).andExpect(status().isOk());
        submit(2, 1, "PROPOSITION").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(3004))
                .andExpect(jsonPath("$.data.issues[0].kind").value("DOCUMENT"))
                .andExpect(jsonPath("$.data.issues[1].kind").value("SEGMENT"))
                .andExpect(jsonPath("$.data.issues[2].id").value("a"));
        assertThat(viewCount()).isZero();
        read(workbench, 2).andExpect(jsonPath("$.data.version").value(1));
    }

    @Test
    void onlyAssignedReviewerSeesActiveSubmissionsAndHistoryIsImmutable() throws Exception {
        prepare();
        JsonNode saved = result(submit(2, 3, "PROPOSITION"));
        long id = saved.at("/submission/submissionId").asLong();
        assertThat(saved.at("/submission/version").asInt()).isEqualTo(3);
        assertThat(saved.get("version").asInt()).isEqualTo(4);
        assertThat(saved.at("/submission/status").asText()).isEqualTo("SUBMITTED");
        assertThat(saved.at("/submission/submittedAt").asText()).endsWith("+08:00");
        read(workbench, 2).andExpect(jsonPath("$.data.activeSubmissionId").value(id))
                .andExpect(jsonPath("$.data.readOnly").value(true));
        read(workbench, 6).andExpect(jsonPath("$.data.activeSubmissionId").isEmpty());
        read("/adjudication/queue", 2).andExpect(status().isForbidden());
        assertThat(queue(42, "", 1).get("total").asInt()).isZero();
        assertThat(queue(3, "其他", 1).get("total").asInt()).isZero();
        assertThat(queue(3, "合同", 2).get("items")).isEmpty();
        var first = queue(3, "合同", 1);
        assertThat(first.at("/items/0/submittedCount").asInt()).isEqualTo(1);
        assertThat(first.at("/items/0/assignedCount").asInt()).isEqualTo(2);
        var original = snapshot(id);
        assertThat(original.at("/propositions/1/text").asText()).isEqualTo("乙。");
        var withdrawn = result(withdraw(2, 4, id));
        assertThat(withdrawn.at("/submission/status").asText()).isEqualTo("WITHDRAWN");
        assertThat(withdrawn.at("/submission/version").asInt()).isEqualTo(3);
        assertThat(withdrawn.get("version").asInt()).isEqualTo(5);
        assertThat(queue(3, "", 1).get("total").asInt()).isZero();
        assertThat(viewCount()).isZero();
        read(workbench, 2).andExpect(jsonPath("$.data.readOnly").value(false))
                .andExpect(jsonPath("$.data.activeSubmissionId").isEmpty());
        long next = result(submit(2, 5, "PROPOSITION")).at("/submission/submissionId").asLong();
        assertThat(next).isNotEqualTo(id);
        assertThat(snapshot(id)).isEqualTo(original);
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM res_audit_log WHERE target_type='ANNOTATION_SUBMISSION'
                AND target_id=? AND actor_id=2""", Integer.class, Long.toString(id))).isEqualTo(2);
        withdraw(2, 6, id).andExpect(status().isNotFound());
    }

    @Test
    void staleSubmitAndForeignWithdrawalDoNotChangeAnySnapshot() throws Exception {
        prepare();
        long id = result(submit(2, 3, "PROPOSITION")).at("/submission/submissionId").asLong();
        submit(2, 3, "PROPOSITION").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3001))
                .andExpect(jsonPath("$.data.currentVersion").value(4));
        withdraw(6, 3, id).andExpect(status().isNotFound());
        assertThat(viewCount()).isOne();
    }

    @Test
    void decisionClosesWithdrawalWindowEvenBeforeStatusRefresh() throws Exception {
        prepare();
        long id = result(submit(2, 3, "PROPOSITION")).at("/submission/submissionId").asLong();
        db.update("""
                INSERT INTO res_adjudication(doc_id,round,item_type,item_key,decision,decided_by)
                VALUES (?,1,'PROPOSITION','P1','EXCLUDE',3)""", doc);
        sql.clearCache();
        read(workbench, 2).andExpect(jsonPath("$.data.activeSubmissionId").isEmpty());
        withdraw(2, 4, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        assertThat(viewCount()).isOne();
    }

    @Test
    void finalDocumentCannotBeWritten() throws Exception {
        prepare();
        db.update("""
                INSERT INTO res_freeze_snapshot(doc_id,prop_version_ref,payload_hash,guide_version,frozen_by)
                VALUES (?,'1:v1,2:v2',REPEAT('a',64),'g1',3)""", doc);
        sql.clearCache();
        read(workbench, 2).andExpect(jsonPath("$.data.readOnly").value(true));
        submit(2, 3, "PROPOSITION").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        save("segments", CUTS).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
    }

    @Test
    void publicationKeepsOnlyUnchangedRangesEvenWhenBothTextsAreIdentical() throws Exception {
        db.update("UPDATE res_document SET text_snapshot=? WHERE doc_id=?", "序甲。甲。", doc);
        saveBothDrafts(PROPS.replace("乙。", "甲。"));
        var cuts = candidatesHttp();
        var split = json.readTree("""
                [{"id":"left","charStart":1,"charEnd":2},
                 {"id":"middle","charStart":2,"charEnd":3},
                 {"id":"right","charStart":3,"charEnd":5}]
                """);
        var body = publishBody(cuts, split, null);
        result(publishHttp(body));
        for (long owner : List.of(2L, 6L)) {
            var after = result(read(workbench, owner));
            assertThat(after.path("version").asInt()).isEqualTo(3);
            assertThat(after.path("propositions")).hasSize(1);
            assertThat(after.at("/propositions/0/id").asText()).isEqualTo("q");
            String right = after.at("/segments/2/id").asText();
            assertThat(right).startsWith("u_");
            assertThat(after.at("/propositions/0/segmentId").asText()).isEqualTo(right);
        }
        publishHttp(body).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM res_segment_version WHERE doc_id=?", Integer.class, doc))
                .isOne();
    }

    @Test
    void httpPropositionFreezeRebindsBothDraftsAndRejectsStaleWithdrawal() throws Exception {
        long publication = prepare();
        long firstId = result(submit(2, 3, "PROPOSITION")).at("/submission/submissionId").asLong();
        result(submit(6, 3, "PROPOSITION"));
        var before = snapshot(firstId);
        var frozen = result(mvc.perform(post(path + "/proposition-freeze").header("Authorization", reviewerToken())));
        long version = frozen.get("propSetVersionId").asLong();
        var ids = db.queryForList("""
                SELECT prop_id FROM res_proposition WHERE prop_set_version_id=? ORDER BY seq_no
                """, Long.class, version);
        assertThat(ids).hasSize(2);
        for (long owner : List.of(2L, 6L)) {
            var after = result(read(workbench, owner));
            assertThat(after.path("round").asText()).isEqualTo("RELATION");
            assertThat(after.path("uniformTextVersion").asText()).isEqualTo(Long.toString(publication));
            assertThat(after.path("version").asInt()).isEqualTo(5);
            assertThat(after.get("relationsEditable").asBoolean()).isTrue();
            assertThat(after.get("activeSubmissionId").isNull()).isTrue();
            assertThat(after.get("relations")).isEmpty();
            assertThat(after.get("propositions")).hasSize(ids.size());
            for (int i = 0; i < ids.size(); i++) {
                var prop = after.path("propositions").get(i);
                assertThat(prop.path("id").asText()).isEqualTo("fp_" + ids.get(i));
                assertThat(prop.path("code").asText()).isEqualTo("P" + (i + 1));
                assertThat(prop.path("segmentId")).isEqualTo(after.path("segments").get(i).get("id"));
            }
        }
        assertThat(db.queryForList("""
                SELECT status FROM v_annotation_submission WHERE doc_id=? AND round_type='PROPOSITION'
                """, String.class, doc)).containsExactly("ADJUDICATED", "ADJUDICATED");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM res_audit_log WHERE action='ANNOTATION_OPEN_RELATION'
                AND target_type='PROP_SET_VERSION' AND target_id=? AND actor_id=3
                """, Integer.class, Long.toString(version))).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM res_freeze_snapshot WHERE doc_id=?", Integer.class, doc))
                .isZero();
        assertThat(queue(3, "", 1).get("total").asInt()).isZero();
        withdraw(2, 4, firstId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3001))
                .andExpect(jsonPath("$.data.currentVersion").value(5));
        withdraw(2, 5, firstId).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(9003));
        assertThat(snapshot(firstId)).isEqualTo(before);
        read(workbench, 2).andExpect(jsonPath("$.data.version").value(5));
    }

    @Test
    void twoOwnersSubmitBothRoundsUsingFrozenIdentifiers() throws Exception {
        long published = prepare();
        result(submit(2, 3, "PROPOSITION"));
        result(submit(6, 3, "PROPOSITION"));
        assertThat(queue(3, "", 1).at("/items/0/submittedCount").asInt()).isEqualTo(2);

        // 模拟 C 提供的第一轮定稿结果，不直接修改 B 的轮次或提交表。
        db.update("INSERT INTO res_prop_set_version(doc_id,round,guide_version,is_final) VALUES (?,1,'g1',1)", doc);
        long version = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        db.update("""
                INSERT INTO res_proposition(prop_set_version_id,segment_id,seq_no,char_start,char_end,label_l1)
                SELECT ?,segment_id,seq_no,char_start,char_end,'SF' FROM res_segment WHERE segment_version_id=?""",
                version, published);
        sql.clearCache();
        rounds.openRelations(reviewer, doc, version);
        assertThat(queue(3, "", 1).get("total").asInt()).isZero();
        JsonNode props = result(read(workbench, 2)).get("propositions");
        assertThat(props).isEqualTo(result(read(workbench, 6)).get("propositions"));
        assertThat(props.get(0).get("id").asText()).startsWith("fp_");
        for (long owner : List.of(2L, 6L)) {
            var body = Map.of("expectedVersion", 5, "relations", List.of(Map.of("id","r","code","R1","type","S",
                    "fromRef", Map.of("kind","PROPOSITION","id",props.get(0).get("id").asText()),
                    "toRef", Map.of("kind","PROPOSITION","id",props.get(1).get("id").asText()))));
            mvc.perform(put(path + "/relations").header("Authorization", token(owner))
                            .contentType("application/json").content(json.writeValueAsString(body)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(6));
            result(submit(owner, 6, "RELATION"));
        }
        assertThat(viewCount()).isEqualTo(4);
        var second = queue(3, "", 1);
        assertThat(second.get("total").asInt()).isOne();
        assertThat(second.at("/items/0/round").asText()).isEqualTo("RELATION");
        assertThat(second.at("/items/0/submittedCount").asInt()).isEqualTo(2);
    }

    @Test
    void usesActiveRoleRatherThanTheRoleUnion() throws Exception {
        String other = jwt.createToken(2, List.of("STUDENT", "ANNOTATOR"), "STUDENT");
        mvc.perform(get(workbench).header("Authorization", "Bearer " + other))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    void publicationRejectsStaleCandidates() throws Exception {
        for (long owner : List.of(2L, 6L)) {
            mvc.perform(put(path + "/segments").header("Authorization", token(owner))
                    .contentType("application/json").content(CUTS)).andExpect(status().isOk());
        }
        JsonNode cuts = candidatesHttp();
        publishHttp(publishBody(cuts, cuts.at("/candidates/0/segments"), 0L))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(4002));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM res_segment_version WHERE doc_id=?", Integer.class, doc))
                .isZero();
    }

    @Test
    void segmentationEndpointsRequireResponsibleAdjudicator() throws Exception {
        read(path + "/segmentation-candidates", 2).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1002));
        mvc.perform(post(path + "/segmentation").header("Authorization", token(2))
                        .contentType("application/json").content("{\"expectedVersions\":{\"2\":0},\"segments\":[{\"id\":\"a\",\"charStart\":1,\"charEnd\":5}]}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    void publicationLocksSegmentation() throws Exception {
        prepare();
        save("segments", CUTS.replace("Version\":0", "Version\":3"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(2002));
    }

    @Test
    void incompleteGmIsAllowedInDraftAndLocatedOnSubmit() throws Exception {
        db.update("""
                UPDATE res_task SET label_snapshot=JSON_ARRAY_APPEND(label_snapshot,'$.labels',
                JSON_OBJECT('code','GM','level',1,'category','PROPOSITION','displayName','一般规范','sortNo',2))
                WHERE task_id=?""", task);
        prepare();
        var props = result(read(workbench, 2)).withArray("propositions");
        ((com.fasterxml.jackson.databind.node.ObjectNode) props.get(0)).put("labelCode", "GM");
        save("propositions", json.writeValueAsString(Map.of("expectedVersion", 3, "propositions", props)))
                .andExpect(status().isOk());
        submit(2, 4, "PROPOSITION").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(3004))
                .andExpect(jsonPath("$.data.issues[0].kind").value("PROPOSITION"))
                .andExpect(jsonPath("$.data.issues[0].id").value("p"));
        assertThat(viewCount()).isZero();
    }

    @Test
    void submittedTextMustMatchTheOriginalUtf16Slice() throws Exception {
        prepare();
        var props = result(read(workbench, 2)).withArray("propositions");
        ((com.fasterxml.jackson.databind.node.ObjectNode) props.get(1)).put("text", "被改过的文字");
        save("propositions", json.writeValueAsString(Map.of("expectedVersion", 3, "propositions", props)))
                .andExpect(status().isOk());
        submit(2, 4, "PROPOSITION").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(3004))
                .andExpect(jsonPath("$.data.issues[0].id").value("q"));
    }

    @Test
    void queueExcludesRevokedOwnersAndSupportsLiteralCaseNumberFilter() throws Exception {
        prepare();
        result(submit(2, 3, "PROPOSITION"));
        db.update("UPDATE res_document SET case_no='案号_123' WHERE doc_id=?", doc);
        sql.clearCache();
        assertThat(queue(3, "_123", 1).get("total").asInt()).isOne();
        assertThat(queue(3, "%", 1).get("total").asInt()).isZero();
        db.update("UPDATE res_assignment SET status='REVOKED' WHERE doc_id=? AND assignee_id=2", doc);
        sql.clearCache();
        assertThat(queue(3, "", 1).get("total").asInt()).isZero();
    }

    @Test
    void revocationBlocksDraftWritesSubmissionAndWithdrawalWithoutChangingState() throws Exception {
        prepare();
        long id = result(submit(2, 3, "PROPOSITION")).at("/submission/submissionId").asLong();
        db.update("UPDATE res_assignment SET status='REVOKED' WHERE doc_id=? AND assignee_id IN (2,6)", doc);
        sql.clearCache();
        read(workbench, 2).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1002));
        save("propositions", PROPS).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1002));
        submit(6, 3, "PROPOSITION").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1002));
        withdraw(2, 4, id).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1002));
        assertThat(viewCount()).isOne();
        assertThat(db.queryForList("SELECT version FROM res_annotation_draft WHERE doc_id=? ORDER BY annotator_id",
                Integer.class, doc)).containsExactly(4, 3);
    }

    @Test
    void revokedReviewerLosesQueueAndRoundAccess() throws Exception {
        prepare();
        result(submit(2, 3, "PROPOSITION"));
        assertThat(queue(3, "", 1).get("total").asInt()).isOne();
        db.update("UPDATE res_assignment SET status='REVOKED' WHERE doc_id=? AND assignee_id=3", doc);
        sql.clearCache();
        assertThat(queue(3, "", 1).get("total").asInt()).isZero();
        assertThatThrownBy(() -> rounds.candidates(reviewer, doc)).isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(1002);
    }

    private JsonNode snapshot(long id) throws Exception {
        return json.readTree(db.queryForObject(
                "SELECT snapshot_json FROM res_annotation_submission WHERE submission_id=?", String.class, id));
    }

    private int viewCount() {
        return db.queryForObject("SELECT COUNT(*) FROM v_annotation_submission WHERE doc_id=?", Integer.class, doc);
    }
}
