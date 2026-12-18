package com.xilitai.teach;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 教学样例服务（D 域，UC-19）。
 *
 * <p>制作标准答案：新建样例（定稿复制 F / 自编 A）→ 切分命题、标注标签、建立关系 →
 * 填写解释说明 → 固化（置只读）。固化后样例可被练习引用。</p>
 */
@Service
public class SampleService {

    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+");
    private static final int MIN_TEXT_LENGTH = 201;
    private static final int MIN_PROPOSITION_COUNT = 3;

    private final SampleMapper sampleMapper;
    private final FrozenSnapshotQueryService frozenSnapshotQueryService;

    public SampleService(SampleMapper sampleMapper, FrozenSnapshotQueryService frozenSnapshotQueryService) {
        this.sampleMapper = sampleMapper;
        this.frozenSnapshotQueryService = frozenSnapshotQueryService;
    }

    /** 新建样例（含首版与条目），返回样例 ID。 */
    @Transactional
    public long createSample(long teacherId, SampleRequest.CreateSample req) {
        return persistSample(teacherId, req.sampleName(), req.sourceType(), req.sourceDocId(),
                req.guideVersion(), req.textSnapshot(), req.items());
    }

    /**
     * 从已冻结科研文书派生标准答案草稿（FZ-10）：只读冻结快照与原文，复制命题/关系/指南版本，
     * 接收教师逐条填写的解释说明，生成教师名下 DRAFT 样例；不修改任何科研表。
     */
    @Transactional
    public long createSampleFromFreeze(long teacherId, SampleRequest.FromFreeze req) {
        if (req == null || req.docId() == null) {
            throw validation("来源文书不能为空");
        }
        FrozenSnapshotQueryService.FrozenSampleContent frozen = frozenSnapshotQueryService.load(req.docId());
        Map<String, String> explanations = new LinkedHashMap<>();
        if (req.explanations() != null) {
            for (SampleRequest.Explanation entry : req.explanations()) {
                if (entry == null || entry.itemType() == null || entry.seqNo() == null) {
                    throw validation("解释说明条目不能为空");
                }
                String key = entry.itemType() + ":" + entry.seqNo();
                if (explanations.containsKey(key)) {
                    throw validation("解释说明条目重复：" + key);
                }
                String text = entry.explanation() == null ? "" : entry.explanation().trim();
                if (text.isEmpty()) {
                    throw validation("解释说明不能为空：" + key);
                }
                explanations.put(key, text);
            }
        }
        Set<String> expected = new LinkedHashSet<>();
        for (FrozenSnapshotQueryService.FrozenProposition proposition : frozen.propositions()) {
            expected.add("P:" + proposition.seqNo());
        }
        for (FrozenSnapshotQueryService.FrozenRelation relation : frozen.relations()) {
            expected.add("R:" + relation.seqNo());
        }
        for (String key : explanations.keySet()) {
            if (!expected.contains(key)) {
                throw validation("存在冻结快照之外的条目：" + key);
            }
        }
        List<String> missing = expected.stream().filter(key -> !explanations.containsKey(key)).toList();
        if (!missing.isEmpty()) {
            throw validation("缺少解释说明的条目：" + String.join("、", missing));
        }
        List<SampleRequest.SampleItem> items = new ArrayList<>();
        for (FrozenSnapshotQueryService.FrozenProposition proposition : frozen.propositions()) {
            String labelCode = proposition.labelCode();
            String labelL1 = labelCode;
            String labelL2 = null;
            if (labelCode != null && labelCode.startsWith("GM-")) {
                labelL1 = "GM";
                labelL2 = labelCode;
            } else if (labelCode != null && labelCode.startsWith("SM-")) {
                labelL1 = "SM";
                labelL2 = labelCode;
            }
            items.add(new SampleRequest.SampleItem("P", proposition.seqNo(),
                    proposition.charStart(), proposition.charEnd(), labelL1, labelL2, null, null, null,
                    explanations.get("P:" + proposition.seqNo())));
        }
        for (FrozenSnapshotQueryService.FrozenRelation relation : frozen.relations()) {
            items.add(new SampleRequest.SampleItem("R", relation.seqNo(), null, null, null, null,
                    relation.relType(), relation.fromRef(), relation.toRef(),
                    explanations.get("R:" + relation.seqNo())));
        }
        return persistSample(teacherId, req.sampleName(), "F", req.docId(), frozen.guideVersion(),
                frozen.textSnapshot(), items);
    }

    private long persistSample(long teacherId, String sampleName, String sourceType, Long sourceDocId,
                               String guideVersion, String textSnapshot, List<SampleRequest.SampleItem> items) {
        SampleMapper.SampleEntity sample = new SampleMapper.SampleEntity();
        sample.setTitle(sampleName);
        sample.setCreatedBy(teacherId);
        sample.setSourceType(sourceType);
        sample.setSourceDocId(sourceDocId);
        sample.setStatus(TeachStatus.SAMPLE_DRAFT);
        sample.setLatestVersionNo(1);
        sampleMapper.insertSample(sample);

        SampleMapper.SampleVersionEntity version = new SampleMapper.SampleVersionEntity();
        version.setSampleId(sample.getSampleId());
        version.setVersionNo(1);
        version.setGuideVersion(guideVersion);
        version.setTextSnapshot(textSnapshot);
        version.setRefCount(0);
        sampleMapper.insertVersion(version);

        if (items != null) {
            for (SampleRequest.SampleItem it : items) {
                sampleMapper.insertItem(toEntity(version.getSampleVersionId(), it));
            }
        }
        return sample.getSampleId();
    }

    private static BusinessException validation(String message) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, message);
    }

    /** 分页列出样例摘要。 */
    public List<SampleVO.SampleSummary> listSamples(long teacherId, int page, int size) {
        int offset = Math.max(0, (page - 1)) * size;
        return sampleMapper.listSamples(teacherId, offset, size).stream()
                .map(r -> new SampleVO.SampleSummary(
                        r.sampleId(), r.title(), r.sourceType(),
                        r.status(), r.latestVersionNo()))
                .toList();
    }

    public long countSamples(long teacherId) {
        return sampleMapper.countSamples(teacherId);
    }

    /** 取样例详情（含最新版本与条目）；仅样例 owner 可查看。 */
    public SampleVO.SampleDetail getSample(long sampleId, long teacherId) {
        var sample = sampleMapper.findSample(sampleId);
        if (sample == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例不存在");
        }
        if (sample.createdBy() != teacherId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能查看本人创建的样例");
        }
        var version = sampleMapper.findLatestVersion(sampleId);
        if (version == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例版本不存在");
        }
        List<SampleVO.SampleItemVO> items = sampleMapper.listItems(version.sampleVersionId()).stream()
                .map(this::toVO)
                .toList();
        var versionDetail = new SampleVO.SampleVersionDetail(
                version.sampleVersionId(), version.versionNo(), version.guideVersion(),
                version.textSnapshot(), version.frozenAt() != null, version.frozenAt(),
                version.refCount(), items);
        return new SampleVO.SampleDetail(
                sample.sampleId(), sample.title(), sample.sourceType(),
                sample.status(), versionDetail);
    }

    /** 固化样例版本：校验表 8-3 五项完整，置只读并写入指南版本。 */
    @Transactional
    public void freezeSample(long sampleId, long teacherId, String guideVersion) {
        var sample = sampleMapper.findSample(sampleId);
        if (sample == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例不存在");
        }
        if (sample.createdBy() != teacherId) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "只能固化本人创建的样例");
        }
        var version = sampleMapper.findLatestVersion(sampleId);
        if (version == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例版本不存在");
        }
        if (version.frozenAt() != null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FROZEN, "样例版本已固化，不可重复固化");
        }
        List<SampleMapper.SampleItemRow> items = sampleMapper.listItems(version.sampleVersionId());
        List<String> issues = new ArrayList<>();

        // ① 原文快照：非空且长度 > 200 字
        String text = version.textSnapshot();
        if (text == null || text.isBlank()) {
            issues.add("原文快照不能为空，请补充或重新复制");
        } else if (text.length() < MIN_TEXT_LENGTH) {
            issues.add("原文快照须超过 200 字（当前 " + text.length() + " 字），请补充或重新复制");
        }

        List<SampleMapper.SampleItemRow> props = items.stream()
                .filter(i -> "P".equals(i.itemType()))
                .toList();
        List<SampleMapper.SampleItemRow> rels = items.stream()
                .filter(i -> "R".equals(i.itemType()))
                .toList();
        Set<Integer> propSeqNos = new LinkedHashSet<>();
        for (SampleMapper.SampleItemRow p : props) {
            propSeqNos.add(p.seqNo());
        }

        // ② 命题与标签：至少 3 条命题，全部有一级标签，GM 有二级
        List<String> propProblems = new ArrayList<>();
        if (props.size() < MIN_PROPOSITION_COUNT) {
            propProblems.add("至少 3 条命题（当前 " + props.size() + " 条）");
        }
        List<Integer> missingL1 = new ArrayList<>();
        List<Integer> missingGmL2 = new ArrayList<>();
        for (SampleMapper.SampleItemRow p : props) {
            if (p.labelL1() == null || p.labelL1().isBlank()) {
                missingL1.add(p.seqNo());
            } else if ("GM".equals(p.labelL1()) && (p.labelL2() == null || p.labelL2().isBlank())) {
                missingGmL2.add(p.seqNo());
            }
        }
        if (!missingL1.isEmpty()) {
            propProblems.add("缺一级标签的命题序号 " + missingL1);
        }
        if (!missingGmL2.isEmpty()) {
            propProblems.add("GM 缺二级标签的命题序号 " + missingGmL2);
        }
        if (!propProblems.isEmpty()) {
            issues.add("命题与标签：" + String.join("，", propProblems));
        }

        // ③ 关系：自编样例至少 1 条；定稿复制样例允许 0 条关系（对应冻结快照 0 关系）
        List<String> relProblems = new ArrayList<>();
        if (rels.isEmpty() && !"F".equalsIgnoreCase(sample.sourceType())) {
            relProblems.add("至少 1 条关系");
        }
        for (SampleMapper.SampleItemRow r : rels) {
            List<String> invalidEnds = new ArrayList<>();
            validateEndpoint(r.fromSeq(), "起点", propSeqNos, invalidEnds);
            validateEndpoint(r.toSeq(), "终点", propSeqNos, invalidEnds);
            if (!invalidEnds.isEmpty()) {
                relProblems.add("关系 #" + r.seqNo() + " " + String.join("、", invalidEnds));
            }
        }
        if (!relProblems.isEmpty()) {
            issues.add("关系：" + String.join("，", relProblems));
        }

        // ④ 解释说明：每条命题与关系均需非空
        List<String> missingPropExp = new ArrayList<>();
        List<String> missingRelExp = new ArrayList<>();
        for (SampleMapper.SampleItemRow p : props) {
            if (p.explanation() == null || p.explanation().isBlank()) {
                missingPropExp.add("#" + p.seqNo());
            }
        }
        for (SampleMapper.SampleItemRow r : rels) {
            if (r.explanation() == null || r.explanation().isBlank()) {
                missingRelExp.add("#" + r.seqNo());
            }
        }
        if (!missingPropExp.isEmpty() || !missingRelExp.isEmpty()) {
            List<String> parts = new ArrayList<>();
            if (!missingPropExp.isEmpty()) {
                parts.add("命题 " + missingPropExp);
            }
            if (!missingRelExp.isEmpty()) {
                parts.add("关系 " + missingRelExp);
            }
            issues.add("缺少解释说明的条目：" + String.join("，", parts));
        }

        // ⑤ 指南版本非空
        if (guideVersion == null || guideVersion.isBlank()) {
            issues.add("指南版本不能为空，请从下拉选择");
        }

        if (!issues.isEmpty()) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FROZEN, String.join("；", issues));
        }
        sampleMapper.freezeVersion(version.sampleVersionId(), guideVersion.trim(),
                teacherId, OffsetDateTime.now());
        sampleMapper.updateSampleStatus(sampleId, TeachStatus.SAMPLE_SOLIDIFIED);
    }

    private void validateEndpoint(String expression, String endName, Set<Integer> propSeqNos,
                                  List<String> invalidEnds) {
        if (expression == null || expression.isBlank()) {
            invalidEnds.add(endName + "为空");
            return;
        }
        Matcher matcher = NUMBER_PATTERN.matcher(expression);
        List<Integer> refs = new ArrayList<>();
        while (matcher.find()) {
            refs.add(Integer.parseInt(matcher.group()));
        }
        if (refs.isEmpty()) {
            invalidEnds.add(endName + "无效(" + expression + ")");
            return;
        }
        List<Integer> invalid = refs.stream().filter(seq -> !propSeqNos.contains(seq)).toList();
        if (!invalid.isEmpty()) {
            invalidEnds.add(endName + "无效(" + expression + "，不存在的命题序号 " + invalid + ")");
        }
    }

    private SampleMapper.SampleItemEntity toEntity(long versionId, SampleRequest.SampleItem it) {
        SampleMapper.SampleItemEntity e = new SampleMapper.SampleItemEntity();
        e.setSampleVersionId(versionId);
        e.setItemType(it.itemType());
        e.setSeqNo(it.seqNo());
        e.setCharStart(it.charStart());
        e.setCharEnd(it.charEnd());
        e.setLabelL1(it.labelL1());
        e.setLabelL2(it.labelL2());
        e.setRelType(it.relType());
        e.setFromSeq(it.fromSeq());
        e.setToSeq(it.toSeq());
        e.setExplanation(it.explanation());
        return e;
    }

    private SampleVO.SampleItemVO toVO(SampleMapper.SampleItemRow r) {
        return new SampleVO.SampleItemVO(
                r.itemId(), r.itemType(), r.seqNo(), r.charStart(), r.charEnd(),
                r.labelL1(), r.labelL2(), r.relType(), r.fromSeq(), r.toSeq(), r.explanation());
    }
}
