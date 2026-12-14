package com.xilitai.classes.mapper;

import com.xilitai.classes.model.ClassInfo;
import com.xilitai.classes.model.ClassMember;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ClassMapper {

    List<ClassInfo> list(@Param("teacherId") Long teacherId, @Param("keyword") String keyword,
                         @Param("offset") int offset, @Param("size") int size);

    long count(@Param("teacherId") Long teacherId, @Param("keyword") String keyword);

    ClassInfo findById(@Param("classId") Long classId);

    int insert(ClassInfo info);

    List<ClassMember> listMembers(@Param("classId") Long classId, @Param("includeLeft") boolean includeLeft,
                                  @Param("offset") int offset, @Param("size") int size);

    long countMembers(@Param("classId") Long classId, @Param("includeLeft") boolean includeLeft);

    ClassMember findMember(@Param("classId") Long classId, @Param("studentId") Long studentId);

    int upsertMember(@Param("classId") Long classId, @Param("studentId") Long studentId);

    int updateMemberStatus(@Param("classId") Long classId, @Param("studentId") Long studentId,
                           @Param("status") String status);
}