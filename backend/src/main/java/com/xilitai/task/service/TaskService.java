package com.xilitai.task.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.common.web.BusinessException;
import com.xilitai.common.web.ErrorCode;
import com.xilitai.common.web.PageVO;
import com.xilitai.parse.ParsedDocument;
import com.xilitai.parse.ParserFactory;
import com.xilitai.parse.SourceFormat;
import com.xilitai.task.dto.TaskRequests;
import com.xilitai.task.mapper.AssignmentMapper;
import com.xilitai.task.mapper.DocumentMapper;
import com.xilitai.task.mapper.GuideMapper;
import com.xilitai.task.mapper.LabelConfigMapper;
import com.xilitai.task.mapper.TaskMapper;
import com.xilitai.task.model.Assignment;
import com.xilitai.task.model.DocumentRecord;
import com.xilitai.task.model.LabelConfig;
import com.xilitai.task.model.Task;
import com.xilitai.task.vo.DocumentVO;
import com.xilitai.task.vo.ExtractVO;
import com.xilitai.task.vo.LabelConfigVO;
import com.xilitai.task.vo.TaskVO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class TaskService {

    private static final Set<String> TASK_STATUSES = Set.of("DRAFT", "ACTIVE", "FROZEN", "ARCHIVED");
    private static final Set<String> MY_TASK_STATUSES = Set.of("ACTIVE", "FROZEN", "ARCHIVED");
    private static final Set<String> PROPOSITION_LEVEL1 = Set.of("SF", "GF", "SM", "GM");
    private static final Set<String> NON_PROPOSITION_LEVEL1 = Set.of("IS", "AS", "SS", "JG", "JD", "Non-O");
    private static final Set<String> GM_CHILDREN = Set.of("GM-L", "GM-I", "GM-U", "GM-M", "GM-O");
    private static final DateTimeFormatter TASK_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME_SUFFIX = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    private final TaskMapper taskMapper;
    private final DocumentMapper documentMapper;
    private final LabelConfigMapper labelConfigMapper;
    private final AssignmentMapper assignmentMapper;
    private final GuideMapper guideMapper;
    private final ParserFactory parserFactory;
    private final ObjectMapper objectMapper;
    private final long maxFileSize;
    private final String rawDir;

    public TaskService(TaskMapper taskMapper, DocumentMapper documentMapper,
                       LabelConfigMapper labelConfigMapper, AssignmentMapper assignmentMapper,
                       GuideMapper guideMapper, ParserFactory parserFactory, ObjectMapper objectMapper,
                       @Value("${xilitai.upload.max-file-size:20971520}") long maxFileSize,
                       @Value("${xilitai.storage.raw-dir:./data/uploads}") String rawDir) {
        this.taskMapper = taskMapper;
        this.documentMapper = documentMapper;
        this.labelConfigMapper = labelConfigMapper;
        this.assignmentMapper = assignmentMapper;
        this.guideMapper = guideMapper;
        this.parserFactory = parserFactory;
        this.objectMapper = objectMapper;
        this.maxFileSize = maxFileSize;
        this.rawDir = rawDir;
    }

    @Transactional(rollbackFor = Exception.class)
    public TaskVO create(TaskRequests.Create req, Long operatorId) {
        validateTimeRange(req.startAt(), req.endAt());
        requireGuideRegistered(req.guideVersion());
        Task task = new Task();
        task.setTitle(req.title().trim());
        task.setCause(req.cause().trim());
        task.setDescription(blankToNull(req.description()));
        task.setGuideVersion(req.guideVersion().trim());
        task.setStartAt(req.startAt());
        task.setEndAt(req.endAt());
        task.setStatus("DRAFT");
        task.setCreatedBy(operatorId);
        try {
            taskMapper.insert(task);
            insertDefaultLabels(task.getTaskId());
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.TASK_NO_GENERATE_FAILED, "任务创建冲突，请重试");
        }
        return TaskVO.from(requireTask(task.getTaskId()));
    }

    public PageVO<TaskVO> list(String status, String cause, String keyword, Integer page, Integer size) {
        int p = normalizePage(page);
        int s = normalizeSize(size);
        String st = validateStatus(status, TASK_STATUSES);
        String cs = blankToNull(cause);
        String kw = blankToNull(keyword);
        List<TaskVO> items = taskMapper.list(st, cs, kw, (p - 1) * s, s).stream().map(TaskVO::from).toList();
        return new PageVO<>(items, taskMapper.count(st, cs, kw), p, s);
    }

    public TaskVO get(Long taskId) {
        return TaskVO.from(requireTask(taskId));
    }

    @Transactional(rollbackFor = Exception.class)
    public TaskVO update(Long taskId, TaskRequests.Update req) {
        Task task = requireTask(taskId);
        requireDraft(task);
        LocalDateTime startAt = req.startAt() != null ? req.startAt() : task.getStartAt();
        LocalDateTime endAt = req.endAt() != null ? req.endAt() : task.getEndAt();
        validateTimeRange(startAt, endAt);
        if (req.title() != null) {
            String title = req.title().trim();
            if (title.isEmpty()) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "任务标题不能为空");
            }
            task.setTitle(title);
        }
        if (req.cause() != null) {
            String cause = req.cause().trim();
            if (cause.isEmpty()) {
                throw new BusinessException(ErrorCode.VALIDATION_ERROR, "案由不能为空");
            }
            task.setCause(cause);
        }
        if (req.description() != null) {
            task.setDescription(blankToNull(req.description()));
        }
        if (req.startAt() != null) {
            task.setStartAt(req.startAt());
        }
        if (req.endAt() != null) {
            task.setEndAt(req.endAt());
        }
        taskMapper.update(task);
        return TaskVO.from(requireTask(taskId));
    }

    public PageVO<TaskVO> listMine(Long userId, String status, Integer page, Integer size) {
        int p = normalizePage(page);
        int s = normalizeSize(size);
        String st = validateStatus(status, MY_TASK_STATUSES);
        List<TaskVO> items = taskMapper.listMine(userId, st, (p - 1) * s, s).stream().map(TaskVO::from).toList();
        return new PageVO<>(items, taskMapper.countMine(userId, st), p, s);
    }

    public PageVO<DocumentVO> listMyDocuments(Long userId, Long taskId, Integer page, Integer size) {
        int p = normalizePage(page);
        int s = normalizeSize(size);
        List<DocumentVO> items = documentMapper.listMine(userId, taskId, (p - 1) * s, s).stream()
                .map(DocumentVO::from).toList();
        return new PageVO<>(items, documentMapper.countMine(userId, taskId), p, s);
    }

    @Transactional(rollbackFor = Exception.class)
    public DocumentVO importFile(Long taskId, MultipartFile file, String caseNo, String cause,
                                 String court, String docVersion, Long operatorId) {
        Task task = requireTask(taskId);
        requireDraft(task);
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.DOCUMENT_PARSE_FAILED, "上传文件为空");
        }
        if (file.getSize() > maxFileSize) {
            throw new BusinessException(ErrorCode.FILE_TOO_LARGE);
        }
        String original = file.getOriginalFilename();
        SourceFormat format = ParserFactory.detectFormat(original);
        if (format == null) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_FILE_TYPE);
        }
        String resolvedCaseNo = resolveCaseNo(caseNo, original);
        String resolvedVersion = resolveVersion(docVersion);
        String resolvedCause = limitText(firstNonBlank(cause, task.getCause()), 200, "案由");
        String resolvedCourt = limitText(blankToNull(court), 200, "法院");
        checkDuplicate(taskId, resolvedCaseNo, resolvedVersion);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.DOCUMENT_PARSE_FAILED, "读取上传文件失败");
        }
        String storedPath = storeRaw(bytes, format);
        try {
            return persistImport(task, format, bytes, original, resolvedCaseNo, resolvedCause,
                    resolvedCourt, resolvedVersion, storedPath, (long) bytes.length, operatorId);
        } catch (RuntimeException ex) {
            deleteQuietly(storedPath);
            throw ex;
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public DocumentVO importText(Long taskId, TaskRequests.ImportText req, Long operatorId) {
        Task task = requireTask(taskId);
        requireDraft(task);
        if (req.text() == null || req.text().isBlank()) {
            throw new BusinessException(ErrorCode.EXTRACT_TEXT_EMPTY);
        }
        String resolvedCaseNo = resolveCaseNo(req.caseNo(), null);
        String resolvedVersion = resolveVersion(req.docVersion());
        String resolvedCause = limitText(firstNonBlank(req.cause(), task.getCause()), 200, "案由");
        String resolvedCourt = limitText(blankToNull(req.court()), 200, "法院");
        checkDuplicate(taskId, resolvedCaseNo, resolvedVersion);
        byte[] bytes = req.text().getBytes(StandardCharsets.UTF_8);
        return persistImport(task, SourceFormat.PASTE, bytes, null, resolvedCaseNo, resolvedCause,
                resolvedCourt, resolvedVersion, null, (long) bytes.length, operatorId);
    }

    public PageVO<DocumentVO> listDocuments(Long taskId, String extractStatus, String keyword,
                                            Integer page, Integer size) {
        requireTask(taskId);
        int p = normalizePage(page);
        int s = normalizeSize(size);
        String status = blankToNull(extractStatus);
        if (status != null && !Set.of("PENDING", "PARSED", "CONFIRMED", "FAILED").contains(status)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "extractStatus 取值不合法");
        }
        String kw = blankToNull(keyword);
        List<DocumentVO> items = documentMapper.listByTask(taskId, status, kw, (p - 1) * s, s).stream()
                .map(DocumentVO::from).toList();
        return new PageVO<>(items, documentMapper.countByTask(taskId, status, kw), p, s);
    }

    public ExtractVO getExtract(Long taskId, Long docId) {
        requireTask(taskId);
        return ExtractVO.from(requireDoc(taskId, docId));
    }

    @Transactional(rollbackFor = Exception.class)
    public ExtractVO confirmExtract(Long taskId, Long docId, TaskRequests.ExtractConfirm req, Long operatorId) {
        Task task = requireTask(taskId);
        requireDraft(task);
        DocumentRecord doc = requireDoc(taskId, docId);
        String oldText = doc.getTextSnapshot() == null ? "" : doc.getTextSnapshot();
        boolean textProvided = req.text() != null;
        String text = textProvided ? req.text() : oldText;
        if (text == null || text.isBlank()) {
            throw new BusinessException(ErrorCode.EXTRACT_TEXT_EMPTY);
        }
        int start = req.charStart();
        int end = req.charEnd();
        if (start < 0 || end <= start || end > text.length()) {
            throw new BusinessException(ErrorCode.EXTRACT_RANGE_INVALID,
                    "提取范围必须满足 0 <= charStart < charEnd <= 文本长度 " + text.length());
        }
        boolean textChanged = !text.equals(oldText);
        doc.setTextSnapshot(text);
        if (textChanged || doc.getTextFingerprint() == null) {
            doc.setTextFingerprint(sha256Hex(text));
        }
        doc.setCharStart(start);
        doc.setCharEnd(end);
        if (doc.getExtractConfidence() == null) {
            doc.setExtractConfidence(BigDecimal.ONE);
        }
        doc.setExtractStatus("CONFIRMED");
        String note = blankToNull(req.note());
        doc.setExtractMessage(truncate(note == null ? "管理员已确认提取范围" : note, 500));
        documentMapper.updateExtract(doc);
        return ExtractVO.from(requireDoc(taskId, docId));
    }

    public DocumentVO claimDocument(Long taskId, Long docId, Long userId) {
        Task task = requireTask(taskId);
        if (!"ACTIVE".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "任务不在进行中，不能领取");
        }
        DocumentRecord doc = requireDoc(taskId, docId);
        if (!"CONFIRMED".equals(doc.getExtractStatus())) {
            throw new BusinessException(ErrorCode.EXTRACT_NOT_CONFIRMED);
        }
        Assignment assignment = assignmentMapper.findByDocAndAssignee(docId, userId, "ANNOTATOR");
        if (assignment == null || !"ACTIVE".equals(assignment.getStatus())
                || !taskId.equals(assignment.getTaskId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权领取该文书：未分配给当前用户");
        }
        return DocumentVO.from(doc);
    }

    public LabelConfigVO getLabels(Long taskId) {
        Task task = requireTask(taskId);
        List<LabelConfig> labels = labelConfigMapper.listByTask(taskId);
        boolean frozen = !"DRAFT".equals(task.getStatus())
                || labels.stream().anyMatch(label -> label.getFrozenAt() != null);
        List<LabelConfigVO.LabelItemVO> items = labels.stream().map(LabelConfigVO::from).toList();
        return new LabelConfigVO(taskId, task.getGuideVersion(), frozen, items);
    }

    @Transactional(rollbackFor = Exception.class)
    public LabelConfigVO setLabels(Long taskId, TaskRequests.LabelRequest req) {
        Task task = requireTask(taskId);
        if (!"DRAFT".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.LABEL_CONFIG_FROZEN);
        }
        String guideVersion = req.guideVersion() == null ? "" : req.guideVersion().trim();
        if (guideVersion.isEmpty() || guideVersion.length() > 32) {
            throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "指南版本不能为空且不超过 32 字符");
        }
        requireGuideRegistered(guideVersion);
        List<LabelConfig> normalized = normalizeLabels(taskId, req.labels());
        labelConfigMapper.deleteByTask(taskId);
        labelConfigMapper.batchInsert(normalized);
        taskMapper.updateGuideVersion(taskId, guideVersion);
        return getLabels(taskId);
    }

    @Transactional(rollbackFor = Exception.class)
    public TaskVO publish(Long taskId, Long operatorId) {
        Task task = requireTask(taskId);
        if (!"DRAFT".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "仅草稿任务可发布");
        }
        List<DocumentRecord> docs = documentMapper.listAllByTask(taskId);
        if (docs.isEmpty()) {
            throw new BusinessException(ErrorCode.TASK_CONFIG_INCOMPLETE, "至少导入并确认一份文书");
        }
        for (DocumentRecord doc : docs) {
            if (!"CONFIRMED".equals(doc.getExtractStatus())) {
                throw new BusinessException(ErrorCode.TASK_CONFIG_INCOMPLETE,
                        "文书 " + doc.getDocId() + " 尚未完成提取确认");
            }
            List<Assignment> active = assignmentMapper.listActiveByDoc(doc.getDocId());
            Set<Long> annotators = new HashSet<>();
            Long adjudicatorId = null;
            int adjudicatorCount = 0;
            for (Assignment assignment : active) {
                if ("ANNOTATOR".equals(assignment.getAssignmentRole())) {
                    annotators.add(assignment.getAssigneeId());
                } else if ("ADJUDICATOR".equals(assignment.getAssignmentRole())) {
                    adjudicatorCount++;
                    adjudicatorId = assignment.getAssigneeId();
                }
            }
            if (annotators.size() < 2 || annotators.size() > 5 || adjudicatorCount != 1
                    || annotators.contains(adjudicatorId)) {
                throw new BusinessException(ErrorCode.TASK_CONFIG_INCOMPLETE,
                        "文书 " + doc.getDocId() + " 须分配 2～5 名标注员和 1 名裁定责任人");
            }
        }
        List<LabelConfig> labels = labelConfigMapper.listByTask(taskId);
        if (labels.isEmpty()) {
            throw new BusinessException(ErrorCode.TASK_CONFIG_INCOMPLETE, "尚未配置标签");
        }
        List<TaskRequests.LabelItem> items = labels.stream()
                .map(label -> new TaskRequests.LabelItem(label.getCode(), label.getDisplayName(),
                        label.getLevel(), label.getParentCode(), label.getCategory(), label.getSortNo()))
                .toList();
        normalizeLabels(taskId, items);
        String taskNo = nextTaskNo();
        LocalDateTime now = LocalDateTime.now();
        task.setTaskNo(taskNo);
        task.setLabelSnapshot(buildLabelSnapshot(task.getGuideVersion(), labels));
        task.setPublishedAt(now);
        task.setStatus("ACTIVE");
        try {
            int updated = taskMapper.updatePublished(task);
            if (updated != 1) {
                throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "任务状态已变化，发布失败");
            }
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.TASK_NO_GENERATE_FAILED, "任务号并发冲突，请重试");
        }
        labelConfigMapper.freezeByTask(taskId);
        return TaskVO.from(requireTask(taskId));
    }

    private DocumentVO persistImport(Task task, SourceFormat format, byte[] bytes, String originalName,
                                     String caseNo, String cause, String court, String docVersion,
                                     String storedPath, Long fileSize, Long operatorId) {
        ParsedDocument parsed = parserFactory.parse(format, bytes, originalName);
        boolean failed = parsed.failed();
        DocumentRecord doc = new DocumentRecord();
        doc.setTaskId(task.getTaskId());
        doc.setCaseNo(caseNo);
        doc.setCause(cause);
        doc.setCourt(court);
        doc.setDocVersion(docVersion);
        doc.setTextSnapshot(parsed.text());
        doc.setTextFingerprint(sha256Hex(parsed.text()));
        doc.setSourceFormat(format.name());
        doc.setRawFileName(originalName);
        doc.setRawFilePath(storedPath);
        doc.setFileSize(fileSize);
        doc.setExtractStatus(failed ? "FAILED" : "PARSED");
        if (failed) {
            doc.setCharStart(null);
            doc.setCharEnd(null);
            doc.setExtractConfidence(null);
        } else {
            doc.setCharStart(parsed.charStart());
            doc.setCharEnd(parsed.charEnd());
            doc.setExtractConfidence(parsed.confidence() == null ? null : BigDecimal.valueOf(parsed.confidence()));
        }
        doc.setExtractMessage(truncate(parsed.message(), 500));
        doc.setCreatedBy(operatorId);
        try {
            documentMapper.insert(doc);
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(ErrorCode.DUPLICATE_DOCUMENT);
        }
        DocumentRecord saved = documentMapper.findById(doc.getDocId());
        return DocumentVO.from(saved == null ? doc : saved);
    }

    private List<LabelConfig> normalizeLabels(Long taskId, List<TaskRequests.LabelItem> items) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "标签配置不能为空");
        }
        Map<String, TaskRequests.LabelItem> byCode = new LinkedHashMap<>();
        List<String> order = new ArrayList<>();
        for (TaskRequests.LabelItem item : items) {
            if (item == null) {
                throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "标签项不能为空");
            }
            String code = trim(item.code());
            String name = trim(item.displayName());
            if (code.isEmpty() || name.isEmpty()) {
                throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "标签代码与显示名不能为空");
            }
            if (byCode.putIfAbsent(code, item) != null) {
                throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "标签代码重复：" + code);
            }
            order.add(code);
        }
        for (String code : order) {
            TaskRequests.LabelItem item = byCode.get(code);
            int level = item.level() == null ? 0 : item.level();
            String category = item.category() == null ? "" : item.category().trim().toUpperCase(Locale.ROOT);
            String parent = blankToNull(item.parentCode());
            if (!"PROPOSITION".equals(category) && !"NON_PROPOSITION".equals(category)) {
                throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "标签类别只能为 PROPOSITION 或 NON_PROPOSITION");
            }
            if (level == 1) {
                if (parent != null) {
                    throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "一级标签不能指定父标签：" + code);
                }
                if ("PROPOSITION".equals(category)) {
                    if (!PROPOSITION_LEVEL1.contains(code)) {
                        throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID,
                                "一级命题标签仅允许 SF/GF/SM/GM：" + code);
                    }
                } else if (!NON_PROPOSITION_LEVEL1.contains(code)) {
                    throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID,
                            "非命题标签仅允许 IS/AS/SS/JG/JD/Non-O：" + code);
                }
            } else if (level == 2) {
                if (parent == null) {
                    throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "二级标签必须指定父标签：" + code);
                }
                if (!"PROPOSITION".equals(category)) {
                    throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "二级标签只能属于命题标签：" + code);
                }
                if ("GM".equals(parent)) {
                    if (!GM_CHILDREN.contains(code)) {
                        throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID,
                                "GM 的二级标签仅允许 GM-L/GM-I/GM-U/GM-M/GM-O：" + code);
                    }
                } else if ("SM".equals(parent)) {
                    if (!"SM-C".equals(code)) {
                        throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "SM 的二级标签仅允许 SM-C：" + code);
                    }
                } else {
                    throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "二级标签的父级仅允许 GM 或 SM：" + code);
                }
            } else {
                throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "标签层级只能为 1 或 2：" + code);
            }
        }
        for (String code : order) {
            TaskRequests.LabelItem item = byCode.get(code);
            if (item.level() != null && item.level() == 2) {
                String parent = blankToNull(item.parentCode());
                TaskRequests.LabelItem parentItem = parent == null ? null : byCode.get(parent);
                if (parentItem == null || parentItem.level() == null || parentItem.level() != 1) {
                    throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID,
                            "二级标签的父标签不存在或不是一级标签：" + code);
                }
            }
        }
        if (byCode.containsKey("GM")) {
            boolean hasGmChild = order.stream().anyMatch(code -> {
                TaskRequests.LabelItem item = byCode.get(code);
                return item.level() != null && item.level() == 2 && "GM".equals(blankToNull(item.parentCode()));
            });
            if (!hasGmChild) {
                throw new BusinessException(ErrorCode.LABEL_CONFIG_INVALID, "GM 必须至少配置一个二级标签");
            }
        }
        List<LabelConfig> result = new ArrayList<>();
        int index = 0;
        for (String code : order) {
            TaskRequests.LabelItem item = byCode.get(code);
            LabelConfig label = new LabelConfig();
            label.setTaskId(taskId);
            label.setCode(code);
            label.setDisplayName(trim(item.displayName()));
            label.setLevel(item.level());
            label.setParentCode(blankToNull(item.parentCode()));
            label.setCategory(item.category().trim().toUpperCase(Locale.ROOT));
            label.setSortNo(item.sortNo() == null ? (++index) * 10 : item.sortNo());
            label.setActive(1);
            result.add(label);
        }
        return result;
    }

    private void insertDefaultLabels(Long taskId) {
        List<LabelConfig> items = new ArrayList<>();
        addDefaultLabel(items, taskId, "SF", "个别事实判断", 1, null, "PROPOSITION", 10);
        addDefaultLabel(items, taskId, "GF", "一般事实判断", 1, null, "PROPOSITION", 20);
        addDefaultLabel(items, taskId, "SM", "实质理由", 1, null, "PROPOSITION", 30);
        addDefaultLabel(items, taskId, "SM-C", "合同及合同解释", 2, "SM", "PROPOSITION", 31);
        addDefaultLabel(items, taskId, "GM", "形式理由", 1, null, "PROPOSITION", 40);
        addDefaultLabel(items, taskId, "GM-L", "法律条文", 2, "GM", "PROPOSITION", 41);
        addDefaultLabel(items, taskId, "GM-I", "法律解释", 2, "GM", "PROPOSITION", 42);
        addDefaultLabel(items, taskId, "GM-U", "习惯与行业惯例", 2, "GM", "PROPOSITION", 43);
        addDefaultLabel(items, taskId, "GM-M", "道德与价值观念", 2, "GM", "PROPOSITION", 44);
        addDefaultLabel(items, taskId, "GM-O", "其他", 2, "GM", "PROPOSITION", 45);
        addDefaultLabel(items, taskId, "IS", "争议焦点", 1, null, "NON_PROPOSITION", 50);
        addDefaultLabel(items, taskId, "AS", "主张", 1, null, "NON_PROPOSITION", 51);
        addDefaultLabel(items, taskId, "SS", "支持性陈述", 1, null, "NON_PROPOSITION", 52);
        addDefaultLabel(items, taskId, "JG", "裁判结论", 1, null, "NON_PROPOSITION", 53);
        addDefaultLabel(items, taskId, "JD", "裁判理由说明", 1, null, "NON_PROPOSITION", 54);
        addDefaultLabel(items, taskId, "Non-O", "其他非论证单元", 1, null, "NON_PROPOSITION", 55);
        labelConfigMapper.batchInsert(items);
    }

    private static void addDefaultLabel(List<LabelConfig> list, Long taskId, String code, String displayName,
                                        int level, String parentCode, String category, int sortNo) {
        LabelConfig label = new LabelConfig();
        label.setTaskId(taskId);
        label.setCode(code);
        label.setDisplayName(displayName);
        label.setLevel(level);
        label.setParentCode(parentCode);
        label.setCategory(category);
        label.setSortNo(sortNo);
        label.setActive(1);
        list.add(label);
    }

    private String buildLabelSnapshot(String guideVersion, List<LabelConfig> labels) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("guideVersion", guideVersion);
        snapshot.put("codes", labels.stream().map(LabelConfig::getCode).toList());
        List<Map<String, Object>> detail = new ArrayList<>();
        for (LabelConfig label : labels) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", label.getCode());
            row.put("displayName", label.getDisplayName());
            row.put("level", label.getLevel());
            row.put("parentCode", label.getParentCode());
            row.put("category", label.getCategory());
            row.put("sortNo", label.getSortNo());
            detail.add(row);
        }
        snapshot.put("labels", detail);
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "标签快照序列化失败");
        }
    }

    private String nextTaskNo() {
        String prefix = "TASK-" + LocalDate.now().format(TASK_DATE) + "-";
        String latest = taskMapper.selectLatestTaskNo(prefix);
        int next = 1;
        if (latest != null && latest.length() > prefix.length()) {
            try {
                next = Integer.parseInt(latest.substring(prefix.length())) + 1;
            } catch (NumberFormatException ex) {
                next = 1;
            }
        }
        return prefix + String.format("%02d", next);
    }

    private String storeRaw(byte[] bytes, SourceFormat format) {
        String extension = switch (format) {
            case PDF -> ".pdf";
            case DOCX -> ".docx";
            case TXT -> ".txt";
            default -> ".bin";
        };
        Path dir = Paths.get(rawDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(UUID.randomUUID().toString().replace("-", "") + extension);
            Files.write(target, bytes);
            return target.toString();
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "原始文件保存失败");
        }
    }

    private void deleteQuietly(String path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(path));
        } catch (IOException ignored) {
            // 清理失败不影响主流程
        }
    }

    private void checkDuplicate(Long taskId, String caseNo, String version) {
        if (documentMapper.countByCaseVersion(taskId, caseNo, version) > 0) {
            throw new BusinessException(ErrorCode.DUPLICATE_DOCUMENT);
        }
    }

    private String resolveCaseNo(String caseNo, String originalFileName) {
        String value = limitText(blankToNull(caseNo), 100, "案号");
        if (value != null) {
            return value;
        }
        String name = blankToNull(originalFileName);
        if (name != null) {
            int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
            if (slash >= 0) {
                name = name.substring(slash + 1);
            }
            int dot = name.lastIndexOf('.');
            if (dot > 0) {
                name = name.substring(0, dot);
            }
            name = name.trim();
        }
        if (name == null || name.isEmpty()) {
            name = "TEXT-" + LocalDateTime.now().format(TIME_SUFFIX);
        }
        return limitText(name, 100, "案号");
    }

    private String resolveVersion(String docVersion) {
        String value = blankToNull(docVersion);
        if (value == null) {
            return "V1";
        }
        return limitText(value, 50, "文书版本");
    }

    private static String limitText(String value, int max, String field) {
        if (value != null && value.length() > max) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, field + "长度不能超过 " + max);
        }
        return value;
    }

    /**
     * C 域冻结事务调用：同一任务的全部文书都有 res_freeze_snapshot 后，将任务置为 FROZEN。
     *
     * <p>必须在冻结事务内、写完快照后调用；本方法与调用方共享事务。
     * 先锁任务行串行化判定，再用当前读查询未冻结文书，避免 REPEATABLE READ 旧快照漏看并发提交。
     * 已 FROZEN 时幂等返回 false；DRAFT/ARCHIVED 属非法联动，抛 TASK_STATUS_INVALID。
     *
     * @param docId 触发本次同步的文书 ID
     * @return 本次是否发生了 ACTIVE → FROZEN 转换
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean syncFrozenStatusByDocument(Long docId) {
        if (docId == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        DocumentRecord doc = documentMapper.findById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        Task task = taskMapper.findByIdForUpdate(doc.getTaskId());
        if (task == null) {
            throw new BusinessException(ErrorCode.TASK_NOT_FOUND);
        }
        if ("FROZEN".equals(task.getStatus())) {
            return false;
        }
        if (!"ACTIVE".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID,
                    "仅进行中的任务可联动冻结，当前状态为 " + task.getStatus());
        }
        List<Long> docIds = documentMapper.listDocIdsForUpdate(task.getTaskId());
        if (docIds.isEmpty()) {
            return false;
        }
        List<Long> frozenDocIds = documentMapper.listFrozenDocIdsForUpdate(docIds);
        if (frozenDocIds.size() < docIds.size()) {
            return false;
        }
        return taskMapper.updateFrozenIfActive(task.getTaskId()) == 1;
    }

    /** res_guide 登记校验：schema.sql 对该表的注释要求 guide_version 必须存在。 */
    private void requireGuideRegistered(String guideVersion) {
        String version = guideVersion == null ? "" : guideVersion.trim();
        if (version.isEmpty() || version.length() > 32) {
            throw new BusinessException(ErrorCode.TASK_CONFIG_INCOMPLETE, "指南版本不能为空且不超过 32 字符");
        }
        if (guideMapper.countByVersion(version) == 0) {
            throw new BusinessException(ErrorCode.TASK_CONFIG_INCOMPLETE,
                    "标注指南版本未在 res_guide 登记：" + version);
        }
    }

    private Task requireTask(Long taskId) {
        Task task = taskMapper.findById(taskId);
        if (task == null) {
            throw new BusinessException(ErrorCode.TASK_NOT_FOUND);
        }
        return task;
    }

    private DocumentRecord requireDoc(Long taskId, Long docId) {
        DocumentRecord doc = documentMapper.findByTaskAndId(taskId, docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.DOCUMENT_NOT_FOUND);
        }
        return doc;
    }

    private static void requireDraft(Task task) {
        if (!"DRAFT".equals(task.getStatus())) {
            throw new BusinessException(ErrorCode.TASK_STATUS_INVALID, "任务已发布，仅草稿任务可执行该操作");
        }
    }

    private static void validateTimeRange(LocalDateTime startAt, LocalDateTime endAt) {
        if (startAt != null && endAt != null && !endAt.isAfter(startAt)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "结束时间必须晚于开始时间");
        }
    }

    private static String validateStatus(String status, Set<String> allowed) {
        String value = blankToNull(status);
        if (value != null && !allowed.contains(value)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "任务状态取值不合法");
        }
        return value;
    }

    private static int normalizePage(Integer page) {
        return page == null || page < 1 ? 1 : page;
    }

    private static int normalizeSize(Integer size) {
        if (size == null || size < 1) {
            return 20;
        }
        return Math.min(size, 100);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String first, String second) {
        String a = blankToNull(first);
        return a != null ? a : blankToNull(second);
    }
}
