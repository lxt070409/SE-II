package com.xilitai.annotation;

import com.xilitai.annotation.controller.AnnotationController;
import com.xilitai.annotation.mapper.AnnotationDraftMapper;
import com.xilitai.annotation.service.AnnotationDraftService;
import com.xilitai.annotation.service.AnnotationVersionConflict;
import com.xilitai.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.*;

class AnnotationDraftServiceTest {
    private static final class DraftMapperStub implements AnnotationDraftMapper {
        DraftState current;
        int affected;
        int reads;

        @Override
        public int advanceVersion(long docId, long annotatorId, int expectedVersion) {
            assertThat(docId).isEqualTo(7);
            assertThat(annotatorId).isEqualTo(2);
            assertThat(expectedVersion).isEqualTo(4);
            return affected;
        }

        @Override
        public DraftState findForUpdate(long docId, long annotatorId) {
            assertThat(docId).isEqualTo(7);
            assertThat(annotatorId).isEqualTo(2);
            reads++;
            return current;
        }
    }

    private final DraftMapperStub mapper = new DraftMapperStub();
    private final AnnotationDraftService service = new AnnotationDraftService(mapper);
    private final LocalDateTime updatedAt = LocalDateTime.of(2026, 12, 14, 10, 30);

    @Test
    void successfulCasUsesDocumentOwnerAndVersionTogether() {
        mapper.affected = 1;
        service.advanceVersion(7, 2, 4);
        assertThat(mapper.reads).isZero();
    }

    @Test
    void staleVersionReturnsRefreshMetadataAnd409() {
        mapper.current = new AnnotationDraftMapper.DraftState(5, 2, updatedAt, "DRAFT");
        var ex = catchThrowableOfType(AnnotationVersionConflict.class, () -> service.advanceVersion(7, 2, 4));
        var response = new AnnotationController().handleConflict(ex);
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getBody().code()).isEqualTo(3001);
        assertThat(response.getBody().message()).isEqualTo("版本已更新，请刷新");
        assertThat(response.getBody().data().currentVersion()).isEqualTo(5);
        assertThat(response.getBody().data().updatedBy()).isEqualTo(2);
        assertThat(response.getBody().data().updatedAt().toString()).isEqualTo("2026-12-14T10:30+08:00");
    }

    @Test
    void absentDraftOrReadOnlyStateIsDistinguishedFromStaleVersion() {
        assertThatExceptionOfType(BusinessException.class).isThrownBy(() -> service.advanceVersion(7, 2, 4))
                .extracting(BusinessException::getCode).isEqualTo(9003);
        mapper.current = new AnnotationDraftMapper.DraftState(4, 2, updatedAt, "SUBMITTED");
        assertThatExceptionOfType(BusinessException.class).isThrownBy(() -> service.advanceVersion(7, 2, 4))
                .extracting(BusinessException::getCode).isEqualTo(2002);
    }
}
