package com.mingliang.gateway.filter;

import com.mingliang.common.result.R;
import com.mingliang.common.security.AuthSession;
import com.mingliang.common.security.JwtUtils;
import io.jsonwebtoken.Claims;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * 网关鉴权：
 * 1. 白名单直接放行
 * 2. 校验 JWT，把 userId / roles / storeId 写进请求头透传给下游
 * 3. 失败返回 401 JSON
 */
@Component
public class AuthFilter implements GlobalFilter, Ordered {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private static final List<String> WHITELIST = List.of(
            "/api/user/login",
            "/api/user/register",
            // access token 已过期时也要能刷新，因此必须在白名单
            "/api/user/token/refresh",
            // 游客态：只读的门店、商品与库存三态，不含任何会员数据与具体库存数字
            "/api/store/public/**",
            "/api/trade/public/**",
            "/api/trade/images/**",
            "/api/inventory/public/**",
            // 健康检查与接口文档
            "/actuator/**",
            "/doc.html",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/favicon.ico"
    );

    private static final List<String> TRUSTED_CONTEXT_HEADERS = List.of(
            "X-User-Id", "X-Username", "X-Store-Id", "X-Member-Id",
            "X-User-Roles", "X-Resource-Grants", "X-Session-Id", "X-Internal-Token"
    );

    private static final ParameterizedTypeReference<R<AuthSession>> AUTH_SESSION_TYPE =
            new ParameterizedTypeReference<>() {
            };

    @Value("${ml.jwt.secret}")
    private String secret;

    @Value("${ml.internal-token:mingliang-internal-dev-token-change-me}")
    private String internalToken;

    @Autowired
    private WebClient.Builder loadBalancedWebClientBuilder;

    private volatile WebClient userClient;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        String incomingTraceId = exchange.getRequest().getHeaders().getFirst("X-Trace-Id");
        String traceId = incomingTraceId == null || incomingTraceId.isBlank()
                ? UUID.randomUUID().toString().replace("-", "").substring(0, 16)
                : incomingTraceId.trim();
        exchange.getResponse().getHeaders().set("X-Trace-Id", traceId);
        ServerWebExchange sanitized = exchange.mutate()
                .request(exchange.getRequest().mutate()
                        .headers(headers -> {
                            TRUSTED_CONTEXT_HEADERS.forEach(headers::remove);
                            headers.set("X-Trace-Id", traceId);
                        })
                        .build())
                .build();

        for (String pattern : WHITELIST) {
            if (MATCHER.match(pattern, path)) {
                return chain.filter(sanitized);
            }
        }

        String authorization = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return unauthorized(exchange, 401, "未登录或登录已失效");
        }

        Claims claims;
        try {
            claims = JwtUtils.parse(authorization.substring(7), secret);
        } catch (Exception e) {
            return unauthorized(exchange, 401, "登录已过期，请重新登录");
        }

        String userId = claims.getSubject();
        Integer tokenSessionVersion = claims.get("sessionVersion", Integer.class);
        String sessionId = claims.get("sid", String.class);
        if (userId == null || userId.isBlank()) {
            return unauthorized(exchange, 401, "登录凭证缺少账号信息");
        }
        // 旧版 token 没有 sid：收紧后一律要求重新登录，避免绕过设备会话撤销
        if (sessionId == null || sessionId.isBlank()) {
            return unauthorized(exchange, 401, "登录凭证已过期，请重新登录");
        }

        return userClient().get()
                .uri(uriBuilder -> uriBuilder
                        .path("/user/auth/context/{userId}")
                        .queryParam("sid", sessionId)
                        .build(userId))
                .header("X-Internal-Token", internalToken)
                .header("X-Trace-Id", traceId)
                .retrieve()
                .bodyToMono(AUTH_SESSION_TYPE)
                .flatMap(result -> {
                    if (result == null || result.getCode() != 0 || result.getData() == null) {
                        String message = result == null ? "授权服务无响应" : result.getMsg();
                        int status = result != null && result.getCode() == 403 ? 403 : 401;
                        return unauthorized(exchange, status, message);
                    }

                    AuthSession session = result.getData();
                    if (!session.enabled()) {
                        return unauthorized(exchange, 401, "账号已停用，请联系管理员");
                    }
                    if (session.roles() == null || session.roles().isEmpty()) {
                        return unauthorized(exchange, 403, "账号未分配有效岗位，请联系管理员");
                    }
                    int currentSessionVersion = session.sessionVersion();
                    if (tokenSessionVersion != null && tokenSessionVersion != currentSessionVersion) {
                        return unauthorized(exchange, 401, "账号权限已变更，请重新登录");
                    }

                    ServerHttpRequest request = sanitized.getRequest().mutate()
                            .header("X-User-Id", value(session.userId()))
                            .header("X-Username", value(session.username()))
                            .header("X-Store-Id", value(session.storeId()))
                            .header("X-Member-Id", value(session.memberId()))
                            .header("X-User-Roles", roles(session.roles()))
                            .header("X-Resource-Grants", roles(session.resourceGrants()))
                            .header("X-Session-Id", sessionId)
                            .build();

                    return chain.filter(sanitized.mutate().request(request).build());
                })
                .onErrorResume(e -> unauthorized(exchange, 503, "授权服务暂不可用，请稍后重试"));
    }

    private WebClient userClient() {
        if (userClient == null) {
            synchronized (this) {
                if (userClient == null) {
                    userClient = loadBalancedWebClientBuilder
                            .baseUrl("http://ml-user")
                            .build();
                }
            }
        }
        return userClient;
    }

    private String value(Object o) {
        return o == null ? "null" : String.valueOf(o);
    }

    private String roles(Object o) {
        if (o instanceof List<?> list) {
            return String.join(",", list.stream().map(String::valueOf).toList());
        }
        return o == null ? "" : String.valueOf(o);
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, int code, String msg) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(code == 403 ? HttpStatus.FORBIDDEN
                : code == 503 ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        String body = "{\"code\":" + code + ",\"msg\":\"" + msg + "\",\"data\":null}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
