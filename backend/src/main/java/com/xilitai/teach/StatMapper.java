package com.xilitai.teach;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 班级学情统计数据访问（D 域，UC-23）。
 *
 * <p>只读聚合：完成情况、条目级结论分布、薄弱点排序。</p>
 */
@Mapper
public interface StatMapper {

    /** 某班级某练习的应作人数（有效成员，未退出）。 */
    long countExpectedStudents(@Param("classId") long classId);

    /** 某班级某练习的已提交作答学生数。 */
    long countSubmittedStudents(@Param("exerciseId") long exerciseId);

    /** 某练习的作答学生名单（去重）。 */
    List<Long> listSubmittedStudentIds(@Param("exerciseId") long exerciseId);

    /** 某练习全部已提交作答的比对条目结论分布。 */
    List<ConclusionCountRow> countConclusions(@Param("exerciseId") long exerciseId);

    /** 某练习全部已提交作答的标签薄弱点分布（按命题结论分组）。 */
    List<WeakPointRow> listWeakPoints(@Param("exerciseId") long exerciseId);

    // ---- 行映射 ----

    record ConclusionCountRow(
            String conclusion,
            long count) {
    }

    record WeakPointRow(
            String labelL1,
            String labelL2,
            String relType,
            long errorCount) {
    }
}
