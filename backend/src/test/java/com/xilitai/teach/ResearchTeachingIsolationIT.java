package com.xilitai.teach;

import com.xilitai.teach.SampleRequest.CreateSample;
import com.xilitai.teach.SampleRequest.SampleItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 科研 / 教学数据物理隔离的<b>真库集成验证</b>（M4 出口条件：科研/教学隔离验证）。
 *
 * <p>M3 的 {@link ResearchTeachingIsolationTest} 是静态契约层——扫描 Mapper XML 的 SQL
 * 表引用断言不越界。本类把隔离验证推进到<b>行为层</b>，打到真库上证明两件事：
 * <ol>
 *   <li><b>架构层</b>：{@code tch_} / {@code res_} / {@code sys_} 三域表集合在
 *       {@code information_schema} 中真实存在、数量正确、互不相交；</li>
 *   <li><b>行为层</b>：教学域核心写入（{@link SampleService#createSample}）只落
 *       {@code tch_*} 表，{@code res_*} 科研表行数零变化——「教学数据不进科研标注库」。</li>
 * </ol>
 *
 * <p>运行条件同其它门控真库测试：环境变量 {@code XILITAI_DB_IT=1} + 已导入 schema.sql
 * 与 seed.sql 的 MySQL 8（CI 的 Backend job 已注入）。未设置时整类跳过，不影响本地
 * {@code mvn -B test}。</p>
 *
 * <p>写操作用 {@code @Transactional} 回滚，测试数据不外泄。</p>
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "XILITAI_DB_IT", matches = "1")
@TestPropertySource(properties = "spring.main.banner-mode=off")
@Transactional
@DisplayName("科研/教学数据物理隔离（真库集成验证）")
class ResearchTeachingIsolationIT {

    /** 各域表数量（与 README 数据归属 / schema.sql 对齐）。 */
    private static final int RES_TABLE_COUNT = 22;
    private static final int TCH_TABLE_COUNT = 13;
    private static final int SYS_TABLE_COUNT = 4;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SampleService sampleService;

    // ------------------------------------------------------------------ 架构层

    @Test
    @DisplayName("真库中 tch_/res_/sys_ 三域表数量正确且互不相交")
    void tableDomainsAreDisjointInRealDatabase() {
        List<String> tchTables = listTablesByPrefix("tch_");
        List<String> resTables = listTablesByPrefix("res_");
        List<String> sysTables = listTablesByPrefix("sys_");

        assertThat(tchTables)
                .as("教学域表数量应为 %d", TCH_TABLE_COUNT)
                .hasSize(TCH_TABLE_COUNT);
        assertThat(resTables)
                .as("科研域表数量应为 %d", RES_TABLE_COUNT)
                .hasSize(RES_TABLE_COUNT);
        assertThat(sysTables)
                .as("共享主数据表数量应为 %d", SYS_TABLE_COUNT)
                .hasSize(SYS_TABLE_COUNT);

        // 三域表名两两无交集（物理隔离：一张表不能既属教学又属科研）
        assertThat(tchTables.stream().filter(resTables::contains).toList())
                .as("教学域与科研域不应共享任何表")
                .isEmpty();
        assertThat(tchTables.stream().filter(sysTables::contains).toList())
                .as("教学域与 sys_ 主数据不应重名")
                .isEmpty();
        assertThat(resTables.stream().filter(sysTables::contains).toList())
                .as("科研域与 sys_ 主数据不应重名")
                .isEmpty();
    }

    @Test
    @DisplayName("教学域 13 张 tch_ 表在真库中逐一存在")
    void teachTablesExistInRealDatabase() {
        List<String> tchTables = listTablesByPrefix("tch_");
        List<String> expected = List.of(
                "tch_sample", "tch_sample_version", "tch_sample_item",
                "tch_exercise", "tch_exercise_target",
                "tch_answer", "tch_answer_item",
                "tch_comparison", "tch_comparison_item",
                "tch_followup", "tch_report",
                "tch_class", "tch_class_member");

        assertThat(tchTables)
                .as("教学域 13 张表应全部存在（缺表或多余表均视为隔离边界破坏）")
                .containsExactlyInAnyOrderElementsOf(expected);
    }

    // ------------------------------------------------------------------ 行为层

    @Test
    @DisplayName("教学域写操作只落 tch_ 表，科研表行数零变化")
    void teachWriteDoesNotTouchResearchTables() {
        // 记录写前科研表总行数（逐表统计，快照科研侧全量状态）
        List<String> resTables = listTablesByPrefix("res_");
        java.util.Map<String, Long> before = countRows(resTables);

        // 教学域核心写入：自编样例（不依赖冻结快照），走 persistSample 落三张 tch_ 表
        long sampleId = sampleService.createSample(4L, new CreateSample(
                "隔离验证样例",
                "A",
                null,
                "GUIDE-2026.1",
                "隔离验证原文快照，用于证明教学域写入不进入科研标注库。".repeat(8),
                List.of(
                        new SampleItem("P", 1, 0, 5, "GM", "GM-01", null, null, null, "命题一说明"),
                        new SampleItem("P", 2, 5, 10, "GM", "GM-02", null, null, null, "命题二说明"),
                        new SampleItem("P", 3, 10, 15, "SM", "SM-01", null, null, null, "命题三说明"),
                        new SampleItem("R", 1, null, null, null, null, "S", "1", "2", "关系一说明"))));
        assertThat(sampleId).isPositive();

        // 教学侧新增了样例与版本
        Integer sampleCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM tch_sample WHERE sample_id = ?", Integer.class, sampleId);
        assertThat(sampleCount).as("教学样例应写入 tch_sample").isEqualTo(1);

        // 科研侧每张表行数均未变化（教学写入不碰任何 res_ 表）
        java.util.Map<String, Long> after = countRows(resTables);
        for (String table : resTables) {
            assertThat(after.get(table))
                    .as("教学域写入后科研表 %s 行数不应变化（before=%d）", table, before.get(table))
                    .isEqualTo(before.get(table));
        }
    }

    // ------------------------------------------------------------------ 工具

    /** 查询 information_schema 中指定前缀的所有表名（当前连接库）。 */
    private List<String> listTablesByPrefix(String prefix) {
        return jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_name LIKE ? "
                        + "ORDER BY table_name",
                String.class, prefix + "%");
    }

    /** 逐表统计行数，返回 table_name -> count 的映射。 */
    private java.util.Map<String, Long> countRows(List<String> tables) {
        java.util.Map<String, Long> counts = new java.util.LinkedHashMap<>();
        for (String table : tables) {
            Long count = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM " + table, Long.class);
            counts.put(table, count);
        }
        return counts;
    }
}
