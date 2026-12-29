package net.mysterria.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.cloud.gateway.support.RouteMetadataUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class GatewayConfig {

    @Value("${gateway.backend.main.url}")
    private String mainBackendUrl;

    @Bean
    public RouteLocator gatewayRoutes(RouteLocatorBuilder builder) {
        return builder.routes()
                // Echo pictures and clips: uploads and checks outlast the global 15s, and a page of thumbnails would eat the
                // shared rate limit. The API limits uploads per player and per address itself.
                .route("main-api-media", r -> r.path("/api/media/**")
                        .metadata(RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR, 120000)
                        .uri(mainBackendUrl))
                .route("main-api", r -> r.path("/api/**")
                        .filters(f -> f
                                .stripPrefix(0)
                                .circuitBreaker(config -> config
                                        .setName("main-api-circuit-breaker")
                                        .setFallbackUri("forward:/fallback/main"))
                                .requestRateLimiter(config -> config
                                        .setRateLimiter(redisRateLimiter())
                                        .setKeyResolver(hostKeyResolver())))
                        .uri(mainBackendUrl))
                // MCP tool calls can scan Discord history for longer than the global 15s; the API authenticates the token.
                .route("main-api-mcp", r -> r.path("/mcp", "/mcp/**")
                        .metadata(RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR, 60000)
                        .uri(mainBackendUrl))
                .build();
    }

    // Docker lets names live for 10 minutes, so after an API deploy the old container's address stayed in use that long.
    @Bean
    public HttpClientCustomizer shortDnsCache() {
        return client -> client.resolver(spec -> spec.cacheMaxTimeToLive(Duration.ofSeconds(5)));
    }

    @Bean
    public org.springframework.cloud.gateway.filter.ratelimit.KeyResolver hostKeyResolver() {
        return exchange -> reactor.core.publisher.Mono.just(
                exchange.getRequest().getRemoteAddress() != null ?
                        exchange.getRequest().getRemoteAddress().getAddress().getHostAddress() :
                        "unknown"
        );
    }

    @Bean
    public org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter redisRateLimiter() {
        return new org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter(100, 200);
    }
}