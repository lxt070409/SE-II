package com.xilitai.persistence;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.test.context.TestPropertySource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 上下文装配自检（不需要数据库）。
 *
 * <p>存在意义：仓库此前只有纯 Mockito 单测，Spring 上下文从未真正装配过，因此
 * 「mapper 接口没被注册成 bean」这类致命装配缺陷可以一路通过 CI。实证：
 * {@code AnnotationDraftMapper} 缺 {@code @Mapper}，而 {@code XilitaiApplication} 的
 * {@code @MapperScan(..., annotationClass = Mapper.class)} 只登记带注解的接口，
 * 导致 {@code AnnotationDraftService} 注入失败、整个后端无法启动（CI 日志 2026-12-15）。
 *
 * <p>本类用「每个 mapper XML 的 namespace 接口都必须有对应 bean」这条不变式来兜住该类缺陷：
 * 数据源指向不可达地址并让 Hikari 延迟建池，因此不需要真实 MySQL，任何提交都会执行。
 * 真库语义验证仍由 {@link SchemaConsistencyIT}（XILITAI_DB_IT=1）承担。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.main.banner-mode=off",
        "spring.datasource.url=jdbc:mysql://127.0.0.1:1/xilitai?connectTimeout=1&socketTimeout=1"
                + "&allowPublicKeyRetrieval=true&useSSL=false",
        "spring.datasource.username=boot-check",
        "spring.datasource.password=boot-check",
        "spring.datasource.hikari.initialization-fail-timeout=-1",
        "spring.datasource.hikari.minimum-idle=0",
        "spring.datasource.hikari.maximum-pool-size=1",
        "spring.sql.init.mode=never",
        "logging.level.root=WARN"
})
@DisplayName("Spring 上下文装配自检（无数据库依赖）")
class ApplicationContextTest {

    private static final Pattern NAMESPACE = Pattern.compile("namespace\\s*=\\s*\"([^\"]+)\"");

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("每个 mapper XML 的 namespace 接口都注册为 bean")
    void everyMapperNamespaceHasABean() throws IOException {
        Set<String> namespaces = mapperNamespaces();
        assertFalse(namespaces.isEmpty(), "未扫到任何 mapper XML，检查 backend/src/main/resources/mapper 配置");
        for (String namespace : namespaces) {
            Class<?> mapperType;
            try {
                mapperType = Class.forName(namespace);
            } catch (ClassNotFoundException ex) {
                fail(namespace + " 在 XML 中声明了 namespace，但 classpath 上没有对应接口");
                continue;
            }
            assertTrue(context.getBeanNamesForType(mapperType).length > 0,
                    namespace + " 没有注册为 bean——接口需带 @Mapper，"
                            + "否则 @MapperScan(annotationClass = Mapper.class) 会跳过它，Service 注入即失败");
        }
    }

    @Test
    @DisplayName("标注域 Service 与其 mapper 依赖同时存在（历史上此处静默失败）")
    void annotationDomainIsWired() throws ClassNotFoundException {
        Class<?> mapperType = Class.forName("com.xilitai.annotation.mapper.AnnotationDraftMapper");
        Class<?> serviceType = Class.forName("com.xilitai.annotation.service.AnnotationDraftService");
        assertTrue(context.getBeanNamesForType(mapperType).length > 0, "AnnotationDraftMapper 未注册");
        assertTrue(context.getBeanNamesForType(serviceType).length > 0, "AnnotationDraftService 未注册");
    }

    private Set<String> mapperNamespaces() throws IOException {
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath*:mapper/**/*.xml");
        Set<String> namespaces = new LinkedHashSet<>();
        for (Resource resource : resources) {
            try (InputStream in = resource.getInputStream()) {
                Matcher matcher = NAMESPACE.matcher(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                if (matcher.find()) {
                    namespaces.add(matcher.group(1));
                }
            }
        }
        return namespaces;
    }
}
