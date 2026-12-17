package com.xilitai.annotation.service;

import com.xilitai.annotation.mapper.AnnotationDraftMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.ZoneOffset;

@Service
public class AnnotationDraftService {
    private final AnnotationDraftMapper mapper;

    public AnnotationDraftService(AnnotationDraftMapper mapper) {
        this.mapper = mapper;
    }

    /** 必须与集合替换处于同一事务；写入失败时版本递增随之回滚。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void advanceVersion(long docId, long annotatorId, int expectedVersion) {
        if (mapper.advanceVersion(docId, annotatorId, expectedVersion) == 1) {
            return;
        }
        lockVersion(docId, annotatorId, expectedVersion);
        throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "当前草稿只读");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void lockVersion(long docId, long annotatorId, int expectedVersion) {
        var current = mapper.findForUpdate(docId, annotatorId);
        if (current == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "未找到本人草稿");
        }
        if (current.version() != expectedVersion) {
            throw new AnnotationVersionConflict(new AnnotationVersionConflict.Details(
                    current.version(), current.updatedBy(), current.updatedAt().atOffset(ZoneOffset.ofHours(8))));
        }
    }
}
