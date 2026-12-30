package com.xilitai.export.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenProposition;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenRelation;
import com.xilitai.adjudication.service.FrozenSnapshotQueryService.FrozenSampleContent;
import com.xilitai.export.service.ExportRenderer.ExportData;
import com.xilitai.export.service.ExportRenderer.Layout;
import com.xilitai.export.service.ExportRenderer.LayoutEdge;
import com.xilitai.export.service.ExportRenderer.LayoutNode;
import com.xilitai.export.vo.QualityStatItemVO;
import com.xilitai.export.vo.QualityStatsVO;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 导出渲染器：图示布局（含集合 / 嵌套 / 未单列表达式）、SVG / PNG / JPG / JSON / XLSX / 质量统计 XLSX。
 */
@DisplayName("导出渲染器 ExportRenderer")
class ExportRendererTest {

    private final ExportRenderer renderer = new ExportRenderer();
    private final ObjectMapper json = new ObjectMapper();

    // ------------------------------------------------------------------ 工厂

    private static FrozenProposition prop(int seq) {
        return new FrozenProposition(seq, seq * 10, seq * 10 + 8, "命题" + seq, "SF");
    }

    private static FrozenRelation rel(int seq, String type, String fromRef, String toRef, String expr) {
        return new FrozenRelation(seq, type, fromRef, toRef, expr);
    }

    private static ExportData data(List<FrozenProposition> props, List<FrozenRelation> rels) {
        FrozenSampleContent content = new FrozenSampleContent(7L, "原告提出诉讼请求……", "v1.2", props, rels);
        return new ExportData(7L, 3L, "TASK-20261201-01", "（2026）京01民终1234号", "v1.0", "v1.2",
                LocalDateTime.of(2026, 12, 30, 18, 0), content);
    }

    private static List<FrozenProposition> props(int n) {
        List<FrozenProposition> list = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            list.add(prop(i));
        }
        return list;
    }

    private static Map<String, LayoutNode> nodeMap(Layout layout) {
        Map<String, LayoutNode> map = new LinkedHashMap<>();
        for (LayoutNode node : layout.nodes()) {
            map.put(node.key(), node);
        }
        return map;
    }

    private static boolean hasEdge(Layout layout, String from, String to) {
        for (LayoutEdge e : layout.edges()) {
            if (e.from().equals(from) && e.to().equals(to)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ layout

    @Test
    @DisplayName("layout：命题环形分布，关系节点落在子节点质心内侧，边为 子节点→关系节点")
    void layoutPlacesPropositionsAndRelationNode() {
        ExportData d = data(props(4), List.of(rel(1, "S", "1", "2", "S(1,2)")));
        Layout l = renderer.layout(d);

        assertThat(l.width()).isEqualTo(1000);
        assertThat(l.height()).isEqualTo(720);
        assertThat(l.nodes()).hasSize(5);
        Map<String, LayoutNode> nodes = nodeMap(l);
        for (int i = 1; i <= 4; i++) {
            LayoutNode p = nodes.get("P" + i);
            assertThat(p.kind()).isEqualTo("PROPOSITION");
            assertThat(p.seqNo()).isEqualTo(i);
            assertThat(p.shape()).isEqualTo("BOX_NUMBER_ONLY");
            assertThat(p.x()).isBetween(90.0, 910.0);
            assertThat(p.y()).isBetween(100.0, 660.0);
        }
        // 4 个命题半径 130，圆心 (500, 376)：第 1 个在正上方
        assertThat(nodes.get("P1").x()).isCloseTo(500.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(nodes.get("P1").y()).isCloseTo(246.0, org.assertj.core.data.Offset.offset(0.01));

        LayoutNode rel = nodes.get("S(1,2)");
        assertThat(rel).isNotNull();
        assertThat(rel.kind()).isEqualTo("RELATION");
        assertThat(rel.relType()).isEqualTo("S");
        assertThat(rel.shape()).isEqualTo("SOLID_CIRCLE");
        assertThat(rel.x()).isBetween(90.0, 910.0);
        assertThat(rel.y()).isBetween(100.0, 660.0);

        assertThat(l.edges()).hasSize(2);
        assertThat(hasEdge(l, "P1", "S(1,2)")).isTrue();
        assertThat(hasEdge(l, "P2", "S(1,2)")).isTrue();
        assertThat(l.edges()).allMatch(e -> e.relType().equals("S"));
    }

    @Test
    @DisplayName("layout：关系类型到图元形状的映射 S/A/J/M/I")
    void layoutMapsRelationTypesToShapes() {
        ExportData d = data(props(4), List.of(
                rel(1, "S", "1", "2", "S(1,2)"),
                rel(2, "A", "1", "3", "A(1,3)"),
                rel(3, "J", "2", "3", "J(2,3)"),
                rel(4, "M", "1", "3", "M(1,3)"),
                rel(5, "I", "1", "4", "I(1,4)")));
        Map<String, LayoutNode> nodes = nodeMap(renderer.layout(d));

        assertThat(nodes.get("S(1,2)").shape()).isEqualTo("SOLID_CIRCLE");
        assertThat(nodes.get("A(1,3)").shape()).isEqualTo("HOLLOW_CIRCLE");
        assertThat(nodes.get("J(2,3)").shape()).isEqualTo("PLUS_CIRCLE");
        assertThat(nodes.get("M(1,3)").shape()).isEqualTo("PLUS_CIRCLE");
        assertThat(nodes.get("I(1,4)").shape()).isEqualTo("SLASHED_BOX");
    }

    @Test
    @DisplayName("layout：集合引用 {1,2} 展开为多个子节点")
    void layoutExpandsSetReferences() {
        ExportData d = data(props(3), List.of(rel(1, "S", "{1,2}", "3", "S({1,2},3)")));
        Layout l = renderer.layout(d);
        Map<String, LayoutNode> nodes = nodeMap(l);

        assertThat(nodes).containsKey("S({1,2},3)");
        assertThat(l.edges()).hasSize(3);
        assertThat(hasEdge(l, "P1", "S({1,2},3)")).isTrue();
        assertThat(hasEdge(l, "P2", "S({1,2},3)")).isTrue();
        assertThat(hasEdge(l, "P3", "S({1,2},3)")).isTrue();
    }

    @Test
    @DisplayName("layout：嵌套引用 J(4,5) 复用已定义的关系节点，形成 子关系→父关系 的边")
    void layoutLinksNestedRelationNode() {
        ExportData d = data(props(5), List.of(
                rel(1, "J", "4", "5", "J(4,5)"),
                rel(2, "M", "J(4,5)", "2", "M(J(4,5),2)")));
        Layout l = renderer.layout(d);

        assertThat(l.nodes()).hasSize(7);
        assertThat(hasEdge(l, "P4", "J(4,5)")).isTrue();
        assertThat(hasEdge(l, "P5", "J(4,5)")).isTrue();
        assertThat(hasEdge(l, "J(4,5)", "M(J(4,5),2)")).isTrue();
        assertThat(hasEdge(l, "P2", "M(J(4,5),2)")).isTrue();
        assertThat(l.edges()).hasSize(4);
    }

    @Test
    @DisplayName("layout：引用了快照未单列的关系表达式时补合成节点并继续展开")
    void layoutCreatesSyntheticRelationNode() {
        ExportData d = data(props(5), List.of(rel(1, "S", "1", "J(4,5)", "S(1,J(4,5))")));
        Layout l = renderer.layout(d);
        Map<String, LayoutNode> nodes = nodeMap(l);

        LayoutNode synthetic = nodes.get("J(4,5)");
        assertThat(synthetic).isNotNull();
        assertThat(synthetic.kind()).isEqualTo("RELATION");
        assertThat(synthetic.relType()).isEqualTo("J");
        assertThat(synthetic.shape()).isEqualTo("PLUS_CIRCLE");
        assertThat(hasEdge(l, "P4", "J(4,5)")).isTrue();
        assertThat(hasEdge(l, "P5", "J(4,5)")).isTrue();
        assertThat(hasEdge(l, "J(4,5)", "S(1,J(4,5))")).isTrue();
        assertThat(hasEdge(l, "P1", "S(1,J(4,5))")).isTrue();
    }

    @Test
    @DisplayName("layout：无法识别的引用被忽略，不阻断导出")
    void layoutIgnoresUnknownReferences() {
        ExportData d = data(props(2), List.of(
                rel(1, "S", "1", "不存在", "S(1,?)"),
                rel(2, "A", "99", "2", "A(99,2)")));
        Layout l = renderer.layout(d);

        assertThat(l.nodes()).hasSize(4);
        assertThat(hasEdge(l, "P1", "S(1,?)")).isTrue();
        assertThat(hasEdge(l, "P2", "A(99,2)")).isTrue();
        assertThat(l.edges()).hasSize(2);
    }

    @Test
    @DisplayName("layout：没有命题也没有关系时仍返回合法画布")
    void layoutHandlesEmptyContent() {
        Layout l = renderer.layout(data(List.of(), List.of()));
        assertThat(l.nodes()).isEmpty();
        assertThat(l.edges()).isEmpty();
        assertThat(l.width()).isEqualTo(1000);
        assertThat(l.height()).isEqualTo(720);
    }

    // ------------------------------------------------------------------ JSON

    @Test
    @DisplayName("json：输出冻结元数据、命题/关系与 layout，snake_case 字段与冻结 schema 版本")
    void jsonCarriesMetaContentAndLayout() throws IOException {
        ExportData d = data(props(3), List.of(rel(1, "S", "1", "2", "S(1,2)")));
        JsonNode root = json.readTree(renderer.json(d));

        assertThat(root.get("doc_id").asLong()).isEqualTo(7L);
        assertThat(root.get("case_no").asText()).isEqualTo("（2026）京01民终1234号");
        assertThat(root.get("guide_version").asText()).isEqualTo("v1.2");
        assertThat(root.get("frozen_at").asText()).isEqualTo("2026-12-30T18:00:00");
        assertThat(root.get("xilitai_schema").asText()).isEqualTo("xilitai.export.v1");
        assertThat(root.get("propositions")).hasSize(3);
        assertThat(root.get("propositions").get(0).get("seqNo").asInt()).isEqualTo(1);
        assertThat(root.get("propositions").get(0).get("charStart").asInt()).isEqualTo(10);
        assertThat(root.get("propositions").get(0).get("labelCode").asText()).isEqualTo("SF");
        assertThat(root.get("relations")).hasSize(1);
        assertThat(root.get("relations").get(0).get("formalExpr").asText()).isEqualTo("S(1,2)");
        assertThat(root.get("layout").get("width").asInt()).isEqualTo(1000);
        assertThat(root.get("layout").get("nodes")).hasSize(4);
        assertThat(root.get("layout").get("edges")).hasSize(2);
    }

    @Test
    @DisplayName("json：frozenAt 为空时 frozen_at 为 null 而不报错")
    void jsonToleratesNullFrozenAt() throws IOException {
        ExportData d = new ExportData(7L, 3L, "T", "C", "v1", "v1.2", null,
                new FrozenSampleContent(7L, "t", "v1.2", List.of(), List.of()));
        JsonNode root = json.readTree(renderer.json(d));
        assertThat(root.get("frozen_at").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ XLSX

    @Test
    @DisplayName("xlsx：四个工作表、首行冻结、命题/标签/关系数据与表头一致")
    void xlsxWritesAllSheets() throws IOException {
        ExportData d = data(List.of(
                        prop(1), prop(2),
                        new FrozenProposition(3, 30, 38, "命题3", "GM-L")),
                List.of(rel(1, "S", "1", "2", "S(1,2)"), rel(2, "I", "1", "3", "I(1,3)")));
        byte[] bytes = renderer.xlsx(d);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(4);
            assertThat(wb.getSheetName(0)).isEqualTo("命题列表");
            assertThat(wb.getSheetName(1)).isEqualTo("标签明细");
            assertThat(wb.getSheetName(2)).isEqualTo("关系矩阵");
            assertThat(wb.getSheetName(3)).isEqualTo("关系列表");

            Sheet props = wb.getSheet("命题列表");
            assertThat(props.getRow(0).getCell(0).getStringCellValue()).isEqualTo("序号");
            assertThat(props.getLastRowNum()).isEqualTo(3);
            assertThat(props.getRow(3).getCell(4).getStringCellValue()).isEqualTo("GM-L");
            assertThat(props.getPaneInformation().isFreezePane()).isTrue();
            assertThat(props.getPaneInformation().getHorizontalSplitPosition()).isEqualTo((short) 1);

            Sheet labels = wb.getSheet("标签明细");
            // SF ×2、GM-L ×1；合计行共 4 行数据（表头 + 3 行）
            assertThat(labels.getLastRowNum()).isEqualTo(3);
            assertThat(labels.getRow(1).getCell(0).getStringCellValue()).isEqualTo("GM-L");
            assertThat(labels.getRow(1).getCell(1).getStringCellValue()).isEqualTo("GM");
            assertThat(labels.getRow(1).getCell(2).getStringCellValue()).isEqualTo("1");
            assertThat(labels.getRow(1).getCell(3).getStringCellValue()).isEqualTo("33.33%");
            assertThat(labels.getRow(2).getCell(0).getStringCellValue()).isEqualTo("SF");
            assertThat(labels.getRow(2).getCell(3).getStringCellValue()).isEqualTo("66.67%");
            assertThat(labels.getRow(3).getCell(0).getStringCellValue()).isEqualTo("合计");
            assertThat(labels.getRow(3).getCell(2).getStringCellValue()).isEqualTo("3");

            Sheet matrix = wb.getSheet("关系矩阵");
            assertThat(matrix.getRow(0).getCell(1).getStringCellValue()).isEqualTo("P1");
            assertThat(matrix.getRow(1).getCell(2).getStringCellValue()).isEqualTo("S");
            assertThat(matrix.getRow(1).getCell(3).getStringCellValue()).isEqualTo("I");

            Sheet rels = wb.getSheet("关系列表");
            assertThat(rels.getLastRowNum()).isEqualTo(2);
            assertThat(rels.getRow(1).getCell(1).getStringCellValue()).isEqualTo("S");
            assertThat(rels.getRow(1).getCell(4).getStringCellValue()).isEqualTo("S(1,2)");
            assertThat(rels.getRow(2).getCell(1).getStringCellValue()).isEqualTo("I");
        }
    }

    @Test
    @DisplayName("qualityXlsx：页首给出统计口径/筛选/时点/样本量，百分数保留两位小数")
    void qualityXlsxWritesMetaAndRows() throws IOException {
        Map<String, Integer> byLabel = new LinkedHashMap<>();
        byLabel.put("SF", 2);
        Map<String, Integer> byRel = new LinkedHashMap<>();
        byRel.put("S", 1);
        QualityStatItemVO item = new QualityStatItemVO(7L, List.of(11L, 12L), 0.8, 0.75, 0.775,
                12, true, 2, false, "FROZEN", byLabel, byRel, 20, 15, 0.75, 0.5, 4.25);
        QualityStatsVO stats = new QualityStatsVO("TASK", 3L, LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31), null, LocalDateTime.of(2026, 12, 30, 18, 0),
                List.of(item), 5, 3, 99L, 5);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(renderer.qualityXlsx(stats)))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(6);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("统计口径");
            assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).contains("一致率=匹配项数/统一文本总项数");
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).contains("dimension=TASK").contains("taskId=3")
                    .contains("from=2026-12-01").contains("to=2026-12-31");
            assertThat(sheet.getRow(2).getCell(1).getStringCellValue()).isEqualTo("2026-12-30 18:00:00");
            assertThat(sheet.getRow(3).getCell(1).getStringCellValue()).contains("参与统计文书数=5")
                    .contains("完全一致文书数=3").contains("样本阈值=5");
            Row head = sheet.getRow(5);
            assertThat(head.getCell(0).getStringCellValue()).isEqualTo("对象");
            assertThat(head.getCell(2).getStringCellValue()).isEqualTo("命题一致率");
            assertThat(head.getCell(6).getStringCellValue()).isEqualTo("可比性");
            assertThat(head.getCell(15).getStringCellValue()).isEqualTo("关系分歧分布");

            Row row = sheet.getRow(6);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("文书 #7");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("80.00%");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("75.00%");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("77.50%");
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("12");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("可比");
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("否");
            assertThat(row.getCell(14).getStringCellValue()).contains("SF=2");
            assertThat(row.getCell(15).getStringCellValue()).contains("S=1");
        }
    }

    @Test
    @DisplayName("qualityXlsx：百分比为空时留空、样本不足时显式说明")
    void qualityXlsxToleratesNulls() throws IOException {
        QualityStatItemVO item = new QualityStatItemVO(null, List.<Long>of(), null, null, null,
                3, false, null, null, null, null, null, null, null, null, null, null);
        QualityStatsVO stats = new QualityStatsVO("TASK", null, null, null, null,
                LocalDateTime.of(2026, 12, 30, 18, 0), List.of(item), 1, 0, null, 5);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(renderer.qualityXlsx(stats)))) {
            Sheet sheet = wb.getSheetAt(0);
            Row row = sheet.getRow(6);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("任务 #全部");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("样本不足，参考性有限");
        }
    }

    // ------------------------------------------------------------------ SVG / PNG / JPG

    @Test
    @DisplayName("svg：关系图含图元节点、连线与有向箭头；无向关系不画箭头")
    void svgDrawsNodesEdgesAndGlyphs() {
        ExportData d = data(props(3), List.of(
                rel(1, "S", "1", "2", "S(1,2)"),
                rel(2, "M", "1", "2", "M(1,2)"),
                rel(3, "A", "2", "3", "A(2,3)"),
                rel(4, "I", "1", "3", "I(1,3)"),
                rel(5, "J", "1", "3", "J(1,3)")));
        String svg = new String(renderer.svg(d, true), StandardCharsets.UTF_8);

        assertThat(svg).contains("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1000\" height=\"720\"");
        assertThat(svg).contains("data-key=\"P1\"").contains("data-shape=\"BOX_NUMBER_ONLY\"");
        assertThat(svg).contains("data-key=\"S(1,2)\"").contains("data-shape=\"SOLID_CIRCLE\"");
        assertThat(svg).contains("data-shape=\"PLUS_CIRCLE\"");
        assertThat(svg).contains("<circle cx=").contains("<rect x=");

        // 有向：S/A/J 带 marker-end；无向：M/I 不带
        assertThat(edgeLine(svg, "P1", "S(1,2)")).contains("marker-end");
        assertThat(edgeLine(svg, "P2", "A(2,3)")).contains("marker-end");
        assertThat(edgeLine(svg, "P1", "J(1,3)")).contains("marker-end");
        assertThat(edgeLine(svg, "P1", "M(1,2)")).doesNotContain("marker-end");
        assertThat(edgeLine(svg, "P1", "I(1,3)")).doesNotContain("marker-end");
    }

    private static String edgeLine(String svg, String from, String to) {
        Pattern p = Pattern.compile("<line data-edge-from=\"" + Pattern.quote(from)
                + "\" data-edge-to=\"" + Pattern.quote(to) + "\"[^>]*>");
        Matcher m = p.matcher(svg);
        assertThat(m.find()).as("edge %s -> %s", from, to).isTrue();
        return m.group();
    }

    @Test
    @DisplayName("svg：includeRelationDiagram=false 时不输出图元，只输出提示文字")
    void svgWithoutDiagramOnlyHasNotice() {
        ExportData d = data(props(2), List.of(rel(1, "S", "1", "2", "S(1,2)")));
        String svg = new String(renderer.svg(d, false), StandardCharsets.UTF_8);

        assertThat(svg).contains("本次导出未包含关系图");
        assertThat(svg).doesNotContain("data-key=");
        assertThat(svg).doesNotContain("<line data-edge-from=");
    }

    @Test
    @DisplayName("png/jpg：2 倍分辨率光栅化，无关系图时也生成合法图片")
    void rasterRendersAtDoubleResolution() throws IOException {
        ExportData d = data(props(3), List.of(rel(1, "S", "1", "2", "S(1,2)")));
        byte[] png = renderer.png(d, true);
        byte[] jpg = renderer.jpg(d, true);

        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(img).isNotNull();
        assertThat(img.getWidth()).isEqualTo(2000);
        assertThat(img.getHeight()).isEqualTo(1440);

        BufferedImage jimg = ImageIO.read(new ByteArrayInputStream(jpg));
        assertThat(jimg).isNotNull();
        assertThat(jimg.getWidth()).isEqualTo(2000);
        assertThat(jimg.getHeight()).isEqualTo(1440);

        byte[] plain = renderer.png(d, false);
        BufferedImage pimg = ImageIO.read(new ByteArrayInputStream(plain));
        assertThat(pimg).isNotNull();
        assertThat(pimg.getWidth()).isEqualTo(2000);
    }

    @Test
    @DisplayName("zip：按条目打包并保留字节内容")
    void zipWritesEntries() throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("a.json", "{\"a\":1}".getBytes(StandardCharsets.UTF_8));
        entries.put("dir/b.txt", "hello".getBytes(StandardCharsets.UTF_8));
        byte[] bytes = renderer.zip(entries);

        Map<String, String> back = new LinkedHashMap<>();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                back.put(e.getName(), new String(zin.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(back).containsEntry("a.json", "{\"a\":1}").containsEntry("dir/b.txt", "hello");
    }
}
