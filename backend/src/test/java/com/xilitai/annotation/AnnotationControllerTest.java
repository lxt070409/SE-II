package com.xilitai.annotation;

import com.xilitai.annotation.controller.AnnotationController;
import com.xilitai.common.web.GlobalExceptionHandler;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AnnotationControllerTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AnnotationController())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @ParameterizedTest
    @CsvSource({"/tasks/1/documents/1/workbench", "/documents/1/segments", "/documents/1/propositions",
            "/documents/1/relations", "/adjudication/queue"})
    void readRoutesReturnExplicitSkeletonStatus(String path) throws Exception {
        mvc.perform(get(path)).andExpect(status().isNotImplemented()).andExpect(jsonPath("$.code").value(3005));
    }

    @ParameterizedTest
    @MethodSource("writeRequests")
    void writesValidateBeforeReportingSkeletonStatus(String collection, String body, int http, int code)
            throws Exception {
        String path = "/documents/1/" + collection;
        var request = collection.startsWith("submissions") ? post(path) : put(path);
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(http)).andExpect(jsonPath("$.code").value(code));
    }

    static Stream<Arguments> writeRequests() {
        return Stream.of(
                Arguments.of("segments", """
                        {"expectedVersion":0,"segments":[]}""", 501, 3005),
                Arguments.of("propositions", """
                        {"expectedVersion":3,"propositions":[]}""", 501, 3005),
                Arguments.of("relations", """
                        {"expectedVersion":1,"relations":[]}""", 501, 3005),
                Arguments.of("submissions", """
                        {"expectedVersion":2,"round":"PROPOSITION"}""", 501, 3005),
                Arguments.of("submissions/withdraw", """
                        {"expectedVersion":3,"submissionId":42}""", 501, 3005),
                Arguments.of("segments", """
                        {"segments":[]}""", 400, 9002),
                Arguments.of("propositions", """
                        {"expectedVersion":-1,"propositions":[]}""", 400, 9002),
                Arguments.of("segments", """
                        {"expectedVersion":0,"segments":[{"id":"s1","charStart":3,"charEnd":1}]}""", 400, 3003),
                Arguments.of("relations", """
                        {"expectedVersion":1,"relations":[{"id":"r1","code":"R1","type":"I","memberRefs":[]}]}""",
                        400, 9002));
    }
}
