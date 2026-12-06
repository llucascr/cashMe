package com.cashme.security;

import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

@Configuration
@OpenAPIDefinition(
        info = @Info(title = "CashMe API", version = "v1",
                description = "Finanças pessoais: contas, cartões, lançamentos, saldo projetado e diário disponível. "
                        + "Valores em centavos; datas no formato AAAA-MM-DD."),
        security = @SecurityRequirement(name = "bearer"))
@SecurityScheme(name = "bearer", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class OpenApiConfig {

    /**
     * operationId estável para os clientes gerados (iOS, TypeScript): prefixo do controller + nome do método,
     * por exemplo AccountController.list vira accountList. Sem isso o springdoc gera get_1, get_2... conforme a
     * ordem de carga, e os nomes mudam a cada controller novo.
     */
    @Bean
    OperationCustomizer stableOperationIds() {
        return (operation, handler) -> {
            String controller = handler.getBeanType().getSimpleName().replace("Controller", "");
            operation.setOperationId(StringUtils.uncapitalize(controller)
                    + StringUtils.capitalize(handler.getMethod().getName()));
            return operation;
        };
    }
}
