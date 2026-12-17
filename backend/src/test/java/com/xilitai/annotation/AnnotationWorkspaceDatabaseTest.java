package com.xilitai.annotation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIf("com.xilitai.annotation.AnnotationDatabaseFixture#databaseTestsEnabled")
class AnnotationWorkspaceDatabaseTest extends AnnotationDatabaseFixture {
    @Test
    void realLoginCanOpenAndSaveAnAssignedDocument() throws Exception {
        String name = "annotation-" + UUID.randomUUID();
        String password = UUID.randomUUID().toString();
        db.update("INSERT INTO sys_user(login_name,display_name,user_type) VALUES (?,'测试标注员','N')", name);
        long owner = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        db.update("INSERT INTO sys_user_role(user_id,role_code) VALUES (?,'ANNOTATOR')", owner);
        db.update("INSERT INTO sys_user_credential(user_id,password_hash) VALUES (?,?)", owner, encoder.encode(password));
        if (owner != 2 && owner != 6) {
            db.update("INSERT INTO res_assignment(task_id,doc_id,assignee_id,assignment_role) VALUES (?,?,?,'ANNOTATOR')",
                    task, doc, owner);
        }
        var result = mvc.perform(post("/auth/login").contentType("application/json")
                        .content(json.writeValueAsString(Map.of("loginName", name, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse();
        String bearer = "Bearer " + json.readTree(result.getContentAsByteArray()).at("/data/token").asText();
        mvc.perform(get(workbench).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.docId").value(doc));
        mvc.perform(put(path + "/segments").header("Authorization", bearer)
                        .contentType("application/json").content(CUTS))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
    }

    @Test
    void requiresJwtRoleAssignmentAndMatchingTask() throws Exception {
        mvc.perform(get(workbench)).andExpect(status().isUnauthorized());
        mvc.perform(get(workbench).header("Authorization", "Bearer " +
                jwt.createToken(2, List.of("STUDENT"), "STUDENT"))).andExpect(status().isForbidden());
        read(workbench, 9).andExpect(status().isForbidden());
        read("/tasks/" + (task + 1) + path + "/workbench", 2).andExpect(status().isNotFound());
        read(workbench, 2).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.segments[0].charStart").value(1))
                .andExpect(jsonPath("$.data.labels[0].code").value("SF"));
    }

    @Test
    void taskStateAndExtractionUseAssignmentServiceErrors() throws Exception {
        read("/tasks/" + Long.MAX_VALUE + path + "/workbench", 2)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(2001));
        db.update("UPDATE res_task SET status='DRAFT' WHERE task_id=?", task);
        sql.clearCache();
        save("segments", CUTS).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(2002));
        db.update("UPDATE res_task SET status='ACTIVE' WHERE task_id=?", task);
        db.update("UPDATE res_document SET extract_status='PARSED' WHERE doc_id=?", doc);
        sql.clearCache();
        read(path + "/segments", 2).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(2005));
    }

    @Test
    void existingTaskCannotBeUsedToReadAnotherTasksDocument() throws Exception {
        db.update("INSERT INTO res_task(title,cause,status,guide_version) VALUES ('另一个任务','合同','ACTIVE','g1')");
        long other = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        read("/tasks/" + other + path + "/workbench", 2)
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value(2004));
    }

    @Test
    void activeRoleMustBelongToTheAuthenticatedRoles() throws Exception {
        String inconsistent = jwt.createToken(2, List.of("STUDENT"), "ANNOTATOR");
        mvc.perform(get(workbench).header("Authorization", "Bearer " + inconsistent))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(1002));
    }

    @Test
    void separateOwnersShareNoDataAndStaleWriteReturnsConflict() throws Exception {
        save("segments", CUTS).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));
        save("propositions", PROPS).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(2));
        read(path + "/propositions", 2).andExpect(jsonPath("$.data.propositions[1].text").value("乙。"));
        read(workbench, 6).andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.propositions").isEmpty());
        save("segments", CUTS).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3001))
                .andExpect(jsonPath("$.data.currentVersion").value(2)).andExpect(jsonPath("$.data.updatedBy").value(2));
    }

    @Test
    void softRemovalAndUndoRestoreTheSameStableIds() throws Exception {
        save("segments", CUTS).andExpect(status().isOk());
        save("propositions", PROPS).andExpect(status().isOk());
        save("propositions", """
                {"expectedVersion":2,"propositions":[]}""").andExpect(status().isOk());
        read(path + "/propositions", 2).andExpect(jsonPath("$.data.propositions").isEmpty());
        save("propositions", PROPS.replace("Version\":1", "Version\":3")).andExpect(status().isOk());
        read(workbench, 2).andExpect(jsonPath("$.data.version").value(4))
                .andExpect(jsonPath("$.data.propositions.length()").value(2));
    }

    @Test
    void onlyOwnWithdrawableSubmissionIsExposedOnReload() throws Exception {
        save("segments", CUTS).andExpect(status().isOk());
        db.update("UPDATE res_annotation_draft SET draft_status='SUBMITTED' WHERE doc_id=?", doc);
        db.update("""
                INSERT INTO res_annotation_submission(draft_id,task_id,doc_id,annotator_id,round_type,
                    version,uniform_text_version,guide_version,snapshot_json)
                SELECT draft_id,task_id,doc_id,annotator_id,round_type,version,'u1',guide_version,
                    JSON_OBJECT('textSnapshot','“甲。乙。','charStart',1,'charEnd',5,
                        'segments',segments_json,'propositions',JSON_ARRAY(),'relations',JSON_ARRAY())
                FROM res_annotation_draft WHERE doc_id=?
                """, doc);
        long id = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        sql.clearCache();
        read(workbench, 2).andExpect(jsonPath("$.data.readOnly").value(true))
                .andExpect(jsonPath("$.data.activeSubmissionId").value(id));
        read(workbench, 6).andExpect(jsonPath("$.data.activeSubmissionId").isEmpty());
        db.update("UPDATE res_annotation_submission SET status='IN_REVIEW' WHERE submission_id=?", id);
        sql.clearCache();
        read(workbench, 2).andExpect(jsonPath("$.data.activeSubmissionId").isEmpty());
    }

    @Test
    void rejectsCutsInsideProtectedText() throws Exception {
        db.update("UPDATE res_document SET text_snapshot='前「甲」乙' WHERE doc_id=?", doc);
        save("segments", CUTS).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(3003));
    }

    @Test
    void rejectsCircularRelationsWithTheContractError() throws Exception {
        save("segments", CUTS).andExpect(status().isOk());
        save("propositions", PROPS).andExpect(status().isOk());
        prepareFrozenRound();
        save("relations", """
                {"expectedVersion":2,"relations":[
                  {"id":"r","code":"R1","type":"S","fromRef":{"kind":"PROPOSITION","id":"p"},
                   "toRef":{"kind":"PROPOSITION","id":"q"}},
                  {"id":"s","code":"R2","type":"A","fromRef":{"kind":"PROPOSITION","id":"q"},
                   "toRef":{"kind":"PROPOSITION","id":"p"}}]}
                """).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(3002));
    }

    @Test
    void relationRoundPersistsBothShapesWithoutExtraneousNullFields() throws Exception {
        save("segments", CUTS).andExpect(status().isOk());
        save("propositions", PROPS).andExpect(status().isOk());
        prepareFrozenRound();
        save("relations", """
                {"expectedVersion":2,"relations":[
                  {"id":"r","code":"R1","type":"S","fromRef":{"kind":"PROPOSITION","id":"p"},
                    "toRef":{"kind":"PROPOSITION","id":"q"}},
                  {"id":"i","code":"R2","type":"I","memberRefs":[
                    {"kind":"RELATION","id":"r"},{"kind":"PROPOSITION","id":"q"}]}]}
                """).andExpect(status().isOk());
        read(path + "/relations", 2).andExpect(jsonPath("$.data.version").value(3))
                .andExpect(jsonPath("$.data.relations[0].memberRefs").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.relations[1].fromRef").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.data.relations[1].memberRefs[0].id").value("r"));
        save("segments", CUTS.replace("Version\":0", "Version\":3")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(2002));
    }

    private void prepareFrozenRound() {
        db.update("INSERT INTO res_prop_set_version(doc_id,round,guide_version,is_final) VALUES (?,1,'g1',1)", doc);
        db.update("UPDATE res_annotation_draft SET round_type='RELATION' WHERE doc_id=?", doc);
        sql.clearCache();
    }
}
