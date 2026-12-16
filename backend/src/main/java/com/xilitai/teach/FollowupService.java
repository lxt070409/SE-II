package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 跟进练习服务（D 域，UC-23）。
 *
 * <p>依据学情薄弱点，为教师筛选「覆盖该薄弱点的本人已固化样例」，并据此生成
 * 派生练习草稿（source_exercise_id 指向原练习），写 tch_followup 形成
 * 「诊断—练习—再诊断」闭环。派生练习仅建成 DRAFT，由教师后续手动发布——
 * 对齐设计书 8.7「不自动发布」约束。</p>
 */
@Service
public class FollowupService {

    private static final String TYPE_LABEL = "L";
    private static final String TYPE_RELATION = "R";

    private final FollowupMapper followupMapper;
    private final ExerciseMapper exerciseMapper;
    private final SampleMapper sampleMapper;

    public FollowupService(FollowupMapper followupMapper,
                           ExerciseMapper exerciseMapper,
                           SampleMapper sampleMapper) {
        this.followupMapper = followupMapper;
        this.exerciseMapper = exerciseMapper;
        this.sampleMapper = sampleMapper;
    }

    /** 列出覆盖指定薄弱点的、教师本人已固化样例（候选）。 */
    public FollowupVO.CandidateList listCandidates(long teacherId, String weakPointType, String weakPointCode) {
        validateWeakPoint(weakPointType, weakPointCode);
        String l1 = null;
        String l2 = null;
        if (TYPE_LABEL.equals(weakPointType)) {
            String[] parts = splitLabelCode(weakPointCode);
            l1 = parts[0];
            l2 = parts[1];
        }
        List<FollowupVO.CandidateSample> items = followupMapper
                .listCandidateSamples(teacherId, weakPointType, weakPointCode, l1, l2)
                .stream()
                .map(r -> new FollowupVO.CandidateSample(
                        r.sampleId(), r.sampleVersionId(), r.title(),
                        r.guideVersion(), r.coverCount()))
                .toList();
        return new FollowupVO.CandidateList(items, items.size());
    }

    /** 发起跟进练习：生成派生练习草稿并写跟进记录。 */
    @Transactional
    public FollowupVO.FollowupResult create(long teacherId, FollowupRequest.Create req) {
        validateWeakPoint(req.weakPointType(), req.weakPointCode());

        // 原练习须存在且为本人发布
        var source = exerciseMapper.findExercise(req.sourceExerciseId());
        if (source == null) {
            throw new BusinessException(ErrorCode.EXERCISE_NOT_FOUND, "练习不存在");
        }
        if (source.publishedBy() == null || source.publishedBy() != teacherId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能基于本人发布的练习发起跟进");
        }

        // 样例版本须属于本人且已固化
        var version = sampleMapper.findVersion(req.sampleVersionId());
        if (version == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例版本不存在");
        }
        var sample = sampleMapper.findSample(version.sampleId());
        if (sample == null || sample.createdBy() != teacherId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能基于本人创建的样例发起跟进");
        }
        if (version.frozenAt() == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FROZEN, "样例未固化，不可用于跟进练习");
        }

        // 样例须确实覆盖该薄弱点
        String l1 = null;
        String l2 = null;
        if (TYPE_LABEL.equals(req.weakPointType())) {
            String[] parts = splitLabelCode(req.weakPointCode());
            l1 = parts[0];
            l2 = parts[1];
        }
        long cover = followupMapper.countCandidateItems(
                req.sampleVersionId(), req.weakPointType(), req.weakPointCode(), l1, l2);
        if (cover == 0) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "所选样例未覆盖该薄弱点");
        }

        // 时间窗：缺省继承原练习
        OffsetDateTime openAt = req.openAt() != null ? req.openAt() : source.openAt();
        OffsetDateTime closeAt = req.closeAt() != null ? req.closeAt() : source.closeAt();
        if (closeAt != null && openAt != null && !closeAt.isAfter(openAt)) {
            throw new BusinessException(ErrorCode.EXERCISE_WINDOW_INVALID, "截止时间须晚于开放时间");
        }

        int maxAttempts = req.maxAttempts() != null ? req.maxAttempts() : source.maxAttempts();
        if (maxAttempts < 1) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "可重作次数上限须不小于 1");
        }
        String policy = req.feedbackPolicy() != null ? req.feedbackPolicy() : source.feedbackPolicy();
        if (policy == null || !policy.matches("N[12]|S[12]|F[12]")) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "反馈策略须为 N1/N2/S1/S2/F1/F2");
        }

        // 生成派生练习草稿
        ExerciseMapper.ExerciseEntity exercise = new ExerciseMapper.ExerciseEntity();
        exercise.setSampleVersionId(req.sampleVersionId());
        exercise.setTitle(req.title().trim());
        exercise.setOpenAt(openAt);
        exercise.setCloseAt(closeAt);
        exercise.setMaxAttempts(maxAttempts);
        exercise.setFeedbackPolicy(policy);
        exercise.setStatus(TeachStatus.EXERCISE_DRAFT);
        exercise.setSourceExerciseId(req.sourceExerciseId());
        exercise.setCreatedBy(teacherId);
        exerciseMapper.insertExercise(exercise);

        // 写跟进记录
        FollowupMapper.FollowupEntity followup = new FollowupMapper.FollowupEntity();
        followup.setSourceExerciseId(req.sourceExerciseId());
        followup.setNewExerciseId(exercise.getExerciseId());
        followup.setWeakPointType(req.weakPointType());
        followup.setWeakPointCode(req.weakPointCode());
        followup.setTargetScope(req.targetScope());
        followup.setCreatedBy(teacherId);
        followupMapper.insertFollowup(followup);

        return new FollowupVO.FollowupResult(
                followup.getFollowupId(), req.sourceExerciseId(),
                exercise.getExerciseId(), req.weakPointType(), req.weakPointCode());
    }

    private void validateWeakPoint(String type, String code) {
        if (type == null || (!TYPE_LABEL.equals(type) && !TYPE_RELATION.equals(type))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "薄弱点类型须为 L 或 R");
        }
        if (code == null || code.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "薄弱点代码不能为空");
        }
    }

    /** 解析标签类薄弱点代码 "SM-C" → ["SM", "C"]；无二级时 ["SM", null]。 */
    private String[] splitLabelCode(String code) {
        String trimmed = code.trim();
        int dash = trimmed.indexOf('-');
        if (dash < 0) {
            return new String[]{trimmed, null};
        }
        return new String[]{trimmed.substring(0, dash), trimmed.substring(dash + 1)};
    }
}
