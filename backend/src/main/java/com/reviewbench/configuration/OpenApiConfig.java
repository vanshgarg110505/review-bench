package com.reviewbench.configuration;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    static final String API_KEY = "ApiKey";

    @Bean
    OpenAPI reviewBenchOpenApi() {
        return new OpenAPI()
                .info(new Info().title("ReviewBench API").version("v1").description(
                        "Benchmarks AI code review providers against a hand-written ground truth. Reads are public; "
                                + "starting runs, changing settings and rating findings need the X-API-Key header "
                                + "(use the Authorize button). Results that include mock providers are flagged synthetic."))
                .components(new Components().addSecuritySchemes(API_KEY,
                        new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-API-Key")))
                .addSecurityItem(new SecurityRequirement().addList(API_KEY));
    }
}
