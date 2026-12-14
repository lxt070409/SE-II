package com.xilitai.classes.vo;

import com.xilitai.classes.model.ClassInfo;

import java.time.LocalDateTime;

public record ClassVO(Long classId, String className, Long teacherId, String teacherName,
                      String term, String description, Integer memberCount, LocalDateTime createdAt) {

    public static ClassVO from(ClassInfo info) {
        return new ClassVO(info.getClassId(), info.getClassName(), info.getTeacherId(),
                info.getTeacherName(), info.getTerm(), info.getDescription(),
                info.getMemberCount() == null ? 0 : info.getMemberCount(), info.getCreatedAt());
    }
}