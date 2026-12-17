package com.wuwa.vision.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用元信息配置。
 *
 * <p>绑定 {@code application.yml} 中 {@code app} 前缀下的属性，例如 {@code app.version}。
 * 版本号唯一来源是 {@code pom.xml} 的 {@code <version>}：Maven 构建时通过资源过滤注入
 * {@code application.yml}，这里只负责读取，不要在 Java 里硬编码。
 *
 * <p>启动日志、Swagger、{@code /api/system/status} 都从 {@link #getVersion()} 取版本号，
 * 不要再写死。修改版本只改 {@code pom.xml}。
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    /**
     * 应用版本号，形如 {@code 0.7.0}。
     */
    private String version;
}
