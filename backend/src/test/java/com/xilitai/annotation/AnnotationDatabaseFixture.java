package com.xilitai.annotation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.common.security.JwtTokenProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.apache.ibatis.session.SqlSession;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** 仅对已导入 schema 的专用测试库运行。每例新建测试任务并回滚，无需固定种子 ID。 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Transactional
abstract class AnnotationDatabaseFixture {
    static boolean databaseTestsEnabled() {
        return "1".equals(System.getenv("XILITAI_DB_IT"))
                || Boolean.parseBoolean(System.getenv("ANNOTATION_DB_TEST"));
    }

    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder encoder;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider jwt;
    @Autowired JdbcTemplate db;
    @Autowired SqlSession sql;
    long task;
    long doc;
    String path;
    String workbench;

    static final String CUTS = """
        {"expectedVersion":0,"segments":[{"id":"a","charStart":1,"charEnd":3},
                                         {"id":"b","charStart":3,"charEnd":5}]}""";
    static final String PROPS = """
        {"expectedVersion":1,"propositions":[
        {"id":"p","code":"P1","segmentId":"a","text":"甲。","labelCode":"SF","subLabelCode":null},
        {"id":"q","code":"P2","segmentId":"b","text":"乙。","labelCode":"SF","subLabelCode":null}]}""";

    @BeforeEach
    void setUp() {
        db.update("INSERT IGNORE INTO res_guide(guide_version) VALUES ('g1')");
        db.update("""
                INSERT INTO res_task(title,cause,status,guide_version,label_snapshot)
                VALUES ('草稿测试','合同','ACTIVE','g1',
                '{"guideVersion":"g1","labels":[{"code":"SF","displayName":"事实","level":1,
                "category":"PROPOSITION","sortNo":1}]}')
                """);
        task = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        db.update("""
                INSERT INTO res_document(task_id,source_format,text_snapshot,extract_status,char_start,char_end)
                VALUES (?,'TXT','“甲。乙。','CONFIRMED',1,5)
                """, task);
        doc = db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        for (long user : List.of(2L, 6L)) {
            db.update("INSERT INTO res_assignment(task_id,doc_id,assignee_id,assignment_role) VALUES (?,?,?,'ANNOTATOR')",
                    task, doc, user);
        }
        db.update("INSERT INTO res_assignment(task_id,doc_id,assignee_id,assignment_role) VALUES (?,?,3,'ADJUDICATOR')",
                task, doc);
        path = "/documents/" + doc;
        workbench = "/tasks/" + task + path + "/workbench";
    }

    String token(long user) {
        return "Bearer " + jwt.createToken(user, List.of("ANNOTATOR"), "ANNOTATOR");
    }

    ResultActions save(String collection, String body) throws Exception {
        return mvc.perform(put(path + "/" + collection).header("Authorization", token(2))
                .contentType("application/json").content(body));
    }

    ResultActions read(String url, long user) throws Exception {
        return mvc.perform(get(url).header("Authorization", token(user)));
    }
}
