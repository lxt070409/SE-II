package com.xilitai.export.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenProposition;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenRelation;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenSampleContent;
import com.xilitai.export.vo.QualityStatItemVO;
import com.xilitai.export.vo.QualityStatsVO;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * UC-17 导出产物渲染器：JSON / XLSX / SVG / PNG / JPG / ZIP，以及 UC-18 统计报表 XLSX。
 *
 * <p>所有格式都从已冻结快照派生，不读取进行中的标注版本。图示采用固定图元：
 * 命题为只显示序号的方框；关系 S 实心圆、A 空心圆、J/M 加号圆（⊕）、I 框内斜线；
 * 支持嵌套关系节点。布局坐标与命题/关系数据分离，JSON 以独立 layout 字段给出。</p>
 */
@Component
public class ExportRenderer {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final DateTimeFormatter ISO_LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter ISO_SECONDS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final int CANVAS_W = 1000;
    private static final int CANVAS_H = 720;
    private static final double NODE_W = 86;
    private static final double NODE_H = 46;
    private static final double REL_RADIUS = 22;
    private static final double CENTER_X = CANVAS_W / 2.0;
    private static final double CENTER_Y = CANVAS_H / 2.0 + 16;
    private static final Pattern PURE_SEQ = Pattern.compile("^\\d+$");
    private static final Pattern EXPR = Pattern.compile("^([A-Za-z]+)\\s*\\((.*)\\)$");

    public record ExportData(long docId, long taskId, String taskNo, String caseNo, String docVersion,
                             String guideVersion, LocalDateTime frozenAt,
                             FrozenSampleContent content) {
    }

    // ------------------------------------------------------------------ JSON

    public byte[] json(ExportData data) throws IOException {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("doc_id", data.docId());
        root.put("case_no", data.caseNo());
        root.put("guide_version", data.guideVersion());
        root.put("frozen_at", data.frozenAt() == null ? null : data.frozenAt().format(ISO_LOCAL));
        List<Map<String, Object>> props = new ArrayList<>();
        for (FrozenProposition p : data.content().propositions()) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("seqNo", p.seqNo());
            node.put("charStart", p.charStart());
            node.put("charEnd", p.charEnd());
            node.put("text", p.text());
            node.put("labelCode", p.labelCode());
            props.add(node);
        }
        root.put("propositions", props);
        List<Map<String, Object>> rels = new ArrayList<>();
        for (FrozenRelation r : data.content().relations()) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("seqNo", r.seqNo());
            node.put("relType", r.relType());
            node.put("fromRef", r.fromRef());
            node.put("toRef", r.toRef());
            node.put("formalExpr", r.formalExpr());
            rels.add(node);
        }
        root.put("relations", rels);
        Layout l = layout(data);
        Map<String, Object> layout = new LinkedHashMap<>();
        layout.put("width", l.width());
        layout.put("height", l.height());
        List<Map<String, Object>> lns = new ArrayList<>();
        for (LayoutNode n : l.nodes()) {
            Map<String, Object> mn = new LinkedHashMap<>();
            mn.put("key", n.key());
            mn.put("kind", n.kind());
            mn.put("seqNo", n.seqNo());
            mn.put("relType", n.relType());
            mn.put("shape", n.shape());
            mn.put("x", round1(n.x()));
            mn.put("y", round1(n.y()));
            lns.add(mn);
        }
        layout.put("nodes", lns);
        List<Map<String, Object>> les = new ArrayList<>();
        for (LayoutEdge e : l.edges()) {
            Map<String, Object> me = new LinkedHashMap<>();
            me.put("from", e.from());
            me.put("to", e.to());
            me.put("relType", e.relType());
            les.add(me);
        }
        layout.put("edges", les);
        root.put("layout", layout);
        root.put("xilitai_schema", "xilitai.export.v1");
        return JSON.writeValueAsBytes(root);
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    // ------------------------------------------------------------------ XLSX

    public byte[] xlsx(ExportData data) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle header = headerStyle(wb);

            // 1. 命题列表
            Sheet propSheet = wb.createSheet("命题列表");
            String[] propHead = {"序号", "起始位置", "结束位置", "原文", "标签代码"};
            writeRow(propSheet, 0, propHead, header);
            int r = 1;
            for (FrozenProposition p : data.content().propositions()) {
                Row row = propSheet.createRow(r++);
                cell(row, 0, String.valueOf(p.seqNo()));
                cell(row, 1, p.charStart() == null ? "" : String.valueOf(p.charStart()));
                cell(row, 2, p.charEnd() == null ? "" : String.valueOf(p.charEnd()));
                cell(row, 3, p.text() == null ? "" : p.text());
                cell(row, 4, p.labelCode() == null ? "" : p.labelCode());
            }
            propSheet.createFreezePane(0, 1);
            autosize(propSheet, propHead.length);

            // 2. 标签明细（按标签代码汇总）
            Sheet labelSheet = wb.createSheet("标签明细");
            String[] labelHead = {"标签代码", "一级标签", "命题数", "占比"};
            writeRow(labelSheet, 0, labelHead, header);
            Map<String, Integer> labelCounts = new TreeMap<>();
            for (FrozenProposition p : data.content().propositions()) {
                labelCounts.merge(p.labelCode() == null ? "" : p.labelCode(), 1, Integer::sum);
            }
            int total = data.content().propositions().size();
            int lr = 1;
            for (Map.Entry<String, Integer> e : labelCounts.entrySet()) {
                Row row = labelSheet.createRow(lr++);
                cell(row, 0, e.getKey());
                cell(row, 1, level1(e.getKey()));
                cell(row, 2, String.valueOf(e.getValue()));
                cell(row, 3, total == 0 ? "0.00%" : String.format("%.2f%%", e.getValue() * 100.0 / total));
            }
            Row labelTotal = labelSheet.createRow(lr);
            cell(labelTotal, 0, "合计");
            cell(labelTotal, 1, "");
            cell(labelTotal, 2, String.valueOf(total));
            cell(labelTotal, 3, "100.00%");
            labelSheet.createFreezePane(0, 1);
            autosize(labelSheet, labelHead.length);

            // 3. 关系矩阵（行 = 起点命题序号，列 = 终点命题序号；复合/嵌套引用见「关系列表」）
            Sheet matrix = wb.createSheet("关系矩阵");
            int n = data.content().propositions().size();
            Row mh = matrix.createRow(0);
            Cell corner = mh.createCell(0);
            corner.setCellValue("命题");
            corner.setCellStyle(header);
            for (int i = 0; i < n; i++) {
                Cell c = mh.createCell(i + 1);
                c.setCellValue("P" + data.content().propositions().get(i).seqNo());
                c.setCellStyle(header);
            }
            Map<String, String> cells = new LinkedHashMap<>();
            for (FrozenRelation rel : data.content().relations()) {
                Integer from = simpleSeq(rel.fromRef());
                Integer to = simpleSeq(rel.toRef());
                if (from == null || to == null) {
                    continue;
                }
                String key = from + "->" + to;
                cells.merge(key, rel.relType(), (a, b) -> a.equals(b) ? a : a + "/" + b);
            }
            for (int i = 0; i < n; i++) {
                int seq = data.content().propositions().get(i).seqNo();
                Row row = matrix.createRow(i + 1);
                Cell head = row.createCell(0);
                head.setCellValue("P" + seq);
                head.setCellStyle(header);
                for (int j = 0; j < n; j++) {
                    int seq2 = data.content().propositions().get(j).seqNo();
                    String v = cells.get(seq + "->" + seq2);
                    if (v != null) {
                        row.createCell(j + 1).setCellValue(v);
                    }
                }
            }
            matrix.createFreezePane(1, 1);
            autosize(matrix, Math.min(n + 1, 30));

            // 4. 关系列表
            Sheet relSheet = wb.createSheet("关系列表");
            String[] relHead = {"序号", "关系类型", "起点引用", "终点引用", "形式化表达"};
            writeRow(relSheet, 0, relHead, header);
            int rr = 1;
            for (FrozenRelation rel : data.content().relations()) {
                Row row = relSheet.createRow(rr++);
                cell(row, 0, String.valueOf(rel.seqNo()));
                cell(row, 1, rel.relType());
                cell(row, 2, rel.fromRef());
                cell(row, 3, rel.toRef());
                cell(row, 4, rel.formalExpr());
            }
            relSheet.createFreezePane(0, 1);
            autosize(relSheet, relHead.length);

            wb.write(out);
            return out.toByteArray();
        }
    }

    /** UC-18 统计报表导出：页首标注统计口径、筛选条件、统计时点与样本量。 */
    public byte[] qualityXlsx(QualityStatsVO stats) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle header = headerStyle(wb);
            Sheet sheet = wb.createSheet("质量统计");
            int r = 0;
            r = metaRow(sheet, r, "统计口径", "一致率=匹配项数/统一文本总项数（保留两位小数）；完全一致=一份文书全部标注版本在命题与关系上均无分歧；仅统计科研侧已冻结文书，排除教学数据");
            r = metaRow(sheet, r, "筛选条件", "dimension=" + nvl(stats.dimension()) + "，taskId=" + (stats.taskId() == null ? "全部" : stats.taskId())
                    + "，from=" + (stats.from() == null ? "不限" : stats.from()) + "，to=" + (stats.to() == null ? "不限" : stats.to())
                    + "，annotatorId=" + (stats.annotatorId() == null ? "全部" : stats.annotatorId()));
            r = metaRow(sheet, r, "统计时点", stats.computedAt() == null ? "" : stats.computedAt().format(ISO_SECONDS));
            r = metaRow(sheet, r, "样本量", "参与统计文书数=" + stats.frozenDocCount() + "；完全一致文书数=" + stats.completelyConsistentDocCount()
                    + "；样本阈值=" + stats.comparableThreshold() + "（低于阈值标记样本不足，数字照常显示）");
            r++;
            String[] head = {"对象", "标注员", "命题一致率", "关系一致率", "综合一致率", "样本量", "可比性",
                    "已提交版本数", "完全一致", "裁定完成率", "平均处理耗时(分钟)", "标注量", "采纳数", "采纳率",
                    "命题分歧分布", "关系分歧分布"};
            writeRow(sheet, r++, head, header);
            for (QualityStatItemVO item : stats.items()) {
                Row row = sheet.createRow(r++);
                cell(row, 0, item.docId() == null ? "任务 #" + (stats.taskId() == null ? "全部" : stats.taskId()) : "文书 #" + item.docId());
                cell(row, 1, item.annotatorIds() == null || item.annotatorIds().isEmpty() ? "" : item.annotatorIds().toString());
                cell(row, 2, percent(item.propositionAgreement()));
                cell(row, 3, percent(item.relationAgreement()));
                cell(row, 4, percent(item.itemAgreement()));
                cell(row, 5, String.valueOf(item.sampleSize()));
                cell(row, 6, item.comparable() ? "可比" : "样本不足，参考性有限");
                cell(row, 7, item.submittedVersionCount() == null ? "" : String.valueOf(item.submittedVersionCount()));
                cell(row, 8, item.completelyConsistent() == null ? "" : (item.completelyConsistent() ? "是" : "否"));
                cell(row, 9, percent(item.adjudicationCompletionRate()));
                cell(row, 10, item.averageProcessingMinutes() == null ? "" : String.format("%.2f", item.averageProcessingMinutes()));
                cell(row, 11, item.annotationCount() == null ? "" : String.valueOf(item.annotationCount()));
                cell(row, 12, item.adoptedCount() == null ? "" : String.valueOf(item.adoptedCount()));
                cell(row, 13, percent(item.adoptionRate()));
                cell(row, 14, item.conflictByLabel() == null ? "" : item.conflictByLabel().toString());
                cell(row, 15, item.conflictByRelationType() == null ? "" : item.conflictByRelationType().toString());
            }
            sheet.createFreezePane(0, r - stats.items().size() + 1);
            autosize(sheet, head.length);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static int metaRow(Sheet sheet, int r, String key, String value) {
        Row row = sheet.createRow(r);
        row.createCell(0).setCellValue(key);
        row.createCell(1).setCellValue(value == null ? "" : value);
        return r + 1;
    }

    private static String percent(Double value) {
        return value == null ? "" : String.format("%.2f%%", value * 100.0);
    }

    private static CellStyle headerStyle(XSSFWorkbook wb) {
        CellStyle header = wb.createCellStyle();
        org.apache.poi.ss.usermodel.Font bold = wb.createFont();
        bold.setBold(true);
        header.setFont(bold);
        header.setAlignment(HorizontalAlignment.CENTER);
        header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        header.setBorderBottom(BorderStyle.THIN);
        return header;
    }

    private static String level1(String code) {
        if (code == null || code.isEmpty()) {
            return "";
        }
        int idx = code.indexOf('-');
        return idx > 0 ? code.substring(0, idx) : code;
    }

    private static void writeRow(Sheet sheet, int index, String[] values, CellStyle style) {
        Row row = sheet.createRow(index);
        for (int i = 0; i < values.length; i++) {
            Cell c = row.createCell(i);
            c.setCellValue(values[i]);
            c.setCellStyle(style);
        }
    }

    private static void cell(Row row, int index, String value) {
        row.createCell(index).setCellValue(value == null ? "" : value);
    }

    private static void autosize(Sheet sheet, int columns) {
        for (int i = 0; i < columns; i++) {
            sheet.autoSizeColumn(i);
            int width = sheet.getColumnWidth(i);
            if (width > 15000) {
                sheet.setColumnWidth(i, 15000);
            } else if (width < 2200) {
                sheet.setColumnWidth(i, 2200);
            }
        }
    }

    // ------------------------------------------------------------------ 图示布局

    public record LayoutNode(String key, String kind, Integer seqNo, String relType, String shape,
                             double x, double y) {
    }

    public record LayoutEdge(String from, String to, String relType) {
    }

    public record Layout(int width, int height, List<LayoutNode> nodes, List<LayoutEdge> edges) {
    }

    public Layout layout(ExportData data) {
        List<FrozenProposition> props = data.content().propositions();
        Map<Integer, FrozenProposition> propBySeq = new LinkedHashMap<>();
        for (FrozenProposition p : props) {
            propBySeq.put(p.seqNo(), p);
        }
        // 关系节点表：正式关系以 formalExpr 为主键，并登记 relType#seqNo 备用键
        Map<String, FrozenRelation> relationNodes = new LinkedHashMap<>();
        Map<String, String> alias = new LinkedHashMap<>();
        for (FrozenRelation r : data.content().relations()) {
            String key = relationKey(r);
            relationNodes.putIfAbsent(key, r);
            alias.put(key, key);
            if (r.formalExpr() != null && !r.formalExpr().isBlank()) {
                alias.putIfAbsent(r.formalExpr().trim(), key);
            }
            alias.putIfAbsent("R" + r.seqNo(), key);
        }

        // 解析每条关系的子节点（命题或嵌套关系）
        Map<String, List<String>> childrenByRel = new LinkedHashMap<>();
        for (String key : new ArrayList<>(relationNodes.keySet())) {
            childrenByRel.putIfAbsent(key, new ArrayList<>());
        }
        List<String> relKeys = new ArrayList<>(relationNodes.keySet());
        for (int idx = 0; idx < relKeys.size(); idx++) {
            String key = relKeys.get(idx);
            FrozenRelation rel = relationNodes.get(key);
            Set<String> childSet = new LinkedHashSet<>();
            Set<String> expandGuard = new LinkedHashSet<>();
            collectRefs(rel.fromRef(), propBySeq, relationNodes, childrenByRel, alias, childSet, expandGuard);
            collectRefs(rel.toRef(), propBySeq, relationNodes, childrenByRel, alias, childSet, expandGuard);
            childSet.remove(key);
            childrenByRel.put(key, new ArrayList<>(childSet));
        }

        // 命题节点环形布局
        int n = props.size();
        double radius = n <= 1 ? 0 : Math.min(240, Math.max(130, n * 26));
        Map<String, double[]> pos = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            double angle = n == 0 ? 0 : (-Math.PI / 2 + 2 * Math.PI * i / n);
            pos.put(propKey(props.get(i).seqNo()),
                    new double[]{CENTER_X + radius * Math.cos(angle), CENTER_Y + radius * Math.sin(angle)});
        }

        // 关系节点放在子节点质心偏内处（自底向上，防御环）
        Set<String> visiting = new LinkedHashSet<>();
        int order = 0;
        for (String key : new ArrayList<>(relationNodes.keySet())) {
            placeRelation(key, childrenByRel, pos, visiting, relationNodes, new int[]{order});
            order++;
        }

        List<LayoutNode> nodes = new ArrayList<>();
        for (FrozenProposition p : props) {
            String key = propKey(p.seqNo());
            double[] xy = pos.getOrDefault(key, new double[]{CENTER_X, CENTER_Y});
            nodes.add(new LayoutNode(key, "PROPOSITION", p.seqNo(), null, "BOX_NUMBER_ONLY", xy[0], xy[1]));
        }
        for (Map.Entry<String, FrozenRelation> e : relationNodes.entrySet()) {
            double[] xy = pos.getOrDefault(e.getKey(), new double[]{CENTER_X, CENTER_Y});
            String type = e.getValue().relType() == null ? "" : e.getValue().relType().toUpperCase();
            nodes.add(new LayoutNode(e.getKey(), "RELATION", null, type, shapeOf(type), xy[0], xy[1]));
        }
        List<LayoutEdge> edges = new ArrayList<>();
        Set<String> seenEdges = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> e : childrenByRel.entrySet()) {
            String relKey = e.getKey();
            String relType = relationNodes.get(relKey) == null || relationNodes.get(relKey).relType() == null
                    ? "" : relationNodes.get(relKey).relType().toUpperCase();
            for (String child : e.getValue()) {
                if (!pos.containsKey(child) || child.equals(relKey)) {
                    continue;
                }
                String edgeKey = child + "->" + relKey;
                if (seenEdges.add(edgeKey)) {
                    edges.add(new LayoutEdge(child, relKey, relType));
                }
            }
        }
        return new Layout(CANVAS_W, CANVAS_H, nodes, edges);
    }

    private void placeRelation(String key, Map<String, List<String>> childrenByRel, Map<String, double[]> pos,
                               Set<String> visiting, Map<String, FrozenRelation> relationNodes, int[] order) {
        if (pos.containsKey(key)) {
            return;
        }
        if (!visiting.add(key)) {
            return;
        }
        List<String> children = childrenByRel.getOrDefault(key, List.of());
        double sumX = 0;
        double sumY = 0;
        int count = 0;
        for (String child : children) {
            if (child.equals(key)) {
                continue;
            }
            if (childrenByRel.containsKey(child)) {
                placeRelation(child, childrenByRel, pos, visiting, relationNodes, order);
            }
            double[] xy = pos.get(child);
            if (xy != null) {
                sumX += xy[0];
                sumY += xy[1];
                count++;
            }
        }
        double x;
        double y;
        if (count == 0) {
            x = CENTER_X;
            y = CENTER_Y;
        } else {
            double avgX = sumX / count;
            double avgY = sumY / count;
            x = CENTER_X + (avgX - CENTER_X) * 0.68;
            y = CENTER_Y + (avgY - CENTER_Y) * 0.68;
            int i = order[0]++;
            x += ((i % 5) - 2) * 14;
            y += (((i / 5) % 3) - 1) * 14;
        }
        x = clamp(x, 90, CANVAS_W - 90);
        y = clamp(y, 100, CANVAS_H - 60);
        pos.put(key, new double[]{x, y});
        visiting.remove(key);
    }

    private void collectRefs(String rawRef, Map<Integer, FrozenProposition> propBySeq,
                             Map<String, FrozenRelation> relationNodes, Map<String, List<String>> childrenByRel,
                             Map<String, String> alias, Set<String> out, Set<String> expandGuard) {
        if (rawRef == null) {
            return;
        }
        String ref = rawRef.trim();
        if (ref.isEmpty()) {
            return;
        }
        if (PURE_SEQ.matcher(ref).matches()) {
            int seq = Integer.parseInt(ref);
            if (propBySeq.containsKey(seq)) {
                out.add(propKey(seq));
            }
            return;
        }
        if (ref.startsWith("{") && ref.endsWith("}")) {
            String inner = ref.substring(1, ref.length() - 1);
            for (String token : splitTop(inner)) {
                collectRefs(token, propBySeq, relationNodes, childrenByRel, alias, out, expandGuard);
            }
            return;
        }
        String mapped = alias.get(ref);
        if (mapped != null) {
            out.add(mapped);
            return;
        }
        Matcher m = EXPR.matcher(ref);
        if (m.matches()) {
            String type = m.group(1).toUpperCase();
            String inner = m.group(2).trim();
            String canonical = type + "(" + inner + ")";
            String existing = alias.get(canonical);
            if (existing == null) {
                for (Map.Entry<String, FrozenRelation> e : relationNodes.entrySet()) {
                    FrozenRelation r = e.getValue();
                    if (r.formalExpr() != null && r.formalExpr().trim().equalsIgnoreCase(canonical)) {
                        existing = e.getKey();
                        break;
                    }
                }
            }
            if (existing != null) {
                out.add(existing);
                return;
            }
            // 冻结数据中引用了一个快照未单列的关系表达式：补合成节点并从参数展开子节点
            String newKey = canonical;
            if (expandGuard.add(newKey)) {
                FrozenRelation synthetic = new FrozenRelation(0, type, null, null, canonical);
                relationNodes.putIfAbsent(newKey, synthetic);
                childrenByRel.putIfAbsent(newKey, new ArrayList<>());
                alias.put(newKey, newKey);
                Set<String> childSet = new LinkedHashSet<>();
                for (String token : splitTop(inner)) {
                    collectRefs(token, propBySeq, relationNodes, childrenByRel, alias, childSet, expandGuard);
                }
                childrenByRel.put(newKey, new ArrayList<>(childSet));
            }
            out.add(newKey);
            return;
        }
        // 无法识别的引用忽略，不阻断导出
    }

    private static List<String> splitTop(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(' || c == '{') {
                depth++;
            } else if (c == ')' || c == '}') {
                depth--;
            }
            if (c == ',' && depth == 0) {
                out.add(sb.toString().trim());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        if (sb.length() > 0 && !sb.toString().trim().isEmpty()) {
            out.add(sb.toString().trim());
        }
        return out;
    }

    private static String propKey(int seq) {
        return "P" + seq;
    }

    private static String relationKey(FrozenRelation r) {
        if (r.formalExpr() != null && !r.formalExpr().isBlank()) {
            return r.formalExpr().trim();
        }
        String type = r.relType() == null ? "R" : r.relType().toUpperCase();
        return type + "#" + r.seqNo();
    }

    private static String shapeOf(String relType) {
        if (relType == null) {
            return "PLUS_CIRCLE";
        }
        return switch (relType.toUpperCase()) {
            case "S" -> "SOLID_CIRCLE";
            case "A" -> "HOLLOW_CIRCLE";
            case "J", "M" -> "PLUS_CIRCLE";
            case "I" -> "SLASHED_BOX";
            default -> "PLUS_CIRCLE";
        };
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static Integer simpleSeq(String ref) {
        if (ref == null) {
            return null;
        }
        String v = ref.trim();
        return PURE_SEQ.matcher(v).matches() ? Integer.parseInt(v) : null;
    }

    // ------------------------------------------------------------------ SVG

    public byte[] svg(ExportData data, boolean includeRelationDiagram) {
        Layout l = layout(data);
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(CANVAS_W).append("\" height=\"")
                .append(CANVAS_H).append("\" viewBox=\"0 0 ").append(CANVAS_W).append(' ').append(CANVAS_H)
                .append("\" font-family=\"Microsoft YaHei, PingFang SC, Noto Sans CJK SC, sans-serif\">\n");
        sb.append("  <defs><marker id=\"arrow\" markerWidth=\"10\" markerHeight=\"10\" refX=\"9\" refY=\"3\" orient=\"auto\">")
                .append("<path d=\"M0,0 L0,6 L9,3 z\" fill=\"#1f2937\"/></marker></defs>\n");
        sb.append("  <rect width=\"").append(CANVAS_W).append("\" height=\"").append(CANVAS_H)
                .append("\" fill=\"#ffffff\"/>\n");
        sb.append("  <text x=\"28\" y=\"36\" font-size=\"20\" font-weight=\"bold\" fill=\"#111827\">论证结构图 · 文书 #")
                .append(data.docId()).append("</text>\n");
        sb.append("  <text x=\"28\" y=\"58\" font-size=\"12\" fill=\"#6b7280\">案号：")
                .append(esc(data.caseNo() == null ? "" : data.caseNo())).append("　指南版本：")
                .append(esc(data.guideVersion() == null ? "" : data.guideVersion())).append("　冻结时间：")
                .append(data.frozenAt() == null ? "" : esc(data.frozenAt().format(ISO_LOCAL))).append("</text>\n");

        if (includeRelationDiagram) {
            Map<String, LayoutNode> nodeMap = new LinkedHashMap<>();
            for (LayoutNode node : l.nodes()) {
                nodeMap.put(node.key(), node);
            }
            for (LayoutEdge edge : l.edges()) {
                LayoutNode from = nodeMap.get(edge.from());
                LayoutNode to = nodeMap.get(edge.to());
                if (from == null || to == null) {
                    continue;
                }
                double[] seg = segment(from, to);
                boolean directed = edge.relType() != null
                        && (edge.relType().equals("S") || edge.relType().equals("A") || edge.relType().equals("J"));
                sb.append("  <line data-edge-from=\"").append(esc(edge.from())).append("\" data-edge-to=\"")
                        .append(esc(edge.to())).append("\" x1=\"").append(fmt(seg[0])).append("\" y1=\"")
                        .append(fmt(seg[1])).append("\" x2=\"").append(fmt(seg[2])).append("\" y2=\"")
                        .append(fmt(seg[3])).append("\" stroke=\"#1f2937\" stroke-width=\"1.4\"")
                        .append(directed ? " marker-end=\"url(#arrow)\"" : "").append("/>\n");
            }
            for (LayoutNode node : l.nodes()) {
                sb.append("  <g data-key=\"").append(esc(node.key())).append("\" data-kind=\"")
                        .append(node.kind()).append("\" data-shape=\"").append(node.shape()).append("\"");
                if (node.relType() != null) {
                    sb.append(" data-rel-type=\"").append(esc(node.relType())).append("\"");
                }
                sb.append(">\n");
                if ("PROPOSITION".equals(node.kind())) {
                    double x = node.x() - NODE_W / 2;
                    double y = node.y() - NODE_H / 2;
                    sb.append("    <rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y))
                            .append("\" width=\"").append((int) NODE_W).append("\" height=\"")
                            .append((int) NODE_H).append("\" rx=\"4\" fill=\"#ffffff\" stroke=\"#1d4ed8\" stroke-width=\"1.4\"/>\n");
                    sb.append("    <text x=\"").append(fmt(node.x())).append("\" y=\"")
                            .append(fmt(node.y() + 5)).append("\" text-anchor=\"middle\" font-size=\"15\" font-weight=\"bold\" fill=\"#111827\">")
                            .append(node.seqNo()).append("</text>\n");
                } else {
                    appendSvgRelationGlyph(sb, node);
                }
                sb.append("  </g>\n");
            }
        } else {
            sb.append("  <text x=\"28\" y=\"120\" font-size=\"14\" fill=\"#6b7280\">本次导出未包含关系图</text>\n");
        }
        sb.append("</svg>\n");
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void appendSvgRelationGlyph(StringBuilder sb, LayoutNode node) {
        double cx = node.x();
        double cy = node.y();
        String shape = node.shape();
        if ("SOLID_CIRCLE".equals(shape)) {
            sb.append("    <circle cx=\"").append(fmt(cx)).append("\" cy=\"").append(fmt(cy))
                    .append("\" r=\"20\" fill=\"#111827\" stroke=\"#111827\" stroke-width=\"1.4\"/>\n");
        } else if ("HOLLOW_CIRCLE".equals(shape)) {
            sb.append("    <circle cx=\"").append(fmt(cx)).append("\" cy=\"").append(fmt(cy))
                    .append("\" r=\"20\" fill=\"#ffffff\" stroke=\"#111827\" stroke-width=\"1.6\"/>\n");
        } else if ("PLUS_CIRCLE".equals(shape)) {
            sb.append("    <circle cx=\"").append(fmt(cx)).append("\" cy=\"").append(fmt(cy))
                    .append("\" r=\"20\" fill=\"#ffffff\" stroke=\"#111827\" stroke-width=\"1.6\"/>\n");
            sb.append("    <line x1=\"").append(fmt(cx - 11)).append("\" y1=\"").append(fmt(cy))
                    .append("\" x2=\"").append(fmt(cx + 11)).append("\" y2=\"").append(fmt(cy)).append("\" stroke=\"#111827\" stroke-width=\"1.6\"/>\n");
            sb.append("    <line x1=\"").append(fmt(cx)).append("\" y1=\"").append(fmt(cy - 11))
                    .append("\" x2=\"").append(fmt(cx)).append("\" y2=\"").append(fmt(cy + 11)).append("\" stroke=\"#111827\" stroke-width=\"1.6\"/>\n");
        } else {
            // SLASHED_BOX：框内斜线
            sb.append("    <rect x=\"").append(fmt(cx - 18)).append("\" y=\"").append(fmt(cy - 18))
                    .append("\" width=\"36\" height=\"36\" fill=\"#ffffff\" stroke=\"#111827\" stroke-width=\"1.6\"/>\n");
            sb.append("    <line x1=\"").append(fmt(cx - 18)).append("\" y1=\"").append(fmt(cy - 18))
                    .append("\" x2=\"").append(fmt(cx + 18)).append("\" y2=\"").append(fmt(cy + 18)).append("\" stroke=\"#111827\" stroke-width=\"1.6\"/>\n");
        }
    }

    private static double[] segment(LayoutNode from, LayoutNode to) {
        double x1 = from.x();
        double y1 = from.y();
        double x2 = to.x();
        double y2 = to.y();
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 0.001) {
            return new double[]{x1, y1, x2, y2};
        }
        double ux = dx / len;
        double uy = dy / len;
        double t1 = extent(from, ux, uy);
        double t2 = extent(to, ux, uy);
        return new double[]{x1 + ux * t1, y1 + uy * t1, x2 - ux * t2, y2 - uy * t2};
    }

    private static double extent(LayoutNode node, double ux, double uy) {
        if ("RELATION".equals(node.kind())) {
            return REL_RADIUS + 2;
        }
        double tx = Math.abs(ux) < 1e-6 ? Double.MAX_VALUE : (NODE_W / 2) / Math.abs(ux);
        double ty = Math.abs(uy) < 1e-6 ? Double.MAX_VALUE : (NODE_H / 2) / Math.abs(uy);
        return Math.min(tx, ty) + 2;
    }

    private static String fmt(double v) {
        return String.format(java.util.Locale.ROOT, "%.1f", v);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    // ------------------------------------------------------------------ PNG / JPG

    public byte[] png(ExportData data, boolean includeRelationDiagram) throws IOException {
        return raster(data, includeRelationDiagram, "png");
    }

    public byte[] jpg(ExportData data, boolean includeRelationDiagram) throws IOException {
        return raster(data, includeRelationDiagram, "jpg");
    }

    private byte[] raster(ExportData data, boolean includeRelationDiagram, String format) throws IOException {
        int scale = 2;
        BufferedImage img = new BufferedImage(CANVAS_W * scale, CANVAS_H * scale, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.scale(scale, scale);
        Layout l = layout(data);

        g.setColor(new Color(0x111827));
        g.setFont(new java.awt.Font("Microsoft YaHei", java.awt.Font.BOLD, 20));
        g.drawString("论证结构图 · 文书 #" + data.docId(), 28, 36);
        g.setColor(new Color(0x6b7280));
        g.setFont(new java.awt.Font("Microsoft YaHei", java.awt.Font.PLAIN, 12));
        g.drawString("案号：" + nvl(data.caseNo()) + "　指南版本：" + nvl(data.guideVersion()) + "　冻结时间："
                + (data.frozenAt() == null ? "" : data.frozenAt().format(ISO_LOCAL)), 28, 58);

        if (includeRelationDiagram) {
            Map<String, LayoutNode> nodeMap = new LinkedHashMap<>();
            for (LayoutNode node : l.nodes()) {
                nodeMap.put(node.key(), node);
            }
            for (LayoutEdge edge : l.edges()) {
                LayoutNode from = nodeMap.get(edge.from());
                LayoutNode to = nodeMap.get(edge.to());
                if (from == null || to == null) {
                    continue;
                }
                double[] seg = segment(from, to);
                g.setColor(new Color(0x1f2937));
                g.setStroke(new BasicStroke(1.4f));
                g.drawLine((int) Math.round(seg[0]), (int) Math.round(seg[1]),
                        (int) Math.round(seg[2]), (int) Math.round(seg[3]));
                boolean directed = edge.relType() != null
                        && (edge.relType().equals("S") || edge.relType().equals("A") || edge.relType().equals("J"));
                if (directed) {
                    drawArrow(g, seg[0], seg[1], seg[2], seg[3]);
                }
            }
            for (LayoutNode node : l.nodes()) {
                if ("PROPOSITION".equals(node.kind())) {
                    int x = (int) Math.round(node.x() - NODE_W / 2);
                    int y = (int) Math.round(node.y() - NODE_H / 2);
                    g.setColor(Color.WHITE);
                    g.fillRect(x, y, (int) NODE_W, (int) NODE_H);
                    g.setColor(new Color(0x1d4ed8));
                    g.setStroke(new BasicStroke(1.4f));
                    g.drawRect(x, y, (int) NODE_W, (int) NODE_H);
                    g.setColor(new Color(0x111827));
                    g.setFont(new java.awt.Font("Microsoft YaHei", java.awt.Font.BOLD, 15));
                    centered(g, String.valueOf(node.seqNo()), node.x(), node.y() + 5);
                } else {
                    drawRasterRelationGlyph(g, node);
                }
            }
        } else {
            g.setFont(new java.awt.Font("Microsoft YaHei", java.awt.Font.PLAIN, 14));
            g.drawString("本次导出未包含关系图", 28, 120);
        }
        g.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if ("jpg".equals(format)) {
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.92f);
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
                writer.setOutput(ios);
                writer.write(null, new IIOImage(img, null, null), param);
            } finally {
                writer.dispose();
            }
        } else {
            ImageIO.write(img, "png", out);
        }
        return out.toByteArray();
    }

    private static void drawRasterRelationGlyph(Graphics2D g, LayoutNode node) {
        int cx = (int) Math.round(node.x());
        int cy = (int) Math.round(node.y());
        int r = 20;
        g.setStroke(new BasicStroke(1.6f));
        if ("SOLID_CIRCLE".equals(node.shape())) {
            g.setColor(new Color(0x111827));
            g.fillOval(cx - r, cy - r, r * 2, r * 2);
        } else if ("HOLLOW_CIRCLE".equals(node.shape())) {
            g.setColor(Color.WHITE);
            g.fillOval(cx - r, cy - r, r * 2, r * 2);
            g.setColor(new Color(0x111827));
            g.drawOval(cx - r, cy - r, r * 2, r * 2);
        } else if ("PLUS_CIRCLE".equals(node.shape())) {
            g.setColor(Color.WHITE);
            g.fillOval(cx - r, cy - r, r * 2, r * 2);
            g.setColor(new Color(0x111827));
            g.drawOval(cx - r, cy - r, r * 2, r * 2);
            g.drawLine(cx - 11, cy, cx + 11, cy);
            g.drawLine(cx, cy - 11, cx, cy + 11);
        } else {
            g.setColor(Color.WHITE);
            g.fillRect(cx - 18, cy - 18, 36, 36);
            g.setColor(new Color(0x111827));
            g.drawRect(cx - 18, cy - 18, 36, 36);
            g.drawLine(cx - 18, cy - 18, cx + 18, cy + 18);
        }
    }

    private static void drawArrow(Graphics2D g, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 0.01) {
            return;
        }
        double ux = dx / len;
        double uy = dy / len;
        double head = 10;
        double px = -uy;
        double py = ux;
        java.awt.Polygon p = new java.awt.Polygon();
        p.addPoint((int) Math.round(x2), (int) Math.round(y2));
        p.addPoint((int) Math.round(x2 - ux * head + px * head * 0.45), (int) Math.round(y2 - uy * head + py * head * 0.45));
        p.addPoint((int) Math.round(x2 - ux * head - px * head * 0.45), (int) Math.round(y2 - uy * head - py * head * 0.45));
        g.fillPolygon(p);
    }

    private static void centered(Graphics2D g, String text, double cx, double baseline) {
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text);
        g.drawString(text, (int) Math.round(cx - w / 2.0), (int) Math.round(baseline));
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    // ------------------------------------------------------------------ ZIP

    public byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out, java.nio.charset.StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
