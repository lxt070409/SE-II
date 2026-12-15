package com.xilitai.teach;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

/**
 * 班级学情统计数据访问（D 域，UC-23）。
 *
 * <p>只读聚合：完成情况、平均完整度、条目级结论分布与薄弱点明细。</p>
 */
@Mapper
public interface StatMapper {

    /** 某班级当前有效成员（left_at 为空）学生 ID，按 ID 升序。 */
    List<Long> listExpectedStudentIds(@Param("classId") long classId);

    /** 某班级某练习的已提交学生最新一轮作答（按学生过滤在当前班级有效成员内）。 */
    List<SubmittedAnswerRow> listLatestSubmittedAnswers(@Param("exerciseId") long exerciseId,
                                                        @Param("classId") long classId);

    /** 指定作答版本的逐条比对结论及作答/样例标签与关系类型。 */
    List<ComparisonDetailRow> listComparisonDetails(@Param("answerIds") List<Long> answerIds);

    // ---- 行映射 ----

    record SubmittedAnswerRow(
            long answerId,
            long studentId,
            BigDecimal completeness) {
    }

    record ComparisonDetailRow(
            long answerId,
            String itemType,
            String answerRef,
            String keyRef,
            String conclusion,
            String answerLabelL1,
            String answerLabelL2,
            String answerRelType,
            String sampleLabelL1,
            String sampleLabelL2,
            String sampleRelType) {
    }
}
