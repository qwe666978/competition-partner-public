package com.competitionpartner.common;

import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.*;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.*;

@Configuration
public class OpenApiConfig {
    @Bean OpenAPI accountOpenApi(@org.springframework.beans.factory.annotation.Value("${server.servlet.session.cookie.name:CP_SESSION}") String cookieName) {
        return new OpenAPI().info(new Info().title("竞赛搭子API").version("v1 / 0.1.0"))
            .components(new Components()
                .addSecuritySchemes("session",new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE).name(cookieName))
                .addSecuritySchemes("csrf",new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-CSRF-TOKEN")));
    }
    @Bean OpenApiCustomizer sessionAndCsrfDocumentation() {
        return api -> {
            api.path("/api/v1/auth/logout",new PathItem().post(new Operation().summary("退出并撤销当前会话")
                .responses(new ApiResponses().addApiResponse("204",new io.swagger.v3.oas.models.responses.ApiResponse().description("退出成功，无响应体")))));
            api.getPaths().forEach((path,item) -> item.readOperationsMap().forEach((method,operation) -> {
                var requirement=new SecurityRequirement();
                if (path.equals("/api/v1/me") || path.startsWith("/api/v1/me/") || path.startsWith("/api/v1/admin/")
                    || path.equals("/api/v1/notifications") || path.startsWith("/api/v1/notifications/")
                    || path.equals("/api/v1/profile-options") || path.endsWith("/logout")) requirement.addList("session");
                if (method!=PathItem.HttpMethod.GET) requirement.addList("csrf");
                if (!requirement.isEmpty()) operation.addSecurityItem(requirement);
            }));
        };
    }
}
