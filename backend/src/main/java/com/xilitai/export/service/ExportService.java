package com.xilitai.export.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenSampleContent;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.export.dto.ExportBatchRequest;
import com.xilitai.export.dto.ExportCreateRequest;
import com.xilitai.export.mapper.ExportMapper;
import com.xilitai.export.mapper.ExportMapper.ExportLogRow;
import com.xilitai.export.mapper.ExportMapper.ExportPartRow;
import com.xilitai.export.mapper.ExportMapper.FrozenDocRow;
import com.xilitai.export.vo.ExportPartVO;
import com.xilitai.export.vo.ExportRecordVO;
import com.xilitai.export.vo.ExportScopeSummaryVO;
import com.xilitai.export.vo.ExportTaskVO;
import com.xilitai.export.vo.QualityStatsVO;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * UC-17 导出成果（单文书 / 任务批量 / 统计报表导出）。
 *
 * <p>所有导出都先写一条 res_export_log 留痕（PENDING），生成成功转 DONE、失败转 FAILED；
 * 文件只从冻结快照（res_freeze_snapshot）派生。单文书导出与不超过阈值的批量导出同步生成并
 * 返回实际状态；超过阈值的批量导出在后台线程生成，接口立即返回 PENDING，客户端通过
 * export.get 轮询。单个 ZIP 超过 500MB 时按文书边界拆分为多个分片写入 res_export_part。</p>
 */
@Service
public class ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExportService.class);
    private static final Set<String> FORMATS = new LinkedHashSet<>(List.of("JSON", "XLSX", "SVG", "PNG", "JPG", "ZIP"));
    private static final Set<String> STAT_FORMATS = new LinkedHashSet<>(List.of("XLSX", "JSON", "ZIP"));
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm");
    private static final DateTimeFormatter ISO_LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final ObjectMapper STAT_JSON = new ObjectMapper().findAndRegisterModules()
            .enable(SerializationFeature.INDENT_OUTPUT);
    private static final int EXPIRE_DAYS = 7;
    private static final long MAX_PACKAGE_BYTES = 500L * 1024L * 1024L;

    private final ExportMapper exportMapper;
    private final DocumentMapper documentMapper;
    private final SecurityService securityService;
    private final AssignmentService assignmentService;
    private final FrozenSnapshotQueryService frozenSnapshotQueryService;
    private final ExportRenderer renderer;
    private final QualityStatService qualityStatService;
    private final String exportDir;
    private final int syncThreshold;
    private final ExecutorService batchExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "xilitai-export-batch");
        t.setDaemon(true);
        return t;
    });

    public ExportService(ExportMapper exportMapper, DocumentMapper documentMapper, SecurityService securityService,
                         AssignmentService assignmentService, FrozenSnapshotQueryService frozenSnapshotQueryService,
                         ExportRenderer renderer, QualityStatService qualityStatService,
                         @Value("${xilitai.storage.export-dir:./data/exports}") String exportDir,
                         @Value("${xilitai.export.sync-threshold:50}") int syncThreshold) {
        this.exportMapper = exportMapper;
        this.documentMapper = documentMapper;
        this.securityService = securityService;
        this.assignmentService = assignmentService;
        this.frozenSnapshotQueryService = frozenSnapshotQueryService;
        this.renderer = renderer;
        this.qualityStatService = qualityStatService;
        this.exportDir = exportDir;
        this.syncThreshold = syncThreshold > 0 ? syncThreshold : 50;
    }

    @PreDestroy
    public void shutdown() {
        batchExecutor.shutdownNow();
    }

    // ------------------------------------------------------------------ create document

    public ExportTaskVO create(AuthUserContext context, long docId, ExportCreateRequest request) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请选择导出格式");
        }
        List<String> formats = normalizeFormats(request.formats());
        String scope = request.scope() == null || request.scope().isBlank()
                ? "DOCUMENT" : request.scope().trim().toUpperCase(Locale.ROOT);
        if (!"DOCUMENT".equals(scope)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "单文书导出入口仅支持 DOCUMENT 范围，任务/报表范围请使用批量导出接口");
        }
        String customName = normalizeFileName(request.fileName());
        String guideInput = normalizeGuideVersion(request.guideVersion());

        DocumentRecord doc = documentMapper.findById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND, "文书不存在");
        }
        if ("ADJUDICATOR".equals(context.activeRole())) {
            assignmentService.requireActiveAssignment(doc.getTaskId(), docId, context.userId(), "ADJUDICATOR");
        }
        if (exportMapper.countFreeze(docId) == 0) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "文书尚未定稿冻结，不能导出");
        }
        FrozenDocRow frozen = exportMapper.findFrozenDoc(docId);
        if (frozen == null) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "文书尚未定稿冻结，不能导出");
        }
        if (guideInput != null && !guideInput.equals(frozen.guideVersion())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "指南版本与冻结版本不一致");
        }
        String guideVersion = frozen.guideVersion();

        LocalDateTime now = LocalDateTime.now();
        String base = customName != null ? sanitize(customName) : defaultBase(frozen, now);
        String extension = formats.size() == 1 ? formats.get(0).toLowerCase(Locale.ROOT) : "zip";
        String fileName = uniqueFileName(docId, base, extension, now);

        long exportId = insertExportRow(scope, frozen.taskId(), docId, formats, guideVersion, fileName, context.userId());
        String status = "FAILED";
        try {
            ExportRenderer.ExportData data = new ExportRenderer.ExportData(docId, frozen.taskId(), frozen.taskNo(),
                    frozen.caseNo(), frozen.docVersion(), frozen.guideVersion(), frozen.frozenAt(),
                    frozenSnapshotQueryService.load(docId));
            boolean includeDiagram = request.includeRelationDiagram() == null || request.includeRelationDiagram();
            byte[] bytes = render(formats, data, includeDiagram);
            Path dir = Paths.get(exportDir);
            Files.createDirectories(dir);
            Path file = dir.resolve(exportId + "_" + fileName);
            Files.write(file, bytes);
            LocalDateTime exportedAt = LocalDateTime.now();
            exportMapper.markDone(exportId, file.toString(), (long) bytes.length, sha256(bytes), exportedAt,
                    exportedAt.plusDays(EXPIRE_DAYS));
            status = "DONE";
        } catch (BusinessException e) {
            exportMapper.markFailed(exportId, truncate(e.getMessage(), 500));
            throw e;
        } catch (Exception e) {
            log.error("导出生成失败 exportId={} docId={}", exportId, docId, e);
            exportMapper.markFailed(exportId, truncate("导出生成失败：" + e.getMessage(), 500));
        }
        return new ExportTaskVO(exportId, docId, frozen.taskId(), scope, status, formats, fileName, now);
    }

    // ------------------------------------------------------------------ scope summary

    public ExportScopeSummaryVO scopeSummary(AuthUserContext context, Long docId, Long taskId,
                                             LocalDate from, LocalDate to) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        if ((docId == null) == (taskId == null)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "scope-summary 需要且只能指定 docId 或 taskId 之一");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "起始日期不能晚于截止日期");
        }
        if (docId != null) {
            DocumentRecord doc = documentMapper.findById(docId);
            if (doc == null) {
                throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND, "文书不存在");
            }
            if ("ADJUDICATOR".equals(context.activeRole())) {
                assignmentService.requireActiveAssignment(doc.getTaskId(), docId, context.userId(), "ADJUDICATOR");
            }
            if (exportMapper.countFreeze(docId) == 0) {
                throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "文书尚未定稿冻结，不能导出");
            }
        }
        if (taskId != null && exportMapper.countTask(taskId) == 0) {
            throw new BusinessException(ErrorCode.TASK_NOT_FOUND, "任务不存在");
        }
        Long adjudicatorId = "ADJUDICATOR".equals(context.activeRole()) ? context.userId() : null;
        LocalDateTime fromAt = from == null ? null : from.atStartOfDay();
        LocalDateTime toAt = to == null ? null : to.plusDays(1).atStartOfDay();
        List<FrozenDocRow> docs = docId != null
                ? java.util.Collections.singletonList(exportMapper.findFrozenDoc(docId))
                : safeList(exportMapper.listFrozenDocs(taskId, fromAt, toAt, adjudicatorId, null));
        int propositionCount = 0;
        int relationCount = 0;
        int docCount = 0;
        Set<String> guides = new LinkedHashSet<>();
        for (FrozenDocRow row : docs) {
            if (row == null) {
                continue;
            }
            FrozenSampleContent content = frozenSnapshotQueryService.load(row.docId());
            propositionCount += content.propositions().size();
            relationCount += content.relations().size();
            docCount++;
            if (row.guideVersion() != null) {
                guides.add(row.guideVersion());
            }
        }
        return new ExportScopeSummaryVO(taskId, docId, docCount, propositionCount, relationCount,
                propositionCount + relationCount, guides.size() == 1 ? guides.iterator().next() : null);
    }

    // ------------------------------------------------------------------ batch create

    public ExportTaskVO createBatch(AuthUserContext context, ExportBatchRequest request) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请提交导出请求");
        }
        String scope = request.scope() == null || request.scope().isBlank()
                ? "TASK" : request.scope().trim().toUpperCase(Locale.ROOT);
        if (!"TASK".equals(scope) && !"STAT".equals(scope)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "批量导出 scope 只能为 TASK 或 STAT");
        }
        List<String> formats = normalizeFormats(request.formats());
        String customName = normalizeFileName(request.fileName());
        String guideInput = normalizeGuideVersion(request.guideVersion());
        if ("STAT".equals(scope)) {
            for (String f : formats) {
                if (!STAT_FORMATS.contains(f)) {
                    throw new BusinessException(ErrorCode.VALIDATION_ERROR, "统计报表导出仅支持 XLSX、JSON 或 ZIP 格式");
                }
            }
            return createStatExport(context, request, formats, customName, guideInput);
        }
        if (request.taskId() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "TASK 范围导出必须指定任务");
        }
        if (exportMapper.countTask(request.taskId()) == 0) {
            throw new BusinessException(ErrorCode.TASK_NOT_FOUND, "任务不存在");
        }
        if (request.from() != null && request.to() != null && request.from().isAfter(request.to())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "起始日期不能晚于截止日期");
        }
        Long adjudicatorId = "ADJUDICATOR".equals(context.activeRole()) ? context.userId() : null;
        LocalDateTime fromAt = request.from() == null ? null : request.from().atStartOfDay();
        LocalDateTime toAt = request.to() == null ? null : request.to().plusDays(1).atStartOfDay();
        List<FrozenDocRow> docs = new ArrayList<>();
        for (FrozenDocRow row : safeList(exportMapper.listFrozenDocs(request.taskId(), fromAt, toAt, adjudicatorId, request.annotatorId()))) {
            if (row != null) {
                docs.add(row);
            }
        }
        if (docs.isEmpty()) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "该范围内没有已定稿冻结的文书，不能导出");
        }
        Set<String> guides = new LinkedHashSet<>();
        for (FrozenDocRow row : docs) {
            if (row.guideVersion() != null) {
                guides.add(row.guideVersion());
            }
        }
        if (guideInput != null && (guides.size() != 1 || !guides.contains(guideInput))) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "指南版本与冻结版本不一致");
        }
        String logGuide = guideInput != null ? guideInput : (guides.size() == 1 ? guides.iterator().next() : null);
        LocalDateTime now = LocalDateTime.now();
        String base = customName != null ? sanitize(customName)
                : "task" + request.taskId() + "_" + now.format(STAMP);
        String fileName = uniqueFileNameGlobal(base, "zip", now);
        long exportId = insertExportRow(scope, request.taskId(), null, formats, logGuide, fileName, context.userId());
        boolean includeDiagram = request.includeRelationDiagram() == null || request.includeRelationDiagram();
        String status;
        if (docs.size() > syncThreshold) {
            final List<FrozenDocRow> asyncDocs = List.copyOf(docs);
            batchExecutor.submit(() -> {
                try {
                    executeTaskBatch(exportId, fileName, request.taskId(), formats, includeDiagram, asyncDocs);
                } catch (Exception e) {
                    log.error("批量导出失败 exportId={}", exportId, e);
                    try {
                        exportMapper.markFailed(exportId, truncate("批量导出失败：" + e.getMessage(), 500));
                    } catch (Exception ignored) {
                        // 失败留痕异常仅记录日志
                    }
                }
            });
            status = "PENDING";
        } else {
            try {
                executeTaskBatch(exportId, fileName, request.taskId(), formats, includeDiagram, docs);
                status = "DONE";
            } catch (BusinessException e) {
                exportMapper.markFailed(exportId, truncate(e.getMessage(), 500));
                throw e;
            } catch (Exception e) {
                log.error("批量导出失败 exportId={}", exportId, e);
                exportMapper.markFailed(exportId, truncate("批量导出失败：" + e.getMessage(), 500));
                status = "FAILED";
            }
        }
        return new ExportTaskVO(exportId, null, request.taskId(), scope, status, formats, fileName, now);
    }

    private void executeTaskBatch(long exportId, String fileName, long taskId, List<String> formats,
                                  boolean includeDiagram, List<FrozenDocRow> docs) throws IOException {
        List<DocPackage> packages = new ArrayList<>();
        int index = 0;
        for (FrozenDocRow row : docs) {
            index++;
            ExportRenderer.ExportData data = new ExportRenderer.ExportData(row.docId(), row.taskId(), row.taskNo(),
                    row.caseNo(), row.docVersion(), row.guideVersion(), row.frozenAt(),
                    frozenSnapshotQueryService.load(row.docId()));
            Map<String, byte[]> artifacts = renderDocArtifacts(formats, data, includeDiagram);
            String caseNo = safeCaseNo(row.caseNo());
            String folder = String.format("%04d_doc%d%s", index, row.docId(), caseNo.isEmpty() ? "" : "_" + caseNo);
            long size = artifacts.values().stream().mapToLong(a -> (long) a.length).sum();
            Map<String, Object> manifestDoc = new LinkedHashMap<>();
            manifestDoc.put("docId", row.docId());
            manifestDoc.put("caseNo", row.caseNo());
            manifestDoc.put("docVersion", row.docVersion());
            manifestDoc.put("guideVersion", row.guideVersion());
            manifestDoc.put("frozenAt", row.frozenAt() == null ? null : row.frozenAt().format(ISO_LOCAL));
            manifestDoc.put("propositionCount", data.content().propositions().size());
            manifestDoc.put("relationCount", data.content().relations().size());
            manifestDoc.put("folder", folder);
            manifestDoc.put("files", new ArrayList<>(artifacts.keySet()));
            packages.add(new DocPackage(folder, artifacts, manifestDoc, size));
        }
        List<List<DocPackage>> groups = new ArrayList<>();
        List<DocPackage> current = new ArrayList<>();
        long currentSize = 0;
        for (DocPackage pkg : packages) {
            if (!current.isEmpty() && currentSize + pkg.size() > MAX_PACKAGE_BYTES) {
                groups.add(current);
                current = new ArrayList<>();
                currentSize = 0;
            }
            current.add(pkg);
            currentSize += pkg.size();
        }
        if (!current.isEmpty()) {
            groups.add(current);
        }
        Path dir = Paths.get(exportDir);
        Files.createDirectories(dir);
        String baseName = fileName.endsWith(".zip") ? fileName.substring(0, fileName.length() - 4) : fileName;
        List<ExportPartRow> parts = new ArrayList<>();
        long totalSize = 0;
        String firstPath = null;
        long firstSize = 0;
        String firstHash = null;
        for (int i = 0; i < groups.size(); i++) {
            int partNo = i + 1;
            Map<String, byte[]> entries = new LinkedHashMap<>();
            List<Map<String, Object>> docManifests = new ArrayList<>();
            for (DocPackage pkg : groups.get(i)) {
                for (Map.Entry<String, byte[]> e : pkg.artifacts.entrySet()) {
                    entries.put(pkg.folder + "/" + e.getKey(), e.getValue());
                }
                docManifests.add(pkg.manifestDoc);
            }
            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("exportId", exportId);
            manifest.put("taskId", taskId);
            manifest.put("partNo", partNo);
            manifest.put("partCount", groups.size());
            manifest.put("generatedAt", LocalDateTime.now().format(ISO_LOCAL));
            manifest.put("scope", "TASK");
            manifest.put("formats", formats);
            manifest.put("includeRelationDiagram", includeDiagram);
            manifest.put("docs", docManifests);
            entries.put("manifest.json", JSON.writeValueAsBytes(manifest));
            byte[] bytes = renderer.zip(entries);
            String partFileName = groups.size() == 1 ? fileName
                    : baseName + "_part" + String.format("%02d", partNo) + ".zip";
            Path file = dir.resolve(exportId + "_" + partFileName);
            Files.write(file, bytes);
            totalSize += bytes.length;
            String partHash = sha256(bytes);
            if (partNo == 1) {
                firstPath = file.toString();
                firstSize = bytes.length;
                firstHash = partHash;
            }
            Map<String, Object> partParam = new LinkedHashMap<>();
            partParam.put("exportId", exportId);
            partParam.put("partNo", partNo);
            partParam.put("fileName", partFileName);
            partParam.put("filePath", file.toString());
            partParam.put("fileSize", (long) bytes.length);
            partParam.put("sha256", partHash);
            exportMapper.insertExportPart(partParam);
        }
        LocalDateTime exportedAt = LocalDateTime.now();
        if (groups.size() == 1) {
            exportMapper.markDone(exportId, firstPath, firstSize, firstHash, exportedAt, exportedAt.plusDays(EXPIRE_DAYS));
        } else {
            exportMapper.markDone(exportId, null, totalSize, null, exportedAt, exportedAt.plusDays(EXPIRE_DAYS));
        }
    }

    private ExportTaskVO createStatExport(AuthUserContext context, ExportBatchRequest request, List<String> formats,
                                          String customName, String guideInput) {
        QualityStatsVO stats;
        if (request.reportId() != null) {
            stats = qualityStatService.getReport(context, request.reportId());
        } else {
            stats = qualityStatService.stats(context, request.taskId(), request.from(), request.to(),
                    request.dimension(), request.annotatorId());
        }
        LocalDateTime now = LocalDateTime.now();
        String base = customName != null ? sanitize(customName)
                : "quality-stats_" + stats.dimension() + "_" + now.format(STAMP);
        String extension = formats.size() == 1 && !"ZIP".equals(formats.get(0))
                ? formats.get(0).toLowerCase(Locale.ROOT) : "zip";
        String fileName = uniqueFileNameGlobal(base, extension, now);
        long exportId = insertExportRow("STAT", stats.taskId(), null, formats, guideInput, fileName, context.userId());
        String status = "FAILED";
        try {
            Map<String, byte[]> artifacts = new LinkedHashMap<>();
            for (String format : formats) {
                if ("XLSX".equals(format)) {
                    artifacts.put("quality-stats.xlsx", renderer.qualityXlsx(stats));
                } else if ("JSON".equals(format)) {
                    artifacts.put("quality-stats.json", STAT_JSON.writeValueAsBytes(stats));
                }
            }
            byte[] bytes;
            if (formats.size() == 1 && !"ZIP".equals(formats.get(0))) {
                bytes = artifacts.values().iterator().next();
            } else {
                Map<String, byte[]> entries = new LinkedHashMap<>();
                if (formats.contains("ZIP")) {
                    entries.put("quality-stats.xlsx", renderer.qualityXlsx(stats));
                    entries.put("quality-stats.json", STAT_JSON.writeValueAsBytes(stats));
                }
                entries.putAll(artifacts);
                bytes = renderer.zip(entries);
            }
            Path dir = Paths.get(exportDir);
            Files.createDirectories(dir);
            Path file = dir.resolve(exportId + "_" + fileName);
            Files.write(file, bytes);
            LocalDateTime exportedAt = LocalDateTime.now();
            exportMapper.markDone(exportId, file.toString(), (long) bytes.length, sha256(bytes), exportedAt,
                    exportedAt.plusDays(EXPIRE_DAYS));
            status = "DONE";
        } catch (BusinessException e) {
            exportMapper.markFailed(exportId, truncate(e.getMessage(), 500));
            throw e;
        } catch (Exception e) {
            log.error("统计报表导出失败 exportId={}", exportId, e);
            exportMapper.markFailed(exportId, truncate("统计报表导出失败：" + e.getMessage(), 500));
        }
        return new ExportTaskVO(exportId, null, stats.taskId(), "STAT", status, formats, fileName, now);
    }

    // ------------------------------------------------------------------ render

    private byte[] render(List<String> formats, ExportRenderer.ExportData data, boolean includeDiagram)
            throws IOException {
        Map<String, byte[]> artifacts = renderDocArtifacts(formats, data, includeDiagram);
        if (formats.size() == 1 && !"ZIP".equals(formats.get(0))) {
            return artifacts.values().iterator().next();
        }
        return renderer.zip(artifacts);
    }

    private Map<String, byte[]> renderDocArtifacts(List<String> formats, ExportRenderer.ExportData data,
                                                   boolean includeDiagram) throws IOException {
        Set<String> effective = new LinkedHashSet<>(formats);
        if (effective.contains("ZIP")) {
            effective.remove("ZIP");
            effective.addAll(FORMATS);
            effective.remove("ZIP");
        }
        Map<String, byte[]> artifacts = new LinkedHashMap<>();
        for (String format : FORMATS) {
            if (!effective.contains(format)) {
                continue;
            }
            switch (format) {
                case "JSON" -> artifacts.put("export.json", renderer.json(data));
                case "XLSX" -> artifacts.put("propositions.xlsx", renderer.xlsx(data));
                case "SVG" -> artifacts.put("argument-diagram.svg", renderer.svg(data, includeDiagram));
                case "PNG" -> artifacts.put("argument-diagram.png", renderer.png(data, includeDiagram));
                case "JPG" -> artifacts.put("argument-diagram.jpg", renderer.jpg(data, includeDiagram));
                default -> {
                    // ZIP 已展开为其他格式
                }
            }
        }
        return artifacts;
    }

    // ------------------------------------------------------------------ get

    public ExportRecordVO get(AuthUserContext context, long exportId) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        ExportLogRow row = exportMapper.findById(exportId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "导出记录不存在");
        }
        requireScope(context, row);
        return toRecord(row);
    }

    /** 下载导出文件：仅 DONE 可下载，带 Bearer 令牌访问。 */
    public Download download(AuthUserContext context, long exportId) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        ExportLogRow row = exportMapper.findById(exportId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "导出记录不存在");
        }
        requireScope(context, row);
        if (!"DONE".equals(row.status())) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "导出尚未完成，暂不可下载");
        }
        String path = row.filePath();
        String name = row.fileName();
        if (path == null) {
            List<ExportPartRow> parts = safeList(exportMapper.listParts(exportId));
            if (parts.size() == 1) {
                path = parts.get(0).filePath();
                name = parts.get(0).fileName();
            } else if (parts.size() > 1) {
                throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID,
                        "导出已拆分为多个分片，请通过 parts 列表中的分片链接下载");
            }
        }
        if (path == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "导出文件缺失");
        }
        try {
            return new Download(name, Files.readAllBytes(Paths.get(path)));
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "导出文件读取失败");
        }
    }

    /** 下载批量导出的某个分片。 */
    public Download downloadPart(AuthUserContext context, long exportId, int partNo) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        ExportLogRow row = exportMapper.findById(exportId);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "导出记录不存在");
        }
        requireScope(context, row);
        if (!"DONE".equals(row.status())) {
            throw new BusinessException(ErrorCode.ADJUDICATION_STATUS_INVALID, "导出尚未完成，暂不可下载");
        }
        ExportPartRow part = exportMapper.findPart(exportId, partNo);
        if (part == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "导出分片不存在");
        }
        try {
            return new Download(part.fileName(), Files.readAllBytes(Paths.get(part.filePath())));
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "导出文件读取失败");
        }
    }

    private void requireScope(AuthUserContext context, ExportLogRow row) {
        if (!"ADJUDICATOR".equals(context.activeRole())) {
            return;
        }
        if (row.docId() != null && row.taskId() != null) {
            assignmentService.requireActiveAssignment(row.taskId(), row.docId(), context.userId(), "ADJUDICATOR");
            return;
        }
        if (row.requestedBy() != null && row.requestedBy() != context.userId()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问他人的批量导出记录");
        }
    }

    private ExportRecordVO toRecord(ExportLogRow row) {
        List<String> formats = row.formats() == null || row.formats().isBlank()
                ? List.of() : List.of(row.formats().split(","));
        List<ExportPartVO> parts = new ArrayList<>();
        for (ExportPartRow part : safeList(exportMapper.listParts(row.exportId()))) {
            parts.add(new ExportPartVO(part.partNo(), part.fileName(), part.fileSize(), part.sha256(),
                    "/api/v1/exports/" + row.exportId() + "/parts/" + part.partNo()));
        }
        String fileUrl = "DONE".equals(row.status()) && row.filePath() != null
                ? "/api/v1/exports/" + row.exportId() + "/file" : null;
        return new ExportRecordVO(row.exportId(), row.docId(), row.taskId(), row.scope(), row.status(), formats,
                row.fileName(), fileUrl, row.fileSize(), row.sha256(), row.failureReason(), row.exportedAt(),
                row.expiresAt(), parts);
    }

    // ------------------------------------------------------------------ util

    private long insertExportRow(String scope, Long taskId, Long docId, List<String> formats, String guideVersion,
                                 String fileName, long requestedBy) {
        Map<String, Object> param = new LinkedHashMap<>();
        param.put("scope", scope);
        param.put("taskId", taskId);
        param.put("docId", docId);
        param.put("formats", String.join(",", formats));
        param.put("guideVersion", guideVersion);
        param.put("fileName", fileName);
        param.put("requestedBy", requestedBy);
        exportMapper.insertExport(param);
        return ((Number) param.get("exportId")).longValue();
    }

    private List<String> normalizeFormats(List<String> formats) {
        if (formats == null || formats.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请至少选择一种导出格式");
        }
        List<String> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String format : formats) {
            String value = format == null ? null : format.trim().toUpperCase(Locale.ROOT);
            if (value == null || !FORMATS.contains(value)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "不支持的导出格式：" + format);
            }
            if (!seen.add(value)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "导出格式不能重复：" + value);
            }
            result.add(value);
        }
        return result;
    }

    private static String normalizeFileName(String raw) {
        if (raw == null) {
            return null;
        }
        String name = raw.trim();
        if (name.isEmpty()) {
            return null;
        }
        if (name.length() > 200) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "文件名不能超过 200 个字符");
        }
        if (containsIllegalNameChar(name)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "文件名不能包含路径分隔符或控制字符");
        }
        return name;
    }

    private static String normalizeGuideVersion(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > 32) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "指南版本不能超过 32 个字符");
        }
        return value;
    }

    private static boolean containsIllegalNameChar(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c == '/' || c == '\\' || c < 0x20 || c == 0x7f) {
                return true;
            }
        }
        return false;
    }

    private static String sanitize(String raw) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '/' || c == '\\' || c < 0x20 || c == 0x7f) {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        String result = sb.toString().trim();
        return result.isEmpty() ? "导出" : result;
    }

    private static String safeCaseNo(String caseNo) {
        String value = caseNo == null ? "" : caseNo;
        value = value.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").trim();
        if (value.length() > 80) {
            value = value.substring(0, 80);
        }
        return value;
    }

    private static String sanitizeCaseNo(String caseNo) {
        String value = safeCaseNo(caseNo);
        return value.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "");
    }

    private static String defaultBase(FrozenDocRow row, LocalDateTime now) {
        String taskNo = row.taskNo() == null || row.taskNo().isBlank() ? "TASK-" + row.taskId() : row.taskNo();
        String caseNo = sanitizeCaseNo(row.caseNo());
        if (caseNo.isEmpty()) {
            caseNo = "DOC-" + row.docId();
        }
        String docVersion = row.docVersion() == null || row.docVersion().isBlank() ? "v1" : row.docVersion();
        return taskNo + "_" + caseNo + "_" + docVersion + "_" + now.format(STAMP);
    }

    private String uniqueFileName(long docId, String base, String extension, LocalDateTime now) {
        Path dir = Paths.get(exportDir);
        for (int i = 0; i < 100; i++) {
            String candidate = (i == 0 ? base : base + "_" + String.format("%02d", i)) + "." + extension;
            if (exportMapper.countByDocAndFileName(docId, candidate) == 0 && !Files.exists(dir.resolve(candidate))) {
                return candidate;
            }
        }
        return base + "_" + now.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")) + "." + extension;
    }

    private String uniqueFileNameGlobal(String base, String extension, LocalDateTime now) {
        Path dir = Paths.get(exportDir);
        for (int i = 0; i < 100; i++) {
            String candidate = (i == 0 ? base : base + "_" + String.format("%02d", i)) + "." + extension;
            if (exportMapper.countByFileName(candidate) == 0 && !Files.exists(dir.resolve(candidate))) {
                return candidate;
            }
        }
        return base + "_" + now.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS")) + "." + extension;
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(bytes);
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private record DocPackage(String folder, Map<String, byte[]> artifacts, Map<String, Object> manifestDoc, long size) {
    }

    public record Download(String fileName, byte[] bytes) {
    }
}
