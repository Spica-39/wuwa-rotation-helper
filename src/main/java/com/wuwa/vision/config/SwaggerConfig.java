package com.wuwa.vision.config;

import com.github.xiaoymin.knife4j.spring.annotations.EnableKnife4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import springfox.documentation.builders.ApiInfoBuilder;
import springfox.documentation.builders.PathSelectors;
import springfox.documentation.builders.RequestHandlerSelectors;
import springfox.documentation.service.ApiInfo;
import springfox.documentation.spi.DocumentationType;
import springfox.documentation.spring.web.plugins.Docket;

/**
 * Swagger / Knife4j 配置
 *
 * <p>Knife4j 文档入口：
 * <ul>
 *   <li>Knife4j UI：<a href="http://localhost:18080/doc.html">http://localhost:18080/doc.html</a></li>
 *   <li>Swagger UI：<a href="http://localhost:18080/swagger-ui/index.html">http://localhost:18080/swagger-ui/index.html</a></li>
 *   <li>OpenAPI v2 JSON：<a href="http://localhost:18080/v2/api-docs">http://localhost:18080/v2/api-docs</a></li>
 * </ul>
 */
@Configuration
@EnableKnife4j
public class SwaggerConfig {

    private final AppProperties appProperties;

    public SwaggerConfig(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    @Bean
    public Docket apiDocket() {
        return new Docket(DocumentationType.SWAGGER_2)
                .apiInfo(apiInfo())
                .select()
                .apis(RequestHandlerSelectors.basePackage("com.wuwa.vision.controller"))
                .paths(PathSelectors.any())
                .build();
    }

    private ApiInfo apiInfo() {
        return new ApiInfoBuilder()
                .title("Wuwa Rotation Helper API")
                .description("鸣潮视觉辅助 — 本地识图 + 悬浮窗 + Web 配置面板")
                .version(appProperties.getVersion())
                .build();
    }
}
