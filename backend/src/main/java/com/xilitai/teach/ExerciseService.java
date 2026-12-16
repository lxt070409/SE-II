package com.xilitai.teach;

import com.xilitai.classes.mapper.ClassMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.user.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 练习服务（D 域，UC-20 发布练习）。
 *
 * <p>教师把已固化样例配置为练习，指定对象（班级/学生）、时间窗与反馈策略后发布。</p>
 */
@Service
public class ExerciseService {

    private static final Set<String> FEEDBACK_POLICIES = Set.of("N1", "N2", "S1", "S2", "F1", "F2");

    private final ExerciseMapper exerciseMapper;
    private final SampleMapper sampleMapper;
    private final ClassMapper classMapper;
    private final UserMapper userMapper;

    public ExerciseService(ExerciseMapper exerciseMapper,
                           SampleMapper sampleMapper,
                           ClassMapper classMapper,
                           UserMapper userMapper) {
        this.exerciseMapper = exerciseMapper;
        this.sampleMapper = sampleMapper;
        this.classMapper = classMapper;
        this.userMapper = userMapper;
    }

    /** 发布练习：校验样例已固化且归属本人、时间窗有效，逐对象执行并返回 succeeded/failed。 */
    @Transactional
    public ExerciseVO.PublishResult publishExercise(long teacherId, ExerciseRequest.PublishExercise req) {
        if (req.title() == null || req.title().isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "练习标题不能为空");
        }
        if (req.title().length() > 128) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "练习标题长度不能超过 128 个字符");
        }
        validateFrozenOwnSample(teacherId, req.sampleVersionId());
        if (req.closeAt() != null && req.openAt() != null && !req.closeAt().isAfter(req.openAt())) {
            throw new BusinessException(ErrorCode.EXERCISE_WINDOW_INVALID, "截止时间须晚于开放时间");
        }

        String policy = req.feedbackPolicy() == null ? "N1" : req.feedbackPolicy();
        if (!FEEDBACK_POLICIES.contains(policy)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "反馈策略须为 N1/N2/S1/S2/F1/F2");
        }
        ExerciseMapper.ExerciseEntity exercise = new ExerciseMapper.ExerciseEntity();
        exercise.setSampleVersionId(req.sampleVersionId());
        exercise.setTitle(req.title().trim());
        exercise.setOpenAt(req.openAt());
        exercise.setCloseAt(req.closeAt());
        exercise.setMaxAttempts(req.maxAttempts() == null ? 1 : req.maxAttempts());
        exercise.setFeedbackPolicy(policy);
        exercise.setStatus(TeachStatus.EXERCISE_DRAFT);
        exercise.setCreatedBy(teacherId);
        exerciseMapper.insertExercise(exercise);

        return publishTargets(teacherId, exercise.getExerciseId(), req.targets());
    }

    /** 发布已存在的草稿：仅创建人可发布，且草稿状态、样例固化、时间窗须仍有效。 */
    @Transactional
    public ExerciseVO.PublishResult publishDraft(long teacherId, long exerciseId,
                                                 ExerciseRequest.PublishDraft req) {
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        if (exercise.createdBy() == null || exercise.createdBy() != teacherId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能发布本人的练习草稿");
        }
        if (!TeachStatus.EXERCISE_DRAFT.equals(exercise.status())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "仅草稿状态的练习可发布");
        }
        validateFrozenOwnSample(teacherId, exercise.sampleVersionId());
        if (exercise.openAt() == null || exercise.closeAt() == null
                || !exercise.closeAt().isAfter(exercise.openAt())) {
            throw new BusinessException(ErrorCode.EXERCISE_WINDOW_INVALID, "截止时间须晚于开放时间");
        }
        return publishTargets(teacherId, exerciseId, req.targets());
    }

    /** 校验样例版本存在、归属教师且已固化；不满足时抛出业务异常。 */
    private void validateFrozenOwnSample(long teacherId, long sampleVersionId) {
        var version = sampleMapper.findVersion(sampleVersionId);
        if (version == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例版本不存在");
        }
        var sample = sampleMapper.findSample(version.sampleId());
        if (sample == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例不存在");
        }
        if (sample.createdBy() != teacherId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能发布本人创建的样例");
        }
        if (version.frozenAt() == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FROZEN, "样例未固化，不可发布");
        }
    }

    /** 逐对象校验并写入发布对象，随后写入发布人/时间并置为已发布。 */
    private ExerciseVO.PublishResult publishTargets(long teacherId, long exerciseId,
                                                    List<ExerciseRequest.Target> targets) {
        if (targets == null || targets.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "发布对象不能为空");
        }
        List<ExerciseVO.TargetResult> succeeded = new ArrayList<>();
        List<ExerciseVO.TargetResult> failed = new ArrayList<>();
        Set<String> seenTargets = new HashSet<>();
        for (ExerciseRequest.Target t : targets) {
            String failReason = validateTarget(teacherId, t, seenTargets);
            boolean success = failReason == null;
            ExerciseMapper.TargetEntity target = new ExerciseMapper.TargetEntity();
            target.setExerciseId(exerciseId);
            target.setTargetType(t.targetType());
            target.setClassId(t.classId());
            target.setStudentId(t.studentId());
            target.setStatus(success ? TeachStatus.TARGET_PENDING : TeachStatus.TARGET_FAILED);
            target.setFailReason(failReason);
            exerciseMapper.insertTarget(target);
            ExerciseVO.TargetResult result = new ExerciseVO.TargetResult(
                    target.getTargetId(), t.targetType(), t.classId(), t.studentId(), failReason);
            if (success) {
                succeeded.add(result);
            } else {
                failed.add(result);
            }
        }

        exerciseMapper.markPublished(exerciseId, teacherId, OffsetDateTime.now());
        return new ExerciseVO.PublishResult(exerciseId, succeeded, failed);
    }

    /** 校验单个发布对象，返回 null 表示成功，否则返回失败原因。 */
    private String validateTarget(long teacherId, ExerciseRequest.Target t, Set<String> seenTargets) {
        if (t == null || t.targetType() == null || (!"C".equals(t.targetType()) && !"S".equals(t.targetType()))) {
            return "对象类型无效";
        }
        if ("C".equals(t.targetType())) {
            if (t.classId() == null) {
                return "班级未指定";
            }
            if (!seenTargets.add("C:" + t.classId())) {
                return "同一练习重复发布";
            }
            var classInfo = classMapper.findById(t.classId());
            if (classInfo == null) {
                return "班级不存在";
            }
            if (!Objects.equals(classInfo.getTeacherId(), teacherId)) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "只能向本人任课班级发布");
            }
            return null;
        }

        if (t.studentId() == null) {
            return "学生未指定";
        }
        if (!seenTargets.add("S:" + t.studentId())) {
            return "同一练习重复发布";
        }
        var user = userMapper.findById(t.studentId());
        if (user == null) {
            return "学生不存在";
        }
        if (!"ACTIVE".equals(user.getStatus())) {
            return "账号停用";
        }
        if (userMapper.countActiveRole(t.studentId(), "STUDENT") == 0) {
            return "非学生账号";
        }
        if (exerciseMapper.countActiveMembershipInTeacherClass(t.studentId(), teacherId) == 0) {
            if (exerciseMapper.countAnyMembershipInTeacherClass(t.studentId(), teacherId) > 0) {
                return "学生已离班";
            }
            return "学生不在本人班级";
        }
        return null;
    }

    /** 分页列出教师本人创建的草稿与发布的练习。 */
    public List<ExerciseVO.ExerciseSummary> listExercises(long teacherId, int page, int size) {
        int offset = Math.max(0, (page - 1)) * size;
        return exerciseMapper.listExercises(teacherId, offset, size).stream()
                .map(this::toSummary)
                .toList();
    }

    public long countExercises(long teacherId) {
        return exerciseMapper.countExercises(teacherId);
    }

    /** 分页列出学生可作答的练习（已发布、未撤回且 target 含本人）。 */
    public List<ExerciseVO.ExerciseSummary> listExercisesForStudent(long studentId, int page, int size) {
        int offset = Math.max(0, (page - 1)) * size;
        return exerciseMapper.listExercisesForStudent(studentId, offset, size).stream()
                .map(this::toSummary)
                .toList();
    }

    public long countExercisesForStudent(long studentId) {
        return exerciseMapper.countExercisesForStudent(studentId);
    }

    /** 取练习详情：教师可查看本人草稿或本人发布的练习；学生须在发布对象内且练习已发布未撤回。 */
    public ExerciseVO.ExerciseDetail getExercise(long exerciseId, long userId, String activeRole) {
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        boolean includeExplanation;
        if ("TEACHER".equals(activeRole)) {
            boolean ownDraft = TeachStatus.EXERCISE_DRAFT.equals(exercise.status())
                    && exercise.createdBy() != null && exercise.createdBy() == userId;
            boolean ownPublished = !TeachStatus.EXERCISE_DRAFT.equals(exercise.status())
                    && exercise.publishedBy() != null && exercise.publishedBy() == userId;
            if (!ownDraft && !ownPublished) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "只能查看本人发布的练习");
            }
            includeExplanation = true;
        } else if ("STUDENT".equals(activeRole)) {
            if (exerciseMapper.countAccessibleTargetsForStudent(exerciseId, userId) == 0) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "该练习未发布给当前学生");
            }
            if (!TeachStatus.EXERCISE_PUBLISHED.equals(exercise.status())) {
                throw new BusinessException(ErrorCode.EXERCISE_NOT_PUBLISHED, "练习未发布或已撤回");
            }
            includeExplanation = false;
        } else {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }

        var version = sampleMapper.findVersion(exercise.sampleVersionId());
        List<SampleVO.SampleItemVO> answerItems = sampleMapper.listItems(exercise.sampleVersionId()).stream()
                .map(r -> new SampleVO.SampleItemVO(
                        r.itemId(), r.itemType(), r.seqNo(), r.charStart(), r.charEnd(),
                        r.labelL1(), r.labelL2(), r.relType(), r.fromSeq(), r.toSeq(),
                        includeExplanation ? r.explanation() : null))
                .toList();
        return new ExerciseVO.ExerciseDetail(
                exercise.exerciseId(), exercise.title(),
                version == null ? null : version.textSnapshot(),
                version == null ? null : version.guideVersion(),
                exercise.openAt(), exercise.closeAt(), exercise.maxAttempts(),
                exercise.feedbackPolicy(), exercise.status(), answerItems);
    }

    /** 撤回发布：仅发布人可撤回，关闭入口并保留已提交作答。 */
    @Transactional
    public void withdraw(long exerciseId, long teacherId) {
        var exercise = exerciseMapper.findExercise(exerciseId);
        if (exercise == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        if (exercise.publishedBy() == null || exercise.publishedBy() != teacherId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能撤回本人发布的练习");
        }
        if (TeachStatus.EXERCISE_WITHDRAWN.equals(exercise.status())) {
            return;
        }
        if (!TeachStatus.EXERCISE_PUBLISHED.equals(exercise.status())) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_PUBLISHED, "仅已发布练习可撤回");
        }
        exerciseMapper.updateExerciseStatus(exerciseId, TeachStatus.EXERCISE_WITHDRAWN);
    }

    private ExerciseVO.ExerciseSummary toSummary(ExerciseMapper.ExerciseRow r) {
        return new ExerciseVO.ExerciseSummary(
                r.exerciseId(), r.title(), r.openAt(), r.closeAt(),
                r.maxAttempts(), r.feedbackPolicy(), r.status());
    }
}
