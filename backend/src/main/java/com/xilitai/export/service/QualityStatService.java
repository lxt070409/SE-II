package com.xilitai.export.service;

import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.service.ComparisonService.AlignedRound;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.export.mapper.ExportMapper;
import com.xilitai.export.mapper.ExportMapper.FrozenDocRow;
import com.xilitai.export.vo.QualityStatItemVO;
import com.xilitai.export.vo.QualityStatsVO;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * UC-18 标注质量统计。
 *
 * <p>统计对象是已定稿冻结的文书；一致率 = 无分歧条目数 / 全部条目数（保留两位小数）。
 * 命题轮与关系轮分别由 {@link ComparisonService#buildRound} 的对齐结果求得；
 * 样本量小于 10 时百分比字段返回 null 且 comparable=false。</p>
 */
@Service
public class QualityStatService {

    public static final int MIN_COMPARABLE_SAMPLE = 10;

    private final ExportMapper exportMapper;
    private final AdjudicationMapper adjudicationMapper;
    private final ComparisonService comparisonService;
    private final SecurityService securityService;

    public QualityStatService(ExportMapper exportMapper, AdjudicationMapper adjudicationMapper,
                              ComparisonService comparisonService, SecurityService securityService) {
        this.exportMapper = exportMapper;
        this.adjudicationMapper = adjudicationMapper;
        this.comparisonService = comparisonService;
        this.securityService = securityService;
    }

    public QualityStatsVO stats(AuthUserContext context, Long taskId, LocalDate from, LocalDate to, String dimension) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        String dim = dimension == null || dimension.isBlank() ? "TASK" : dimension.trim().toUpperCase();
        if (!"DOC".equals(dim) && !"TASK".equals(dim) && !"ANNOTATOR".equals(dim)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "dimension 只能为 DOC、TASK 或 ANNOTATOR");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "起始日期不能晚于截止日期");
        }
        Long adjudicatorId = "ADJUDICATOR".equals(context.activeRole()) ? context.userId() : null;
        LocalDateTime fromAt = from == null ? null : from.atStartOfDay();
        LocalDateTime toAt = to == null ? null : to.plusDays(1).atStartOfDay();
        List<FrozenDocRow> docs = exportMapper.listFrozenDocs(taskId, fromAt, toAt, adjudicatorId);

        List<DocStat> docStats = new ArrayList<>();
        for (FrozenDocRow doc : docs) {
            DocStat stat = computeDoc(doc);
            if (stat != null) {
                docStats.add(stat);
            }
        }
        LocalDateTime computedAt = LocalDateTime.now();
        List<QualityStatItemVO> items = switch (dim) {
            case "DOC" -> docItems(docStats);
            case "ANNOTATOR" -> annotatorItems(docStats);
            default -> List.of(taskItem(docStats));
        };
        return new QualityStatsVO(dim, taskId, from, to, computedAt, items);
    }

    // ------------------------------------------------------------------ compute

    private DocStat computeDoc(FrozenDocRow doc) {
        List<SubmissionRow> subs = adjudicationMapper.listSubmissions(doc.docId());
        if (subs.isEmpty()) {
            return null;
        }
        AlignedRound r1 = comparisonService.buildRound(1, subs);
        AlignedRound r2 = comparisonService.buildRound(2, subs);
        int propTotal = r1.aligned().propositions().size();
        int propOk = (int) r1.aligned().propositions().stream().filter(i -> !i.conflict()).count();
        int relTotal = r2.aligned().relations().size();
        int relOk = (int) r2.aligned().relations().stream().filter(i -> !i.conflict()).count();
        int sample = propTotal + relTotal;
        boolean comparable = sample >= MIN_COMPARABLE_SAMPLE;

        Map<Long, AnnotatorStat> annotators = new LinkedHashMap<>();
        Map<Long, Long> propSubmissionByAnnotator = new LinkedHashMap<>();
        Map<Long, Long> relSubmissionByAnnotator = new LinkedHashMap<>();
        for (SubmissionRow row : subs) {
            annotators.computeIfAbsent(row.annotatorId(), k -> new AnnotatorStat());
            if ("PROPOSITION".equals(row.roundType())) {
                propSubmissionByAnnotator.put(row.annotatorId(), row.submissionId());
            } else if ("RELATION".equals(row.roundType())) {
                relSubmissionByAnnotator.put(row.annotatorId(), row.submissionId());
            }
        }
        for (Map.Entry<Long, AnnotatorStat> e : annotators.entrySet()) {
            long annotatorId = e.getKey();
            AnnotatorStat st = e.getValue();
            Long propVersion = propSubmissionByAnnotator.get(annotatorId);
            if (propVersion != null) {
                int ok = 0;
                for (var item : r1.aligned().propositions()) {
                    boolean present = item.forms().stream()
                            .anyMatch(f -> f.versionId() == propVersion && f.present());
                    if (present && !item.conflict()) {
                        ok++;
                    }
                }
                st.propOk = ok;
                st.propTotal = propTotal;
            }
            Long relVersion = relSubmissionByAnnotator.get(annotatorId);
            if (relVersion != null) {
                int ok = 0;
                for (var item : r2.aligned().relations()) {
                    boolean present = item.forms().stream()
                            .anyMatch(f -> f.versionId() == relVersion && f.present());
                    if (present && !item.conflict()) {
                        ok++;
                    }
                }
                st.relOk = ok;
                st.relTotal = relTotal;
            }
        }

        // 只写一次统计落库快照（res_quality_stat 只追加）
        try {
            if (exportMapper.countQualityStat(doc.docId()) == 0) {
                exportMapper.insertQualityStat(doc.taskId(), doc.docId(), propOk, propTotal, relOk, relTotal, sample);
            }
        } catch (Exception ignored) {
            // 统计落库失败不影响查询结果
        }

        return new DocStat(doc.docId(), doc.taskId(), propOk, propTotal, relOk, relTotal, sample, comparable,
                new ArrayList<>(annotators.keySet()), annotators);
    }

    private List<QualityStatItemVO> docItems(List<DocStat> docs) {
        List<QualityStatItemVO> items = new ArrayList<>();
        for (DocStat d : docs) {
            items.add(new QualityStatItemVO(d.docId, d.annotators, ratio(d.propOk, d.propTotal, d.comparable),
                    ratio(d.relOk, d.relTotal, d.comparable), ratio(d.propOk + d.relOk, d.sample, d.comparable),
                    d.sample, d.comparable));
        }
        return items;
    }

    private List<QualityStatItemVO> annotatorItems(List<DocStat> docs) {
        List<QualityStatItemVO> items = new ArrayList<>();
        for (DocStat d : docs) {
            for (Map.Entry<Long, AnnotatorStat> e : d.byAnnotator.entrySet()) {
                AnnotatorStat a = e.getValue();
                int sample = a.propTotal + a.relTotal;
                if (sample == 0) {
                    continue;
                }
                boolean comparable = sample >= MIN_COMPARABLE_SAMPLE;
                items.add(new QualityStatItemVO(d.docId, List.of(e.getKey()),
                        ratio(a.propOk, a.propTotal, comparable),
                        ratio(a.relOk, a.relTotal, comparable),
                        ratio(a.propOk + a.relOk, sample, comparable),
                        sample, comparable));
            }
        }
        return items;
    }

    private QualityStatItemVO taskItem(List<DocStat> docs) {
        int propOk = 0;
        int propTotal = 0;
        int relOk = 0;
        int relTotal = 0;
        Set<Long> annotators = new LinkedHashSet<>();
        for (DocStat d : docs) {
            propOk += d.propOk;
            propTotal += d.propTotal;
            relOk += d.relOk;
            relTotal += d.relTotal;
            annotators.addAll(d.annotators);
        }
        int sample = propTotal + relTotal;
        boolean comparable = sample >= MIN_COMPARABLE_SAMPLE;
        return new QualityStatItemVO(null, new ArrayList<>(annotators), ratio(propOk, propTotal, comparable),
                ratio(relOk, relTotal, comparable), ratio(propOk + relOk, sample, comparable), sample, comparable);
    }

    /** 一致率：0~1，四舍五入到两位小数；样本不足或分母为 0 时返回 null。 */
    private static Double ratio(int ok, int total, boolean comparable) {
        if (!comparable || total <= 0) {
            return null;
        }
        return Math.round(ok * 100.0 / total) / 100.0;
    }

    private record DocStat(long docId, long taskId, int propOk, int propTotal, int relOk, int relTotal,
                           int sample, boolean comparable, List<Long> annotators,
                           Map<Long, AnnotatorStat> byAnnotator) {
    }

    private static final class AnnotatorStat {
        private int propOk;
        private int propTotal;
        private int relOk;
        private int relTotal;
    }
}
