package com.xilitai.teach;

import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 教学样例服务（D 域，UC-19）。
 *
 * <p>制作标准答案：新建样例（定稿复制 F / 自编 A）→ 切分命题、标注标签、建立关系 →
 * 填写解释说明 → 固化（置只读）。固化后样例可被练习引用。</p>
 */
@Service
public class SampleService {

    private final SampleMapper sampleMapper;

    public SampleService(SampleMapper sampleMapper) {
        this.sampleMapper = sampleMapper;
    }

    /** 新建样例（含首版与条目），返回样例 ID。 */
    @Transactional
    public long createSample(long teacherId, SampleRequest.CreateSample req) {
        SampleMapper.SampleEntity sample = new SampleMapper.SampleEntity();
        sample.setTitle(req.sampleName());
        sample.setCreatedBy(teacherId);
        sample.setSourceType(req.sourceType());
        sample.setSourceDocId(req.sourceDocId());
        sample.setStatus(TeachStatus.SAMPLE_DRAFT);
        sample.setLatestVersionNo(1);
        sampleMapper.insertSample(sample);

        SampleMapper.SampleVersionEntity version = new SampleMapper.SampleVersionEntity();
        version.setSampleId(sample.getSampleId());
        version.setVersionNo(1);
        version.setGuideVersion(req.guideVersion());
        version.setTextSnapshot(req.textSnapshot());
        version.setRefCount(0);
        sampleMapper.insertVersion(version);

        if (req.items() != null) {
            for (SampleRequest.SampleItem it : req.items()) {
                sampleMapper.insertItem(toEntity(version.getSampleVersionId(), it));
            }
        }
        return sample.getSampleId();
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

    /** 取样例详情（含最新版本与条目）。 */
    public SampleVO.SampleDetail getSample(long sampleId) {
        var sample = sampleMapper.findSample(sampleId);
        if (sample == null) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FOUND, "样例不存在");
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

    /** 固化样例版本：校验五项完整（原文、命题、关系、解释、指南版本），置只读。 */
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
        List<SampleMapper.SampleItemRow> items = sampleMapper.listItems(version.sampleVersionId());
        boolean hasProp = items.stream().anyMatch(i -> "P".equals(i.itemType()));
        boolean hasRel = items.stream().anyMatch(i -> "R".equals(i.itemType()));
        boolean hasExplanation = items.stream().anyMatch(i -> i.explanation() != null && !i.explanation().isBlank());
        boolean textOk = version.textSnapshot() != null && !version.textSnapshot().isBlank();
        boolean guideOk = guideVersion != null && !guideVersion.isBlank();

        if (!(textOk && hasProp && hasRel && hasExplanation && guideOk)) {
            throw new BusinessException(ErrorCode.SAMPLE_NOT_FROZEN,
                    "样例固化须具备原文、命题、关系、解释说明与指南版本五项内容");
        }
        sampleMapper.freezeVersion(version.sampleVersionId(), teacherId, java.time.OffsetDateTime.now());
        sampleMapper.updateSampleStatus(sampleId, TeachStatus.SAMPLE_SOLIDIFIED);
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
