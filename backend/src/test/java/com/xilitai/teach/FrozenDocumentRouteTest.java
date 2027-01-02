package com.xilitai.teach;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.common.security.AuthUserArgumentResolver;
import com.xilitai.common.security.JwtAuthInterceptor;
import com.xilitai.common.security.JwtTokenProvider;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 教学域冻结文书路由契约测试（DEF-001）。
 *
 * <p>契约路径为 {@code /teach/frozen-documents} 与 {@code /teach/frozen-documents/{docId}}；
 * 修复前这两个方法挂在 {@code SampleController} 类级 {@code /teach/samples} 下，真实环境不可达。</p>
 */
class FrozenDocumentRouteTest {

    private static final JwtTokenProvider TOKEN_PROVIDER =
            new JwtTokenProvider("test-secret-0123456789abcdef0123456789abcdef", 8);

    private final SampleService sampleService = mock(SampleService.class);
    private final FrozenSnapshotQueryService frozenService = mock(FrozenSnapshotQueryService.class);
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(
                    new FrozenDocumentController(new SecurityService(), frozenService),
                    new SampleController(sampleService, new SecurityService()))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setMessageConverters(new MappingJackson2HttpMessageConverter())
            .addInterceptors(new JwtAuthInterceptor(TOKEN_PROVIDER, false))
            .setCustomArgumentResolvers(new AuthUserArgumentResolver())
            .build();

    private String token(String role) {
        return TOKEN_PROVIDER.createToken(4L, List.of(role), role);
    }

    @Test
    void listFrozenDocumentsUsesContractPath() throws Exception {
        when(frozenService.listDocuments()).thenReturn(List.of());

        mvc.perform(get("/teach/frozen-documents")
                        .header("Authorization", "Bearer " + token("TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(frozenService).listDocuments();
    }

    @Test
    void getFrozenDocumentUsesContractPath() throws Exception {
        when(frozenService.findSummary(1L)).thenReturn(new FrozenSnapshotQueryService.FrozenDocumentSummary(
                1L, "CASE-1", "买卖合同纠纷", "验收法院", "GUIDE-2026.1", OffsetDateTime.now()));
        when(frozenService.load(1L)).thenReturn(new FrozenSnapshotQueryService.FrozenSampleContent(
                1L, "原文", "GUIDE-2026.1", List.of(), List.of()));

        mvc.perform(get("/teach/frozen-documents/1")
                        .header("Authorization", "Bearer " + token("TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.docId").value(1));

        verify(frozenService).findSummary(1L);
        verify(frozenService).load(1L);
    }

    @Test
    void legacySamplesPrefixIsNotMapped() throws Exception {
        // 旧前缀不再匹配冻结文书接口；该请求会落入 /teach/samples/{sampleId}，
        // 因 sampleId 不是数字返回 400，且不得触达冻结文书服务。
        mvc.perform(get("/teach/samples/frozen-documents")
                        .header("Authorization", "Bearer " + token("TEACHER")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(frozenService);
    }

    @Test
    void sampleEndpointsKeepContractPaths() throws Exception {
        when(sampleService.getSample(1L, 4L)).thenReturn(null);

        mvc.perform(get("/teach/samples/1")
                        .header("Authorization", "Bearer " + token("TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        verify(sampleService).getSample(1L, 4L);
    }

    @Test
    void nonTeacherIsForbiddenOnFrozenDocumentEndpoint() throws Exception {
        mvc.perform(get("/teach/frozen-documents")
                        .header("Authorization", "Bearer " + token("STUDENT")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1002));
    }
}
