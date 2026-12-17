package com.xilitai.annotation;

import com.xilitai.annotation.controller.AnnotationController;
import com.xilitai.annotation.service.AnnotationRoundService;
import com.xilitai.annotation.service.AnnotationWorkspaceService;
import com.xilitai.annotation.service.AnnotationSubmissionService;
import com.xilitai.common.security.AuthUserArgumentResolver;
import com.xilitai.common.web.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AnnotationControllerTest {
    private final AnnotationRoundService rounds = mock(AnnotationRoundService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AnnotationController(
                    mock(AnnotationWorkspaceService.class), mock(AnnotationSubmissionService.class), rounds))
            .setCustomArgumentResolvers(new AuthUserArgumentResolver())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void queueDelegatesToSubmissionService() throws Exception {
        mvc.perform(get("/adjudication/queue")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @ParameterizedTest
    @CsvSource({"/tasks/1/documents/1/workbench", "/documents/1/segments", "/documents/1/propositions",
            "/documents/1/relations"})
    void readRoutesDelegateToWorkspace(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
    }

    @ParameterizedTest
    @MethodSource("writeRequests")
    void writesValidateRequestBodies(String collection, String body, int http, int code)
            throws Exception {
        String path = "/documents/1/" + collection;
        var request = collection.startsWith("submissions") ? post(path) : put(path);
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(http)).andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void reviewDocumentsListAssignedDocsIncludingThoseWithoutPublishedSegmentation() throws Exception {
        when(rounds.reviewDocuments(any(), eq(null), eq(null))).thenReturn(List.of(
                new com.xilitai.annotation.dto.AnnotationResponses.ReviewDocument(1L, 101L, "CASE-1", "买卖合同", 2, null),
                new com.xilitai.annotation.dto.AnnotationResponses.ReviewDocument(1L, 102L, "CASE-2", "租赁合同", 3, 7L)));
        mvc.perform(get("/documents/review"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].docId").value(101))
                .andExpect(jsonPath("$.data.items[0].annotatorCount").value(2))
                .andExpect(jsonPath("$.data.items[0].segmentVersionId").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].segmentVersionId").value(7));
    }

    @Test
    void segmentationCandidatesExposeOnlyCutRangesAndReferenceConsistency() throws Exception {
        var segments = List.of(new com.xilitai.annotation.dto.AnnotationRequests.Segment("a", 1, 3),
                new com.xilitai.annotation.dto.AnnotationRequests.Segment("b", 3, 5));
        when(rounds.candidates(any(), eq(1L))).thenReturn(List.of(
                new AnnotationRoundService.Candidate(2L, 2, segments),
                new AnnotationRoundService.Candidate(6L, 1, segments)));
        mvc.perform(get("/documents/1/segmentation-candidates"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.docId").value(1))
                .andExpect(jsonPath("$.data.consistency").value(100.0))
                .andExpect(jsonPath("$.data.candidates[0].annotatorId").value(2))
                .andExpect(jsonPath("$.data.candidates[0].version").value(2))
                .andExpect(jsonPath("$.data.candidates[1].annotatorId").value(6));
    }

    @Test
    void publishSegmentationDelegatesExpectedVersionsAndChosenSegments() throws Exception {
        when(rounds.publish(any(), eq(1L), anyMap(), anyList())).thenReturn(7L);
        mvc.perform(post("/documents/1/segmentation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersions\":{\"2\":2,\"6\":1},\"segments\":[{\"id\":\"a\",\"charStart\":1,\"charEnd\":3}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.docId").value(1))
                .andExpect(jsonPath("$.data.segmentVersionId").value(7));
        mvc.perform(post("/documents/1/segmentation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersions\":{},\"segments\":[]}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(9002));
    }

    static Stream<Arguments> writeRequests() {
        return Stream.of(
                Arguments.of("segments", """
                        {"expectedVersion":0,"segments":[{"id":"s1","charStart":0,"charEnd":2}]}""", 200, 0),
                Arguments.of("propositions", """
                        {"expectedVersion":3,"propositions":[]}""", 200, 0),
                Arguments.of("relations", """
                        {"expectedVersion":1,"relations":[]}""", 200, 0),
                Arguments.of("submissions", """
                        {"expectedVersion":2,"round":"PROPOSITION"}""", 200, 0),
                Arguments.of("submissions/withdraw", """
                        {"expectedVersion":3,"submissionId":42}""", 200, 0),
                Arguments.of("submissions", """
                        {"expectedVersion":2}""", 400, 9002),
                Arguments.of("submissions/withdraw", """
                        {"expectedVersion":2,"submissionId":0}""", 400, 9002),
                Arguments.of("segments", """
                        {"segments":[]}""", 400, 9002),
                Arguments.of("propositions", """
                        {"expectedVersion":-1,"propositions":[]}""", 400, 9002),
                Arguments.of("relations", """
                        {"expectedVersion":1,"relations":[null]}""", 400, 9002));
    }
}
