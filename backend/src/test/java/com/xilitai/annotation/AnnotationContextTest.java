package com.xilitai.annotation;

import com.xilitai.annotation.controller.AnnotationController;
import com.xilitai.annotation.mapper.*;
import com.xilitai.annotation.service.AnnotationRoundService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/** 加载完整 Spring 配置验证 Mapper 注册与 XML 解析，不执行 SQL。 */
@SpringBootTest
class AnnotationContextTest {
    @Test
    void registersAnnotationServicesAndMappers(@Autowired AnnotationController controller,
            @Autowired AnnotationRoundService rounds, @Autowired AnnotationDraftMapper draftMapper,
            @Autowired AnnotationWorkspaceMapper workspaceMapper, @Autowired AnnotationRoundMapper roundMapper,
            @Autowired AnnotationSubmissionMapper submissionMapper) {
        assertThat(new Object[]{controller, rounds, draftMapper, workspaceMapper, roundMapper, submissionMapper})
                .doesNotContainNull();
    }
}
