package com.xilitai.export.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenProposition;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenRelation;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenSampleContent;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * UC-17 导出产物渲染器：JSON / XLSX / SVG / PNG / JPG / ZIP。
 *
 * <p>所有格式都从已冻结快照派生，不读取进行中的标注版本；文字不依赖外部字体文件，
 * SVG 声明 font-family，PNG/JPG 用 Java2D 以 2 倍分辨率栅格化。</p>
 */
@Component
public class ExportRenderer {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final DateTimeFormatter ISO_LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private static final int CANVAS_W = 1000;
    private static final int CANVAS_H = 720;
    private static final double NODE_W = 86;
    private static final double NODE_H = 46;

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
        return JSON.writeValueAsBytes(root);
    }

    // ------------------------------------------------------------------ XLSX

    public byte[] xlsx(ExportData data) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle header = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font bold = wb.createFont();
            bold.setBold(true);
            header.setFont(bold);
            header.setAlignment(HorizontalAlignment.CENTER);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setBorderBottom(BorderStyle.THIN);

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

            // 3. 关系矩阵（行 = 起点命题序号，列 = 终点命题序号）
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
                Integer from = firstNumber(rel.fromRef());
                Integer to = firstNumber(rel.toRef());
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

    private record Node(int seq, double cx, double cy) {
    }

    private record Link(String relType, String formalExpr, Node from, Node to, boolean directed) {
    }

    private record Layout(List<Node> nodes, List<Link> links, List<FrozenProposition> props) {
    }

    private Layout layout(ExportData data) {
        List<FrozenProposition> props = data.content().propositions();
        int n = props.size();
        double cx = CANVAS_W / 2.0;
        double cy = CANVAS_H / 2.0 + 16;
        double radius = n <= 1 ? 0 : Math.min(230, Math.max(120, n * 26));
        List<Node> nodes = new ArrayList<>();
        Map<Integer, Node> bySeq = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            double angle = n == 0 ? 0 : (-Math.PI / 2 + 2 * Math.PI * i / n);
            Node node = new Node(props.get(i).seqNo(), cx + radius * Math.cos(angle), cy + radius * Math.sin(angle));
            nodes.add(node);
            bySeq.put(node.seq(), node);
        }
        List<Link> links = new ArrayList<>();
        for (FrozenRelation rel : data.content().relations()) {
            Integer from = firstNumber(rel.fromRef());
            Integer to = firstNumber(rel.toRef());
            if (from == null || to == null) {
                continue;
            }
            Node a = bySeq.get(from);
            Node b = bySeq.get(to);
            if (a == null || b == null || a == b) {
                continue;
            }
            boolean directed = rel.relType() != null
                    && (rel.relType().equals("S") || rel.relType().equals("A") || rel.relType().equals("J"));
            links.add(new Link(rel.relType(), rel.formalExpr(), a, b, directed));
        }
        return new Layout(nodes, links, props);
    }

    private static Integer firstNumber(String ref) {
        if (ref == null) {
            return null;
        }
        Matcher m = Pattern.compile("\\d+").matcher(ref);
        return m.find() ? Integer.parseInt(m.group()) : null;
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
            for (Link link : l.links()) {
                double[] seg = segment(link);
                sb.append("  <line x1=\"").append(fmt(seg[0])).append("\" y1=\"").append(fmt(seg[1]))
                        .append("\" x2=\"").append(fmt(seg[2])).append("\" y2=\"").append(fmt(seg[3]))
                        .append("\" stroke=\"#1f2937\" stroke-width=\"1.4\"")
                        .append(link.directed() ? " marker-end=\"url(#arrow)\"" : "")
                        .append("/>\n");
                double mx = (seg[0] + seg[2]) / 2;
                double my = (seg[1] + seg[3]) / 2;
                String label = link.relType() == null ? "" : link.relType();
                sb.append("  <rect x=\"").append(fmt(mx - 13)).append("\" y=\"").append(fmt(my - 13))
                        .append("\" width=\"26\" height=\"20\" rx=\"4\" fill=\"#ffffff\" stroke=\"#9ca3af\" stroke-width=\"0.8\"/>\n");
                sb.append("  <text x=\"").append(fmt(mx)).append("\" y=\"").append(fmt(my + 3))
                        .append("\" text-anchor=\"middle\" font-size=\"12\" font-weight=\"bold\" fill=\"#111827\">")
                        .append(esc(label)).append("</text>\n");
            }
            for (Node node : l.nodes()) {
                double x = node.cx() - NODE_W / 2;
                double y = node.cy() - NODE_H / 2;
                sb.append("  <rect x=\"").append(fmt(x)).append("\" y=\"").append(fmt(y)).append("\" width=\"")
                        .append((int) NODE_W).append("\" height=\"").append((int) NODE_H)
                        .append("\" rx=\"6\" fill=\"#eff6ff\" stroke=\"#1d4ed8\" stroke-width=\"1.4\"/>\n");
                sb.append("  <text x=\"").append(fmt(node.cx())).append("\" y=\"").append(fmt(node.cy() - 2))
                        .append("\" text-anchor=\"middle\" font-size=\"15\" font-weight=\"bold\" fill=\"#111827\">")
                        .append(node.seq()).append("</text>\n");
                sb.append("  <text x=\"").append(fmt(node.cx())).append("\" y=\"").append(fmt(node.cy() + 16))
                        .append("\" text-anchor=\"middle\" font-size=\"11\" fill=\"#4b5563\">")
                        .append(esc(labelOf(l, node.seq()))).append("</text>\n");
            }
        } else {
            sb.append("  <text x=\"28\" y=\"120\" font-size=\"14\" fill=\"#6b7280\">本次导出未包含关系图</text>\n");
        }
        sb.append("</svg>\n");
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String labelOf(Layout l, int seq) {
        for (FrozenProposition p : l.props()) {
            if (p.seqNo() == seq) {
                return p.labelCode() == null ? "" : p.labelCode();
            }
        }
        return "";
    }

    private static double[] segment(Link link) {
        double x1 = link.from().cx();
        double y1 = link.from().cy();
        double x2 = link.to().cx();
        double y2 = link.to().cy();
        double dx = x2 - x1;
        double dy = y2 - y1;
        double len = Math.sqrt(dx * dx + dy * dy);
        if (len < 0.001) {
            return new double[]{x1, y1, x2, y2};
        }
        double ux = dx / len;
        double uy = dy / len;
        // 与矩形边界相交的近似距离：沿方向取到框边的距离
        double t1 = halfExtent(ux, uy);
        double t2 = halfExtent(ux, uy);
        return new double[]{x1 + ux * t1, y1 + uy * t1, x2 - ux * t2, y2 - uy * t2};
    }

    private static double halfExtent(double ux, double uy) {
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
            for (Link link : l.links()) {
                double[] seg = segment(link);
                g.setColor(new Color(0x1f2937));
                g.setStroke(new BasicStroke(1.4f));
                g.drawLine((int) Math.round(seg[0]), (int) Math.round(seg[1]),
                        (int) Math.round(seg[2]), (int) Math.round(seg[3]));
                if (link.directed()) {
                    drawArrow(g, seg[0], seg[1], seg[2], seg[3]);
                }
                double mx = (seg[0] + seg[2]) / 2;
                double my = (seg[1] + seg[3]) / 2;
                g.setColor(Color.WHITE);
                g.fillRect((int) Math.round(mx - 13), (int) Math.round(my - 13), 26, 20);
                g.setColor(new Color(0x9ca3af));
                g.drawRect((int) Math.round(mx - 13), (int) Math.round(my - 13), 26, 20);
                g.setColor(new Color(0x111827));
                g.setFont(new java.awt.Font("Microsoft YaHei", java.awt.Font.BOLD, 12));
                centered(g, nvl(link.relType()), mx, my + 3);
            }
            for (Node node : l.nodes()) {
                int x = (int) Math.round(node.cx() - NODE_W / 2);
                int y = (int) Math.round(node.cy() - NODE_H / 2);
                g.setColor(new Color(0xeff6ff));
                g.fillRoundRect(x, y, (int) NODE_W, (int) NODE_H, 8, 8);
                g.setColor(new Color(0x1d4ed8));
                g.setStroke(new BasicStroke(1.4f));
                g.drawRoundRect(x, y, (int) NODE_W, (int) NODE_H, 8, 8);
                g.setColor(new Color(0x111827));
                g.setFont(new java.awt.Font("Microsoft YaHei", java.awt.Font.BOLD, 15));
                centered(g, String.valueOf(node.seq()), node.cx(), node.cy() - 2);
                g.setColor(new Color(0x4b5563));
                g.setFont(new java.awt.Font("Microsoft YaHei", java.awt.Font.PLAIN, 11));
                centered(g, labelOf(l, node.seq()), node.cx(), node.cy() + 16);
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
