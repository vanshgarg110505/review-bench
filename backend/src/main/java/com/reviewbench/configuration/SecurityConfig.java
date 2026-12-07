package com.reviewbench.configuration;

import com.reviewbench.common.security.ApiKeyAuthFilter;
import com.reviewbench.common.security.RequestGuardFilter;
import java.util.Arrays;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Reads are public (the dashboard is read-only analytics); anything that changes state or triggers execution
 * needs the API key. Stateless, so CSRF protection does not apply (no cookies are used for auth).
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, ReviewBenchProperties props) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(c -> c.configurationSource(corsSource(props)))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h.contentTypeOptions(o -> { })
                        .frameOptions(f -> f.deny())
                        .addHeaderWriter((req, res) -> res.setHeader("Content-Security-Policy", cspFor(req.getRequestURI()))))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/v1/settings/**").hasRole("OPERATOR")
                        .requestMatchers(HttpMethod.GET, "/api/**", "/actuator/health", "/actuator/info",
                                "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .anyRequest().hasRole("OPERATOR"))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> RequestGuardFilter.reject(res, 401,
                                "Missing or invalid X-API-Key"))
                        .accessDeniedHandler((req, res, ex) -> RequestGuardFilter.reject(res, 403, "Forbidden")))
                .addFilterBefore(new RequestGuardFilter(props.rateLimitPerMinute()), UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new ApiKeyAuthFilter(props.apiKey()), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** API responses get the strictest policy; Swagger UI needs same-origin scripts and styles to render at all. */
    static String cspFor(String path) {
        if (path.startsWith("/swagger-ui") || path.equals("/v3/api-docs") || path.startsWith("/v3/api-docs/")) {
            return "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'";
        }
        return "default-src 'none'; frame-ancestors 'none'";
    }

    private CorsConfigurationSource corsSource(ReviewBenchProperties props) {
        CorsConfiguration c = new CorsConfiguration();
        List<String> origins = Arrays.stream(props.corsAllowedOrigins().split(",")).map(String::trim)
                .filter(s -> !s.isEmpty()).toList();
        c.setAllowedOrigins(origins);
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        c.setAllowedHeaders(List.of("Content-Type", ApiKeyAuthFilter.HEADER));
        c.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", c);
        return source;
    }
}
