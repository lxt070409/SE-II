package com.xilitai.classes.vo;

import com.xilitai.classes.model.ClassMember;

import java.time.LocalDateTime;

public record ClassMemberVO(Long memberId, Long classId, Long studentId, String displayName,
                            String status, LocalDateTime joinedAt, LocalDateTime leftAt) {

    public static ClassMemberVO from(ClassMember member) {
        return new ClassMemberVO(member.getMemberId(), member.getClassId(), member.getStudentId(),
                member.getDisplayName(), member.getStatus(), member.getJoinedAt(), member.getLeftAt());
    }
}