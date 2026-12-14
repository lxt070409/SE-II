package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 练习服务（D 域，UC-20 发布练习）。
 *
 * <p>教师把已固化样例配置为练习，指定对象（班级/学生）、时间窗与反馈策略后发布。</p>
 */
@Service
public class ExerciseService {

    private final ExerciseMapper exerciseMapper;
    private final SampleMapper sampleMapper;

    public ExerciseService(ExerciseMapper exerciseMapper, SampleMapper sampleMapper) {
        this.exerciseMapper = exerciseMapper;
        this.sampleMapper = sampleMapper;
    }

    /** 发布练习：校验样例已固化、时间窗有效，逐对象写入并返回结果。 */
    @Transactional
    public ExerciseVO.PublishResult publishExercise(long teacherId, ExerciseRequest.PublishExercise req) {
        var version = sampleMapper.findVersion(req.sampleVersionId());
        if (version == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例版本不存在");
        }
        if (version.frozenAt() == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FROZEN, "样例未固化，不可发布");
        }
        if (req.closeAt() != null && req.openAt() != null && !req.closeAt().isAfter(req.openAt())) {
            throw new BusinessException(ErrorCode.EXERCISE_WINDOW_INVALID, "截止时间须晚于开放时间");
        }

        String policy = req.feedbackPolicy() == null ? "N1" : req.feedbackPolicy();
        ExerciseMapper.ExerciseEntity exercise = new ExerciseMapper.ExerciseEntity();
        exercise.setSampleVersionId(req.sampleVersionId());
        exercise.setTitle(req.title());
        exercise.setOpenAt(req.openAt());
        exercise.setCloseAt(req.closeAt());
        exercise.setMaxAttempts(req.maxAttempts() == null ? 1 : req.maxAttempts());
        exercise.setFeedbackPolicy(policy);
        exercise.setStatus(TeachStatus.EXERCISE_DRAFT);
        exerciseMapper.insertExercise(exercise);

        List<ExerciseVO.TargetResult> results = new ArrayList<>();
        for (ExerciseRequest.Target t : req.targets()) {
            boolean success = true;
            String failReason = null;
            if ("C".equals(t.targetType()) && t.classId() == null) {
                success = false;
                failReason = "班级未指定";
            } else if ("S".equals(t.targetType()) && t.studentId() == null) {
                success = false;
                failReason = "学生未指定";
            }
            ExerciseMapper.TargetEntity target = new ExerciseMapper.TargetEntity();
            target.setExerciseId(exercise.getExerciseId());
            target.setTargetType(t.targetType());
            target.setClassId(t.classId());
            target.setStudentId(t.studentId());
            target.setStatus(success ? TeachStatus.TARGET_PENDING : TeachStatus.TARGET_FAILED);
            target.setFailReason(failReason);
            exerciseMapper.insertTarget(target);
            results.add(new ExerciseVO.TargetResult(
                    target.getTargetId(), t.targetType(), t.classId(), t.studentId(),
                    success, failReason));
        }

        exerciseMapper.markPublished(exercise.getExerciseId(), teacherId, OffsetDateTime.now());
        return new ExerciseVO.PublishResult(exercise.getExerciseId(), results);
    }

    /** 分页列出练习。 */
    public List<ExerciseVO.ExerciseSummary> listExercises(long teacherId, int page, int size) {
        int offset = Math.max(0, (page - 1)) * size;
        return exerciseMapper.listExercises(teacherId, offset, size).stream()
                .map(this::toSummary)
                .toList();
    }

    public long countExercises(long teacherId) {
        return exerciseMapper.countExercises(teacherId);
    }

    /** 取练习详情（学生作答视角：含原文与标准答案条目，不含解释说明）。 */
    public ExerciseVO.ExerciseDetail getExercise(long exerciseId) {
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        var version = sampleMapper.findVersion(exercise.sampleVersionId());
        List<SampleVO.SampleItemVO> answerItems = sampleMapper.listItems(exercise.sampleVersionId()).stream()
                .map(r -> new SampleVO.SampleItemVO(
                        r.itemId(), r.itemType(), r.seqNo(), r.charStart(), r.charEnd(),
                        r.labelL1(), r.labelL2(), r.relType(), r.fromSeq(), r.toSeq(), null))
                .toList();
        return new ExerciseVO.ExerciseDetail(
                exercise.exerciseId(), exercise.title(),
                version == null ? null : version.textSnapshot(),
                version == null ? null : version.guideVersion(),
                exercise.openAt(), exercise.closeAt(), exercise.maxAttempts(),
                exercise.feedbackPolicy(), exercise.status(), answerItems);
    }

    /** 撤回发布：关闭入口，保留已提交作答。 */
    @Transactional
    public void withdraw(long exerciseId) {
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        exerciseMapper.updateExerciseStatus(exerciseId, TeachStatus.EXERCISE_WITHDRAWN);
    }

    private ExerciseVO.ExerciseSummary toSummary(ExerciseMapper.ExerciseRow r) {
        return new ExerciseVO.ExerciseSummary(
                r.exerciseId(), r.title(), r.openAt(), r.closeAt(),
                r.maxAttempts(), r.feedbackPolicy(), r.status());
    }
}
