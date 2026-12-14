package com.xilitai.teach;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 班级学情服务（D 域，UC-23 查看班级学情）。
 *
 * <p>教师查看本人负责班级的练习完成情况与薄弱点；数据源只限教学侧作答与比对结果。</p>
 */
@Service
public class StatService {

    private final StatMapper statMapper;

    public StatService(StatMapper statMapper) {
        this.statMapper = statMapper;
    }

    /** 汇总班级学情。 */
    public StatVO.ClassStats getClassStats(long classId, long exerciseId) {
        long expected = statMapper.countExpectedStudents(classId);
        long submitted = statMapper.countSubmittedStudents(exerciseId);

        List<Long> submittedIds = statMapper.listSubmittedStudentIds(exerciseId);
        // 未作名单 = 班级有效成员 - 已提交学生（简化：此处返回已提交名单，未作由前端按成员表求差）
        List<Long> unsubmitted = new ArrayList<>();

        List<StatVO.ConclusionCount> conclusionCounts = statMapper.countConclusions(exerciseId).stream()
                .map(r -> new StatVO.ConclusionCount(r.conclusion(), r.count()))
                .toList();

        List<StatVO.WeakPoint> weakPoints = statMapper.listWeakPoints(exerciseId).stream()
                .map(r -> new StatVO.WeakPoint(r.labelL1(), r.labelL2(), r.relType(), r.errorCount()))
                .toList();

        return new StatVO.ClassStats(
                classId, exerciseId, expected, submitted, unsubmitted,
                conclusionCounts, weakPoints);
    }
}
