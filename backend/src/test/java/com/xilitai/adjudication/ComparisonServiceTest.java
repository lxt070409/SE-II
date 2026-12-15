package com.xilitai.adjudication;

import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.vo.ComparisonVO;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 多版本比对服务（UC-13）行为测试：鉴权、轮次解析、分歧过滤与汇总。
 */
@ExtendWith(MockitoExtension.class)
class ComparisonServiceTest {

    private static final AuthUserContext ADJUDICATOR =
            new AuthUserContext(9L, List.of("ADJUDICATOR"), "ADJUDICATOR");

    private static final String PROPOSITION_SNAPSHOT = """
            {"textSnapshot":"text","charStart":0,"charEnd":100,
             "segments":[{"id":"s1","charStart":0,"charEnd":10}],
             "propositions":[{"id":"p1","code":"P1","segmentId":"s1","text":"甲","labelCode":"SF"}],
             "relations":[]}""";

    private static final String RELATION_SNAPSHOT = """
            {"textSnapshot":"text","charStart":0,"charEnd":100,
             "segments":[{"id":"s1","charStart":0,"charEnd":10},{"id":"s2","charStart":10,"charEnd":20}],
             "propositions":[{"id":"p1","code":"P1","segmentId":"s1","text":"甲","labelCode":"SF"},
                             {"id":"p2","code":"P2","segmentId":"s2","text":"乙","labelCode":"SF"}],
             "relations":[{"id":"r1","code":"R1","type":"S",
                           "fromRef":{"kind":"PROPOSITION","id":"p1"},
                           "toRef":{"kind":"PROPOSITION","id":"p2"}}]}""";

    @Mock
    private AdjudicationMapper adjudicationMapper;
    @Mock
    private DocumentMapper documentMapper;
    @Mock
    private AssignmentService assignmentService;
    @Mock
    private SecurityService securityService;

    private ComparisonService service;

    @BeforeEach
    void setUp() {
        service = new ComparisonService(adjudicationMapper, documentMapper, assignmentService, securityService);
    }

    private static DocumentRecord document(long docId, long taskId, String caseNo) {
        DocumentRecord record = new DocumentRecord();
        record.setDocId(docId);
        record.setTaskId(taskId);
        record.setCaseNo(caseNo);
        return record;
    }

    private static SubmissionRow submission(long submissionId, long docId, String annotatorName,
                                            String roundType, String snapshotJson) {
        return new SubmissionRow(submissionId, 10L, docId, 2L, annotatorName, roundType, 1,
                snapshotJson, LocalDateTime.of(2026, 12, 15, 10, 0));
    }

    @Test
    void 非裁定者不能比对() {
        doThrow(new BusinessException(ErrorCode.FORBIDDEN)).when(securityService).requireRole(any(), eq("ADJUDICATOR"));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.compare(ADJUDICATOR, 1L, null, false));

        assertThat(ex.getCode()).isEqualTo(1002);
    }

    @Test
    void 文书不存在时返回2004() {
        when(documentMapper.findById(1L)).thenReturn(null);

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.compare(ADJUDICATOR, 1L, null, false));

        assertThat(ex.getCode()).isEqualTo(2004);
    }

    @Test
    void 尚无提交时不可比对返回4002() {
        when(documentMapper.findById(1L)).thenReturn(document(1L, 10L, "CASE-1"));
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of());

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.compare(ADJUDICATOR, 1L, null, false));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("尚无有效提交快照");
    }

    @Test
    void 缺省轮次取已有关系轮() {
        when(documentMapper.findById(1L)).thenReturn(document(1L, 10L, "CASE-1"));
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, 1L, "甲", "PROPOSITION", PROPOSITION_SNAPSHOT),
                submission(102, 1L, "乙", "PROPOSITION", PROPOSITION_SNAPSHOT),
                submission(103, 1L, "甲", "RELATION", RELATION_SNAPSHOT),
                submission(104, 1L, "乙", "RELATION", RELATION_SNAPSHOT)));

        ComparisonVO vo = service.compare(ADJUDICATOR, 1L, null, false);

        assertThat(vo.round()).isEqualTo(2);
        assertThat(vo.docNo()).isEqualTo("CASE-1");
        assertThat(vo.versions()).hasSize(2);
        assertThat(vo.summary().relationConflicts()).isZero();
        assertThat(vo.items()).isEmpty();
    }

    @Test
    void 显式指定轮次无提交返回4002() {
        when(documentMapper.findById(1L)).thenReturn(document(1L, 10L, "CASE-1"));
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, 1L, "甲", "PROPOSITION", PROPOSITION_SNAPSHOT)));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.compare(ADJUDICATOR, 1L, 2, false));

        assertThat(ex.getCode()).isEqualTo(4002);
        assertThat(ex.getMessage()).contains("关系轮尚无有效提交快照");
    }

    @Test
    void 非法轮次参数返回9002() {
        when(documentMapper.findById(1L)).thenReturn(document(1L, 10L, "CASE-1"));
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, 1L, "甲", "PROPOSITION", PROPOSITION_SNAPSHOT)));

        BusinessException ex = catchThrowableOfType(BusinessException.class,
                () -> service.compare(ADJUDICATOR, 1L, 3, false));

        assertThat(ex.getCode()).isEqualTo(9002);
    }

    @Test
    void 默认只返回分歧条目但汇总统计全部条目() {
        String conflictSnapshot = PROPOSITION_SNAPSHOT.replace("\"charEnd\":10", "\"charEnd\":12");
        when(documentMapper.findById(1L)).thenReturn(document(1L, 10L, "CASE-1"));
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, 1L, "甲", "PROPOSITION", PROPOSITION_SNAPSHOT),
                submission(102, 1L, "乙", "PROPOSITION", conflictSnapshot)));

        ComparisonVO vo = service.compare(ADJUDICATOR, 1L, 1, false);

        assertThat(vo.items()).hasSize(1);
        assertThat(vo.items().get(0).conflict()).isTrue();
        assertThat(vo.items().get(0).forms()).hasSize(2);
        assertThat(vo.summary().totalItems()).isEqualTo(1);
        assertThat(vo.summary().conflictItems()).isEqualTo(1);
        assertThat(vo.summary().propositionConflicts()).isEqualTo(1);
        assertThat(vo.summary().relationConflicts()).isZero();
    }

    @Test
    void 包含未变更条目时返回全部对齐条目() {
        when(documentMapper.findById(1L)).thenReturn(document(1L, 10L, "CASE-1"));
        when(adjudicationMapper.listSubmissions(1L)).thenReturn(List.of(
                submission(101, 1L, "甲", "PROPOSITION", PROPOSITION_SNAPSHOT),
                submission(102, 1L, "乙", "PROPOSITION", PROPOSITION_SNAPSHOT)));

        ComparisonVO vo = service.compare(ADJUDICATOR, 1L, 1, true);

        assertThat(vo.items()).hasSize(1);
        assertThat(vo.items().get(0).conflict()).isFalse();
        assertThat(vo.summary().conflictItems()).isZero();
    }
}
