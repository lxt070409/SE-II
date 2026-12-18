package com.xilitai.teach;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 科研 / 教学数据物理隔离的静态契约验证（M3 横向职责：A+D 权限矩阵集成）。
 *
 * <p>设计说明书 8.1 约定：教学数据与科研标注库物理隔离——教学表前缀 {@code tch_}、
 * 科研表前缀 {@code res_}，共用 {@code sys_}（用户主数据等，非业务隔离边界）。
 *
 * <p>本类不连数据库，而是<b>静态断言各域 Mapper XML 的 SQL 表引用不越界</b>：
 * <ol>
 *   <li>教学侧（{@code mapper/teach/*.xml}）只允许引用 {@code tch_} 与 {@code sys_}，
 *       不得出现 {@code res_}；</li>
 *   <li>科研侧（{@code mapper/{adjudication,annotation,task}/*.xml}）只允许引用
 *       {@code res_} 与 {@code sys_}，不得出现 {@code tch_}。</li>
 * </ol>
 *
 * <p>这是「隔离」在数据访问层的第一道防线：即使将来某 Service 误注入对方 Mapper，
 * 本契约测试也会在 CI 立即失败，避免教学作答/比对数据与科研标注数据串库。</p>
 */
@DisplayName("科研/教学数据物理隔离（Mapper SQL 表引用不越界）")
class ResearchTeachingIsolationTest {

    /** 表名匹配：res_/tch_/sys_ 前缀 + 小写字母/数字/下划线。 */
    private static final Pattern TABLE_PATTERN =
            Pattern.compile("\\b(res|tch|sys)_[a-z0-9_]+");

    /** 教学侧 Mapper XML 目录（相对 backend/src/main/resources/mapper）。 */
    private static final List<String> TEACH_DIRS = List.of("teach");

    /** 科研侧 Mapper XML 目录。 */
    private static final List<String> RESEARCH_DIRS = List.of("adjudication", "annotation", "task");

    /** 不参与隔离断言的共享表（用户主数据，跨域只读引用）。 */
    private static final List<String> SHARED_PREFIXES = List.of("sys_");

    // ------------------------------------------------------------------ 工具

    /** 递归收集目录下所有 .xml 文件。 */
    private static List<Path> listXml(Path root, List<String> dirs) throws IOException {
        List<Path> result = new ArrayList<>();
        for (String dir : dirs) {
            Path p = root.resolve(dir);
            if (!Files.isDirectory(p)) {
                continue;
            }
            try (Stream<Path> stream = Files.walk(p)) {
                stream.filter(Files::isRegularFile)
                        .filter(f -> f.getFileName().toString().endsWith(".xml"))
                        .forEach(result::add);
            }
        }
        return result;
    }

    /** 提取文件内容中出现的全部 tch_/res_/sys_ 表名（去重）。 */
    private static List<String> tables(Path file) throws IOException {
        String content = Files.readString(file, StandardCharsets.UTF_8);
        Matcher m = TABLE_PATTERN.matcher(content);
        List<String> tables = new ArrayList<>();
        while (m.find()) {
            tables.add(m.group());
        }
        return tables.stream().distinct().toList();
    }

    /** 断言某表名的前缀落在允许集合内。 */
    private static boolean allowed(String table, List<String> allowedPrefixes) {
        for (String prefix : allowedPrefixes) {
            if (table.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ 教学侧

    @Test
    @DisplayName("教学侧 Mapper 只引用 tch_/sys_，不得引用任何 res_ 表")
    void teachMappersOnlyReferenceTeachTables(@TempDir Path tmp) throws IOException {
        Path mapperRoot = locateMapperRoot();

        for (Path file : listXml(mapperRoot, TEACH_DIRS)) {
            List<String> tables = tables(file);
            assertThat(tables)
                    .as("教学侧 Mapper 必须引用至少一张表: %s", file)
                    .isNotEmpty();

            List<String> violations = tables.stream()
                    .filter(t -> !allowed(t, SHARED_PREFIXES) && !t.startsWith("tch_"))
                    .toList();
            assertThat(violations)
                    .as("教学侧 Mapper %s 引用了越界表（只能 tch_/sys_）", file)
                    .isEmpty();
        }
    }

    // ------------------------------------------------------------------ 科研侧

    @Test
    @DisplayName("科研侧 Mapper 只引用 res_/sys_，不得引用任何 tch_ 表")
    void researchMappersOnlyReferenceResearchTables(@TempDir Path tmp) throws IOException {
        Path mapperRoot = locateMapperRoot();

        for (Path file : listXml(mapperRoot, RESEARCH_DIRS)) {
            List<String> tables = tables(file);
            assertThat(tables)
                    .as("科研侧 Mapper 必须引用至少一张表: %s", file)
                    .isNotEmpty();

            List<String> violations = tables.stream()
                    .filter(t -> !allowed(t, SHARED_PREFIXES) && !t.startsWith("res_"))
                    .toList();
            assertThat(violations)
                    .as("科研侧 Mapper %s 引用了越界表（只能 res_/sys_）", file)
                    .isEmpty();
        }
    }

    // ------------------------------------------------------------------ 双向隔离

    @Test
    @DisplayName("教学侧与科研侧表集合交集为空（除共享 sys_ 主数据）")
    void teachAndResearchTableSetsAreDisjoint(@TempDir Path tmp) throws IOException {
        Path mapperRoot = locateMapperRoot();

        List<String> teachTables = new ArrayList<>();
        for (Path file : listXml(mapperRoot, TEACH_DIRS)) {
            teachTables.addAll(tables(file));
        }
        List<String> researchTables = new ArrayList<>();
        for (Path file : listXml(mapperRoot, RESEARCH_DIRS)) {
            researchTables.addAll(tables(file));
        }

        List<String> teachOnly = teachTables.stream()
                .filter(t -> !t.startsWith("sys_")).distinct().toList();
        List<String> researchOnly = researchTables.stream()
                .filter(t -> !t.startsWith("sys_")).distinct().toList();

        List<String> overlap = teachOnly.stream()
                .filter(researchOnly::contains)
                .toList();

        assertThat(overlap)
                .as("教学侧与科研侧不应共享任何业务表（除 sys_ 主数据）")
                .isEmpty();
    }

    // ------------------------------------------------------------------ 定位 mapper 根目录

    /** 从测试运行目录向上定位 backend/src/main/resources/mapper。 */
    private Path locateMapperRoot() {
        Path cwd = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        List<Path> candidates = new ArrayList<>();

        // 直接命中 backend（mvn 从 backend/ 运行）
        candidates.add(cwd.resolve("src/main/resources/mapper"));
        // 从仓库根运行
        candidates.add(cwd.resolve("backend/src/main/resources/mapper"));
        // 从 backend/target/... 运行（surefire fork）
        candidates.add(cwd.resolve("../src/main/resources/mapper"));
        candidates.add(cwd.resolve("../../src/main/resources/mapper"));
        candidates.add(cwd.resolve("../../../src/main/resources/mapper"));

        for (Path candidate : candidates) {
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        // 兜底：从类路径资源位置反推
        Path resource = Path.of("src/main/resources/mapper");
        if (Files.isDirectory(resource)) {
            return resource;
        }
        throw new IllegalStateException(
                "无法定位 mapper 资源目录，user.dir=" + cwd.toAbsolutePath());
    }
}
