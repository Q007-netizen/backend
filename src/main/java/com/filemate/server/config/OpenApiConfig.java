package com.filemate.server.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI fileMateOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("FileMate Backend API")
                        .version("1.0.0")
                        .description("FileMate Android 文件管理助手后端接口"))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("输入 JWT Access Token")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
