package com.xilitai.annotation;

import com.xilitai.annotation.controller.AnnotationController;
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
import java.util.stream.Stream;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AnnotationControllerTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AnnotationController(
                    mock(AnnotationWorkspaceService.class), mock(AnnotationSubmissionService.class)))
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
