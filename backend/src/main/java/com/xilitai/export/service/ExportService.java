package com.xilitai.export.service;

import com.xilitai.adjudication.service.FrozenSnapshotQueryService;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenSampleContent;
import com.xilitai.common.security.AuthUserContext;
import com.xilitai.common.security.SecurityService;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.export.dto.ExportCreateRequest;
import com.xilitai.export.mapper.ExportMapper;
import com.xilitai.export.mapper.ExportMapper.ExportLogRow;
import com.xilitai.export.mapper.ExportMapper.FrozenDocRow;
import com.xilitai.export.vo.ExportRecordVO;
import com.xilitai.export.vo.ExportTaskVO;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.service.AssignmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * UC-17 导出成果。
 *
 * <p>export.create 校验权限、冻结状态与格式后写一条 PENDING 留痕并同步生成产物；
 * 产物生成成功即转 DONE（客户端下次 export.get 可见），失败转 FAILED 并记录原因。
 * 导出记录只追加，不提供修改/删除入口。</p>
 */
@Service
public class ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExportService.class);
    private static final Set<String> FORMATS = new LinkedHashSet<>(List.of("JSON", "XLSX", "SVG", "PNG", "JPG", "ZIP"));
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm");
    private static final int EXPIRE_DAYS = 7;

    private final ExportMapper exportMapper;
    private final DocumentMapper documentMapper;
    private final SecurityService securityService;
    private final AssignmentService assignmentService;
    private final FrozenSnapshotQueryService frozenSnapshotQueryService;
    private final ExportRenderer renderer;
    private final String exportDir;

    public ExportService(ExportMapper exportMapper, DocumentMapper documentMapper, SecurityService securityService,
                         AssignmentService assignmentService, FrozenSnapshotQueryService frozenSnapshotQueryService,
                         ExportRenderer renderer,
                         @Value("${xilitai.storage.export-dir:./data/exports}") String exportDir) {
        this.exportMapper = exportMapper;
        this.documentMapper = documentMapper;
        this.securityService = securityService;
        this.assignmentService = assignmentService;
        this.frozenSnapshotQueryService = frozenSnapshotQueryService;
        this.renderer = renderer;
        this.exportDir = exportDir;
    }

    // ------------------------------------------------------------------ create

    public ExportTaskVO create(AuthUserContext context, long docId, ExportCreateRequest request) {
        securityService.requireAnyRole(context, "ADMIN", "ADJUDICATOR");
        if (request == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "请选择导出格式");
        }
        List<String> formats = normalizeFormats(request.formats());
        String scope = request.scope() == null || request.scope().isBlank() ? "DOCUMENT" : request.scope();
        if (!"DOCUMENT".equals(scope)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "当前仅支持 DOCUMENT 范围的单文书导出");
        }
        String customName = request.fileName() == null ? null : request.fileName().trim();
        if (customName != null && customName.isEmpty()) {
            customName = null;
        }
        if (customName != null) {
            if (customName.length() > 200) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "文件名不能超过 200 个字符");
            }
            if (containsIllegalNameChar(customName)) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "文件名不能包含路径分隔符或控制字符");
            }
        }
        String guideInput = request.guideVersion() == null ? null : request.guideVersion().trim();
        if (guideInput != null && guideInput.length() > 32) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "指南版本不能超过 32 个字符");
        }
        if (guideInput != null && guideInput.isEmpty()) {
            guideInput = null;
        }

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

        Map<String, Object> param = new LinkedHashMap<>();
        param.put("scope", scope);
        param.put("taskId", frozen.taskId());
        param.put("docId", docId);
        param.put("formats", String.join(",", formats));
        param.put("guideVersion", guideVersion);
        param.put("fileName", fileName);
        param.put("requestedBy", context.userId());
        exportMapper.insertExport(param);
        long exportId = ((Number) param.get("exportId")).longValue();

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
        } catch (BusinessException e) {
            exportMapper.markFailed(exportId, truncate(e.getMessage(), 500));
            throw e;
        } catch (Exception e) {
            log.error("导出生成失败 exportId={} docId={}", exportId, docId, e);
            exportMapper.markFailed(exportId, truncate("导出生成失败：" + e.getMessage(), 500));
        }
        return new ExportTaskVO(exportId, docId, "PENDING", formats, fileName, now);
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

    private static String sanitizeCaseNo(String caseNo) {
        String value = caseNo == null ? "" : caseNo;
        value = value.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "").trim();
        if (value.length() > 80) {
            value = value.substring(0, 80);
        }
        return value;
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

    // ------------------------------------------------------------------ render

    private byte[] render(List<String> formats, ExportRenderer.ExportData data, boolean includeDiagram)
            throws IOException {
        Map<String, byte[]> artifacts = new LinkedHashMap<>();
        for (String format : formats) {
            switch (format) {
                case "JSON" -> artifacts.put("export.json", renderer.json(data));
                case "XLSX" -> artifacts.put("propositions.xlsx", renderer.xlsx(data));
                case "SVG" -> artifacts.put("argument-diagram.svg", renderer.svg(data, includeDiagram));
                case "PNG" -> artifacts.put("argument-diagram.png", renderer.png(data, includeDiagram));
                case "JPG" -> artifacts.put("argument-diagram.jpg", renderer.jpg(data, includeDiagram));
                default -> {
                    // ZIP 在下面打包处理
                }
            }
        }
        if (formats.size() == 1 && !"ZIP".equals(formats.get(0))) {
            return artifacts.values().iterator().next();
        }
        boolean fullZip = formats.contains("ZIP");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        if (fullZip) {
            entries.put("export.json", renderer.json(data));
            entries.put("propositions.xlsx", renderer.xlsx(data));
            if (includeDiagram) {
                entries.put("argument-diagram.svg", renderer.svg(data, true));
                entries.put("argument-diagram.png", renderer.png(data, true));
                entries.put("argument-diagram.jpg", renderer.jpg(data, true));
            }
        }
        entries.putAll(artifacts);
        return renderer.zip(entries);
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
        if (row.filePath() == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "导出文件缺失");
        }
        try {
            byte[] bytes = Files.readAllBytes(Paths.get(row.filePath()));
            return new Download(row.fileName(), bytes);
        } catch (IOException e) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "导出文件读取失败");
        }
    }

    private void requireScope(AuthUserContext context, ExportLogRow row) {
        if ("ADJUDICATOR".equals(context.activeRole()) && row.docId() != null && row.taskId() != null) {
            assignmentService.requireActiveAssignment(row.taskId(), row.docId(), context.userId(), "ADJUDICATOR");
        }
    }

    private ExportRecordVO toRecord(ExportLogRow row) {
        List<String> formats = row.formats() == null || row.formats().isBlank()
                ? List.of() : List.of(row.formats().split(","));
        String fileUrl = "DONE".equals(row.status()) ? "/api/v1/exports/" + row.exportId() + "/file" : null;
        return new ExportRecordVO(row.exportId(), row.docId() == null ? 0L : row.docId(), row.status(), formats,
                row.fileName(), fileUrl, row.fileSize(), row.sha256(), row.failureReason(), row.exportedAt(),
                row.expiresAt());
    }

    // ------------------------------------------------------------------ util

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

    public record Download(String fileName, byte[] bytes) {
    }
}
