package com.xilitai.adjudication;

import com.xilitai.adjudication.controller.AdjudicationController;
import com.xilitai.adjudication.service.AdjudicationService;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.service.FreezeService;
import com.xilitai.adjudication.vo.AdjudicationRoundVO;
import com.xilitai.adjudication.vo.ComparisonVO;
import com.xilitai.adjudication.vo.FreezeVO;
import com.xilitai.adjudication.vo.PropositionFreezeVO;
import com.xilitai.common.security.AuthUserArgumentResolver;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 比对 / 裁定接口的请求校验与响应包装（operationId: adjudication.compare / adjudication.decide）。
 */
@ExtendWith(MockitoExtension.class)
class AdjudicationControllerTest {

    private static final String AUTH_ATTR = "com.xilitai.common.security.AuthUserArgumentResolver.AUTH";
    private static final AuthUserContext ADJUDICATOR =
            new AuthUserContext(9L, List.of("ADJUDICATOR"), "ADJUDICATOR");

    @Mock
    private ComparisonService comparisonService;
    @Mock
    private AdjudicationService adjudicationService;
    @Mock
    private FreezeService freezeService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(
                        new AdjudicationController(comparisonService, adjudicationService, freezeService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new AuthUserArgumentResolver())
                .build();
    }

    private MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder builder) {
        return builder.header("Authorization", "Bearer test").requestAttr(AUTH_ATTR, ADJUDICATOR);
    }

    @Test
    void 比对接口返回统一响应包装() throws Exception {
        when(comparisonService.compare(any(), anyLong(), any(), anyBoolean())).thenReturn(
                new ComparisonVO(1L, "CASE-1", 1, "PROPOSITION_ADJUDICATION", true, 0, null,
                        List.of(), List.of(), null, LocalDateTime.of(2026, 12, 15, 10, 0), null));

        mvc.perform(authed(get("/documents/1/comparison")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.docId").value(1))
                .andExpect(jsonPath("$.data.round").value(1))
                .andExpect(jsonPath("$.data.stage").value("PROPOSITION_ADJUDICATION"))
                .andExpect(jsonPath("$.data.adjudicable").value(true));
    }

    @Test
    void 比对接口的业务异常映射为对应状态码() throws Exception {
        when(comparisonService.compare(any(), anyLong(), any(), anyBoolean()))
                .thenThrow(new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND));

        mvc.perform(authed(get("/documents/1/comparison")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2004));
    }

    @Test
    void 裁定接口返回统一响应包装() throws Exception {
        when(adjudicationService.decide(any(), anyLong(), any())).thenReturn(
                new AdjudicationRoundVO(1L, 1, "PROPOSITION", 1, 0, false, LocalDateTime.of(2026, 12, 15, 10, 0)));

        mvc.perform(authed(post("/documents/1/adjudications"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemType":"PROPOSITION","expectedRound":1,
                                 "decisions":[{"itemKey":"P1","decision":"EXCLUDE","comment":"重复"}]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.itemType").value("PROPOSITION"))
                .andExpect(jsonPath("$.data.decidedCount").value(1));
    }

    @Test
    void 缺失itemType返回9002() throws Exception {
        mvc.perform(authed(post("/documents/1/adjudications"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"decisions":[{"itemKey":"P1","decision":"EXCLUDE","comment":"重复"}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }

    @Test
    void 空decisions返回9002() throws Exception {
        mvc.perform(authed(post("/documents/1/adjudications"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemType":"PROPOSITION","decisions":[]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }

    @Test
    void 空白itemKey返回9002() throws Exception {
        mvc.perform(authed(post("/documents/1/adjudications"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemType":"PROPOSITION","decisions":[{"itemKey":" ","decision":"EXCLUDE"}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }

    @Test
    void 非法结论枚举返回9002() throws Exception {
        mvc.perform(authed(post("/documents/1/adjudications"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"itemType":"PROPOSITION","decisions":[{"itemKey":"P1","decision":"WRONG"}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }

    @Test
    void 首轮命题定稿接口返回统一响应包装() throws Exception {
        when(freezeService.freezePropositions(any(), anyLong())).thenReturn(
                new PropositionFreezeVO(1L, 101L, 3, LocalDateTime.of(2026, 12, 17, 10, 0)));

        mvc.perform(authed(post("/documents/1/proposition-freeze")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.propSetVersionId").value(101))
                .andExpect(jsonPath("$.data.propositionCount").value(3));
    }

    @Test
    void 最终冻结接口返回统一响应包装() throws Exception {
        when(freezeService.freeze(any(), anyLong(), any())).thenReturn(
                new FreezeVO(9L, 1L, 2, "a".repeat(64), 3, 2,
                        LocalDateTime.of(2026, 12, 17, 10, 0), "ACTIVE"));

        mvc.perform(authed(post("/documents/1/freeze"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"createStandardAnswer\":false,\"comment\":\"终审\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.freezeId").value(9))
                .andExpect(jsonPath("$.data.round").value(2))
                .andExpect(jsonPath("$.data.snapshotHash").value("a".repeat(64)));
    }

    @Test
    void 冻结接口允许不带请求体() throws Exception {
        when(freezeService.freeze(any(), anyLong(), any())).thenReturn(
                new FreezeVO(9L, 1L, 2, "b".repeat(64), 3, 2,
                        LocalDateTime.of(2026, 12, 17, 10, 0), "ACTIVE"));

        mvc.perform(authed(post("/documents/1/freeze")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.freezeId").value(9));
    }

    @Test
    void 冻结接口评论超长返回9002() throws Exception {
        mvc.perform(authed(post("/documents/1/freeze"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"comment\":\"" + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(9002));
    }
}
