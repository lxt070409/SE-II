package com.xilitai.export.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper;
import com.xilitai.adjudication.mapper.AdjudicationMapper.DecisionRow;
import com.xilitai.adjudication.mapper.AdjudicationMapper.SubmissionRow;
import com.xilitai.adjudication.service.ComparisonService;
import com.xilitai.adjudication.service.ComparisonService.AlignedRound;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.export.mapper.ExportMapper;
import com.xilitai.export.mapper.ExportMapper.FrozenDocRow;
import com.xilitai.export.mapper.ExportMapper.QualityReportRow;
import com.xilitai.export.vo.QualityReportVO;
import com.xilitai.export.vo.QualityStatItemVO;
import com.xilitai.export.vo.QualityStatsVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * UC-18 标注质量统计。
 *
 * <p>统计对象是已定稿冻结的科研侧文书；一致率 = 无分歧条目数 / 全部条目数（保留两位小数）。
 * 样本量低于配置阈值（默认 5）时仍给出数值但 comparable=false，由界面提示样本不足。
 * 每次统计增量写入 res_quality_stat，并把统计结果快照归档到 res_quality_report（历史报表不被覆盖）。</p>
 */
@Service
public class QualityStatService {

    private static final Logger log = LoggerFactory.getLogger(QualityStatService.class);
    public static final int DEFAULT_THRESHOLD = 5;
    private static final String FROZEN = "FROZEN";

    private final ExportMapper exportMapper;
    private final AdjudicationMapper adjudicationMapper;
    private final ComparisonService comparisonService;
    private final SecurityService securityService;
    private final ObjectMapper objectMapper;
    private final int comparableThreshold;

    public QualityStatService(ExportMapper exportMapper, AdjudicationMapper adjudicationMapper,
                              ComparisonService comparisonService, SecurityService securityService,
                              ObjectMapper objectMapper,
                              @Value("${xilitai.quality.sample-threshold:5}") int comparableThreshold) {
        this.exportMapper = exportMapper;
        this.adjudicationMapper = adjudicationMapper;
        this.comparisonService = comparisonService;
        this.securityService = securityService;
        this.objectMapper = objectMapper;
        this.comparableThreshold = comparableThreshold > 0 ? comparableThreshold : DEFAULT_THRESHOLD;
    }

    public QualityStatsVO stats(AuthUserContext context, Long taskId, LocalDate from, LocalDate to, String dimension) {
        return stats(context, taskId, from, to, dimension, null);
    }

    public QualityStatsVO stats(AuthUserContext context, Long taskId, LocalDate from, LocalDate to,
                                String dimension, Long annotatorId) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        String dim = dimension == null || dimension.isBlank() ? "TASK" : dimension.trim().toUpperCase(Locale.ROOT);
        if (!"DOC".equals(dim) && !"TASK".equals(dim) && !"ANNOTATOR".equals(dim)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "dimension 只能为 DOC、TASK 或 ANNOTATOR");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "起始日期不能晚于截止日期");
        }
        Long adjudicatorId = "ADJUDICATOR".equals(context.activeRole()) ? context.userId() : null;
        LocalDateTime fromAt = from == null ? null : from.atStartOfDay();
        LocalDateTime toAt = to == null ? null : to.plusDays(1).atStartOfDay();
        List<FrozenDocRow> docs = exportMapper.listFrozenDocs(taskId, fromAt, toAt, adjudicatorId, annotatorId);
        if (docs == null) {
            docs = List.of();
        }

        List<DocStat> docStats = new ArrayList<>();
        for (FrozenDocRow doc : docs) {
            DocStat stat = computeDoc(doc, annotatorId);
            if (stat != null) {
                docStats.add(stat);
            }
        }
        LocalDateTime computedAt = LocalDateTime.now();
        List<QualityStatItemVO> items = switch (dim) {
            case "DOC" -> docItems(docStats);
            case "ANNOTATOR" -> annotatorItems(docStats, annotatorId);
            default -> List.of(taskItem(docStats));
        };
        int consistentDocs = (int) docStats.stream().filter(d -> d.completelyConsistent).count();
        QualityStatsVO snapshot = new QualityStatsVO(dim, taskId, from, to, annotatorId, computedAt, items,
                docStats.size(), consistentDocs, null, comparableThreshold);
        Long reportId = archiveReport(snapshot, context.userId());
        return new QualityStatsVO(dim, taskId, from, to, annotatorId, computedAt, items,
                docStats.size(), consistentDocs, reportId, comparableThreshold);
    }

    // ------------------------------------------------------------------ reports

    private Long archiveReport(QualityStatsVO stats, long generatedBy) {
        try {
            String snapshot = objectMapper.writeValueAsString(stats);
            Map<String, Object> param = new LinkedHashMap<>();
            param.put("dimension", stats.dimension());
            param.put("taskId", stats.taskId());
            param.put("fromDate", stats.from());
            param.put("toDate", stats.to());
            param.put("annotatorId", stats.annotatorId());
            param.put("statTime", stats.computedAt());
            param.put("frozenDocCount", stats.frozenDocCount());
            param.put("completelyConsistentDocCount", stats.completelyConsistentDocCount());
            param.put("metricSnapshot", snapshot);
            param.put("generatedBy", generatedBy);
            exportMapper.insertQualityReport(param);
            Object id = param.get("reportId");
            return id instanceof Number n ? n.longValue() : null;
        } catch (Exception e) {
            log.warn("质量统计报表归档失败 dimension={} taskId={}", stats.dimension(), stats.taskId(), e);
            return null;
        }
    }

    public PageVO<QualityReportVO> listReports(AuthUserContext context, Long taskId, LocalDate from, LocalDate to,
                                               String dimension, Long annotatorId, Integer page, Integer size) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        String dim = dimension == null || dimension.isBlank() ? null : dimension.trim().toUpperCase(Locale.ROOT);
        if (dim != null && !"DOC".equals(dim) && !"TASK".equals(dim) && !"ANNOTATOR".equals(dim)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "dimension 只能为 DOC、TASK 或 ANNOTATOR");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "起始日期不能晚于截止日期");
        }
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 20 : Math.min(size, 100);
        LocalDateTime fromAt = from == null ? null : from.atStartOfDay();
        LocalDateTime toAt = to == null ? null : to.plusDays(1).atStartOfDay();
        long total = exportMapper.countQualityReports(taskId, fromAt, toAt, dim, annotatorId);
        List<QualityReportRow> rows = exportMapper.listQualityReports(taskId, fromAt, toAt, dim, annotatorId,
                (p - 1) * s, s);
        List<QualityReportVO> items = new ArrayList<>();
        if (rows != null) {
            for (QualityReportRow row : rows) {
                items.add(new QualityReportVO(row.reportId(), row.dimension(), row.taskId(), row.fromDate(),
                        row.toDate(), row.annotatorId(), row.statTime(), row.frozenDocCount(),
                        row.completelyConsistentDocCount(), row.generatedBy()));
            }
        }
        return new PageVO<>(items, total, p, s);
    }

    public QualityStatsVO getReport(AuthUserContext context, long reportId) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        QualityReportRow row = exportMapper.findQualityReport(reportId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "统计报表不存在");
        }
        try {
            QualityStatsVO vo = objectMapper.readValue(row.metricSnapshot(), QualityStatsVO.class);
            return new QualityStatsVO(vo.dimension(), vo.taskId(), vo.from(), vo.to(), vo.annotatorId(),
                    vo.computedAt(), vo.items(), vo.frozenDocCount(), vo.completelyConsistentDocCount(),
                    row.reportId(), vo.comparableThreshold() > 0 ? vo.comparableThreshold() : comparableThreshold);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "统计报表快照解析失败");
        }
    }

    // ------------------------------------------------------------------ compute

    private DocStat computeDoc(FrozenDocRow doc, Long annotatorFilter) {
        List<SubmissionRow> subs = adjudicationMapper.listSubmissions(doc.docId());
        if (subs == null || subs.isEmpty()) {
            return null;
        }
        AlignedRound r1 = comparisonService.buildRound(1, subs);
        AlignedRound r2 = comparisonService.buildRound(2, subs);
        int propTotal = r1.aligned().propositions().size();
        int propOk = (int) r1.aligned().propositions().stream().filter(i -> !i.conflict()).count();
        int relTotal = r2.aligned().relations().size();
        int relOk = (int) r2.aligned().relations().stream().filter(i -> !i.conflict()).count();
        int sample = propTotal + relTotal;
        boolean comparable = sample >= comparableThreshold;
        Map<String, Integer> conflictByLabel = new LinkedHashMap<>();
        Set<String> propConflictKeys = new LinkedHashSet<>();
        for (var item : r1.aligned().propositions()) {
            if (!item.conflict()) {
                continue;
            }
            propConflictKeys.add(item.itemKey());
            Set<String> labels = new LinkedHashSet<>();
            for (var form : item.forms()) {
                if (form.present() && form.labelCode() != null && !form.labelCode().isBlank()) {
                    labels.add(firstLevel(form.labelCode()));
                }
            }
            for (String label : labels) {
                conflictByLabel.merge(label, 1, Integer::sum);
            }
        }
        Map<String, Integer> conflictByRelationType = new LinkedHashMap<>();
        Set<String> relConflictKeys = new LinkedHashSet<>();
        for (var item : r2.aligned().relations()) {
            if (!item.conflict()) {
                continue;
            }
            relConflictKeys.add(item.itemKey());
            Set<String> types = new LinkedHashSet<>();
            for (var form : item.forms()) {
                if (form.present() && form.relationType() != null && !form.relationType().isBlank()) {
                    types.add(form.relationType().trim().toUpperCase(Locale.ROOT));
                }
            }
            for (String type : types) {
                conflictByRelationType.merge(type, 1, Integer::sum);
            }
        }

        int totalConflicts = propConflictKeys.size() + relConflictKeys.size();
        int decidedConflicts = 0;
        List<DecisionRow> propDecisions = adjudicationMapper.listDecisions(doc.docId(), 1, "PROPOSITION");
        if (propDecisions != null) {
            for (DecisionRow d : propDecisions) {
                if (propConflictKeys.contains(d.itemKey())) {
                    decidedConflicts++;
                }
            }
        }
        List<DecisionRow> relDecisions = adjudicationMapper.listDecisions(doc.docId(), 2, "RELATION");
        if (relDecisions != null) {
            for (DecisionRow d : relDecisions) {
                if (relConflictKeys.contains(d.itemKey())) {
                    decidedConflicts++;
                }
            }
        }
        Double completionRate = totalConflicts == 0 ? 1.0 : ratio(decidedConflicts, totalConflicts);

        Map<Long, AnnotatorStat> annotators = new LinkedHashMap<>();
        Map<Long, Long> propSubmissionByAnnotator = new LinkedHashMap<>();
        Map<Long, Long> relSubmissionByAnnotator = new LinkedHashMap<>();
        LocalDateTime earliestSubmitted = null;
        for (SubmissionRow row : subs) {
            if (row.submittedAt() != null && (earliestSubmitted == null || row.submittedAt().isBefore(earliestSubmitted))) {
                earliestSubmitted = row.submittedAt();
            }
            if ("PROPOSITION".equals(row.roundType())) {
                propSubmissionByAnnotator.put(row.annotatorId(), row.submissionId());
            } else if ("RELATION".equals(row.roundType())) {
                relSubmissionByAnnotator.put(row.annotatorId(), row.submissionId());
            }
            if (annotatorFilter == null || annotatorFilter.equals(row.annotatorId())) {
                annotators.computeIfAbsent(row.annotatorId(), k -> new AnnotatorStat());
            }
        }
        Double averageProcessingMinutes = null;
        if (earliestSubmitted != null && doc.frozenAt() != null) {
            long seconds = Duration.between(earliestSubmitted, doc.frozenAt()).toSeconds();
            if (seconds < 0) {
                seconds = 0;
            }
            averageProcessingMinutes = Math.round(seconds / 60.0 * 100.0) / 100.0;
        }
        int propVersionCount = propSubmissionByAnnotator.size();
        int relVersionCount = relSubmissionByAnnotator.size();
        int submittedVersionCount = propVersionCount + relVersionCount;
        boolean completelyConsistent = propVersionCount >= 2 && relVersionCount >= 2
                && propOk == propTotal && relOk == relTotal;

        for (Map.Entry<Long, AnnotatorStat> e : annotators.entrySet()) {
            long annotatorId = e.getKey();
            AnnotatorStat st = e.getValue();
            Long propVersion = propSubmissionByAnnotator.get(annotatorId);
            if (propVersion != null) {
                int ok = 0;
                for (var item : r1.aligned().propositions()) {
                    boolean present = item.forms().stream()
                            .anyMatch(f -> f.versionId() == propVersion && f.present());
                    if (present) {
                        st.annotationCount++;
                        if (!item.conflict()) {
                            ok++;
                            st.adoptedCount++;
                        }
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
                    if (present) {
                        st.annotationCount++;
                        if (!item.conflict()) {
                            ok++;
                            st.adoptedCount++;
                        }
                    }
                }
                st.relOk = ok;
                st.relTotal = relTotal;
            }
        }

        // 每次统计都追加一条落库快照（res_quality_stat 只追加）；失败不影响查询结果
        try {
            exportMapper.insertQualityStat(doc.taskId(), doc.docId(), propOk, propTotal, relOk, relTotal, sample);
        } catch (Exception e) {
            log.warn("质量统计快照写入失败 docId={}", doc.docId(), e);
        }

        return new DocStat(doc.docId(), doc.taskId(), propOk, propTotal, relOk, relTotal, sample, comparable,
                submittedVersionCount, completelyConsistent, conflictByLabel, conflictByRelationType,
                new ArrayList<>(annotators.keySet()), annotators, decidedConflicts, totalConflicts,
                completionRate, averageProcessingMinutes);
    }

    private List<QualityStatItemVO> docItems(List<DocStat> docs) {
        List<QualityStatItemVO> items = new ArrayList<>();
        for (DocStat d : docs) {
            items.add(new QualityStatItemVO(d.docId, d.annotators, ratio(d.propOk, d.propTotal),
                    ratio(d.relOk, d.relTotal), ratio(d.propOk + d.relOk, d.sample),
                    d.sample, d.comparable, d.submittedVersionCount, d.completelyConsistent, FROZEN,
                    d.conflictByLabel, d.conflictByRelationType, null, null, null,
                    d.completionRate, d.averageProcessingMinutes));
        }
        return items;
    }

    private List<QualityStatItemVO> annotatorItems(List<DocStat> docs, Long annotatorFilter) {
        List<QualityStatItemVO> items = new ArrayList<>();
        for (DocStat d : docs) {
            for (Map.Entry<Long, AnnotatorStat> e : d.byAnnotator.entrySet()) {
                if (annotatorFilter != null && !annotatorFilter.equals(e.getKey())) {
                    continue;
                }
                AnnotatorStat a = e.getValue();
                int sample = a.propTotal + a.relTotal;
                if (sample == 0) {
                    continue;
                }
                boolean comparable = sample >= comparableThreshold;
                items.add(new QualityStatItemVO(d.docId, List.of(e.getKey()),
                        ratio(a.propOk, a.propTotal),
                        ratio(a.relOk, a.relTotal),
                        ratio(a.propOk + a.relOk, sample),
                        sample, comparable, d.submittedVersionCount, d.completelyConsistent, FROZEN,
                        null, null, a.annotationCount, a.adoptedCount,
                        adoptionRate(a.adoptedCount, a.annotationCount),
                        d.completionRate, d.averageProcessingMinutes));
            }
        }
        return items;
    }

    private QualityStatItemVO taskItem(List<DocStat> docs) {
        int propOk = 0;
        int propTotal = 0;
        int relOk = 0;
        int relTotal = 0;
        int submittedVersionCount = 0;
        boolean completelyConsistent = !docs.isEmpty();
        int decidedConflicts = 0;
        int totalConflicts = 0;
        double minutesSum = 0;
        int minutesCount = 0;
        Map<String, Integer> conflictByLabel = new LinkedHashMap<>();
        Map<String, Integer> conflictByRelationType = new LinkedHashMap<>();
        Set<Long> annotators = new LinkedHashSet<>();
        for (DocStat d : docs) {
            propOk += d.propOk;
            propTotal += d.propTotal;
            relOk += d.relOk;
            relTotal += d.relTotal;
            submittedVersionCount += d.submittedVersionCount;
            completelyConsistent = completelyConsistent && d.completelyConsistent;
            decidedConflicts += d.decidedConflicts;
            totalConflicts += d.totalConflicts;
            if (d.averageProcessingMinutes != null) {
                minutesSum += d.averageProcessingMinutes;
                minutesCount++;
            }
            d.conflictByLabel.forEach((k, v) -> conflictByLabel.merge(k, v, Integer::sum));
            d.conflictByRelationType.forEach((k, v) -> conflictByRelationType.merge(k, v, Integer::sum));
            annotators.addAll(d.annotators);
        }
        int sample = propTotal + relTotal;
        boolean comparable = sample >= comparableThreshold;
        Double completionRate = totalConflicts == 0 ? 1.0 : ratio(decidedConflicts, totalConflicts);
        Double avgMinutes = minutesCount == 0 ? null : Math.round(minutesSum / minutesCount * 100.0) / 100.0;
        return new QualityStatItemVO(null, new ArrayList<>(annotators), ratio(propOk, propTotal),
                ratio(relOk, relTotal), ratio(propOk + relOk, sample), sample, comparable,
                submittedVersionCount, completelyConsistent, FROZEN, conflictByLabel, conflictByRelationType,
                null, null, null, completionRate, avgMinutes);
    }

    /** 一致率：0~1，四舍五入到两位小数；分母为 0 时返回 null（低样本仍返回值，由 comparable 标记）。 */
    private static Double ratio(int ok, int total) {
        if (total <= 0) {
            return null;
        }
        return Math.round(ok * 100.0 / total) / 100.0;
    }

    private static Double adoptionRate(int adopted, int total) {
        if (total <= 0) {
            return null;
        }
        return Math.round(adopted * 100.0 / total) / 100.0;
    }

    private static String firstLevel(String labelCode) {
        String code = labelCode.trim().toUpperCase(Locale.ROOT);
        int dash = code.indexOf('-');
        return dash > 0 ? code.substring(0, dash) : code;
    }

    private record DocStat(long docId, long taskId, int propOk, int propTotal, int relOk, int relTotal,
                           int sample, boolean comparable, int submittedVersionCount,
                           boolean completelyConsistent, Map<String, Integer> conflictByLabel,
                           Map<String, Integer> conflictByRelationType,
                           List<Long> annotators, Map<Long, AnnotatorStat> byAnnotator,
                           int decidedConflicts, int totalConflicts,
                           Double completionRate, Double averageProcessingMinutes) {
    }

    private static final class AnnotatorStat {
        private int propOk;
        private int propTotal;
        private int relOk;
        private int relTotal;
        private int annotationCount;
        private int adoptedCount;
    }
}
