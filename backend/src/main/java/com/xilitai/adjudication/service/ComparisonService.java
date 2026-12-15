package com.xilitai.adjudication.service;

import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.vo.ComparisonFormVO;
import com.xilitai.adjudication.vo.ComparisonItemVO;
import com.xilitai.adjudication.vo.ComparisonSummaryVO;
import com.xilitai.adjudication.vo.ComparisonVO;
import com.xilitai.adjudication.vo.ComparisonVersionVO;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 多版本标注比对（UC-13，设计说明书 7.3 并排比对）。
 *
 * <p>比对只做条目对齐与分歧标记，不判定哪一版正确；裁定者据此逐条作出结论。</p>
 */
@Service
public class ComparisonService {

    private final AdjudicationMapper adjudicationMapper;
    private final DocumentMapper documentMapper;
    private final AssignmentService assignmentService;
    private final SecurityService securityService;

    public ComparisonService(AdjudicationMapper adjudicationMapper, DocumentMapper documentMapper,
                             AssignmentService assignmentService, SecurityService securityService) {
        this.adjudicationMapper = adjudicationMapper;
        this.documentMapper = documentMapper;
        this.assignmentService = assignmentService;
        this.securityService = securityService;
    }

    /** 一轮比对的内部结果，供裁定服务复用而不重复解析快照。 */
    public record AlignedRound(int round,
                               List<SubmissionRow> submissions,
                               List<ComparisonAligner.Input> inputs,
                               ComparisonAligner.Aligned aligned) {
    }

    /**
     * 多版本标注比对（operationId: adjudication.compare）。
     */
    public ComparisonVO compare(AuthUserContext context, long docId, Integer round, boolean includeUnchanged) {
        securityService.requireRole(context, "ADJUDICATOR");
        DocumentRecord doc = documentMapper.findById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        assignmentService.requireActiveAssignment(doc.getTaskId(), docId, context.userId(), "ADJUDICATOR");

        List<SubmissionRow> submissions = adjudicationMapper.listSubmissions(docId);
        int targetRound = resolveRound(round, submissions);
        AlignedRound alignedRound = buildRound(targetRound, submissions);

        List<ComparisonAligner.Item> items = targetRound == 1
                ? alignedRound.aligned().propositions()
                : alignedRound.aligned().relations();
        int conflictItems = (int) items.stream().filter(ComparisonAligner.Item::conflict).count();
        int propositionConflicts = (int) alignedRound.aligned().propositions().stream()
                .filter(ComparisonAligner.Item::conflict).count();
        int relationConflicts = (int) alignedRound.aligned().relations().stream()
                .filter(ComparisonAligner.Item::conflict).count();

        List<ComparisonItemVO> itemVOs = new ArrayList<>();
        for (ComparisonAligner.Item item : items) {
            if (!item.conflict() && !includeUnchanged) {
                continue;
            }
            List<ComparisonFormVO> forms = new ArrayList<>();
            for (ComparisonAligner.Form form : item.forms()) {
                forms.add(new ComparisonFormVO(form.versionId(), form.present(), form.text(), form.labelCode(),
                        form.relationType(), form.subjectKey(), form.objectKey()));
            }
            itemVOs.add(new ComparisonItemVO(item.itemKey(), item.itemType(), item.conflict(), forms));
        }

        List<ComparisonVersionVO> versions = new ArrayList<>();
        for (SubmissionRow row : alignedRound.submissions()) {
            versions.add(new ComparisonVersionVO(row.submissionId(), row.annotatorId(), row.annotatorName(),
                    targetRound, row.submittedAt()));
        }

        return new ComparisonVO(docId, doc.getCaseNo(), targetRound, versions, itemVOs,
                new ComparisonSummaryVO(items.size(), conflictItems, propositionConflicts, relationConflicts),
                LocalDateTime.now());
    }

    /**
     * 构建某一轮的对齐结果；round=1 取命题轮提交，round=2 取关系轮提交。
     *
     * <p>不校验角色与分配，调用方负责鉴权。</p>
     */
    public AlignedRound buildRound(int round, List<SubmissionRow> allSubmissions) {
        String roundType = round == 1 ? "PROPOSITION" : "RELATION";
        List<SubmissionRow> rows = new ArrayList<>();
        List<ComparisonAligner.Input> inputs = new ArrayList<>();
        for (SubmissionRow row : allSubmissions) {
            if (!roundType.equals(row.roundType())) {
                continue;
            }
            rows.add(row);
            inputs.add(new ComparisonAligner.Input(row.submissionId(), SnapshotParser.parse(row.snapshotJson())));
        }
        return new AlignedRound(round, rows, inputs, ComparisonAligner.align(inputs));
    }

    /**
     * 缺省取该文书最新轮次；显式指定的轮次若没有有效提交则视为状态冲突。
     */
    private int resolveRound(Integer round, List<SubmissionRow> submissions) {
        boolean hasProposition = submissions.stream().anyMatch(s -> "PROPOSITION".equals(s.roundType()));
        boolean hasRelation = submissions.stream().anyMatch(s -> "RELATION".equals(s.roundType()));
        if (round == null) {
            if (hasRelation) {
                return 2;
            }
            if (hasProposition) {
                return 1;
            }
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "该文书尚无有效提交快照，不可比对");
        }
        int value = round.intValue();
        if (value != 1 && value != 2) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "round 只能为 1（命题轮）或 2（关系轮）");
        }
        boolean has = value == 1 ? hasProposition : hasRelation;
        if (!has) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID,
                    value == 1 ? "命题轮尚无有效提交快照" : "关系轮尚无有效提交快照");
        }
        return value;
    }
}
