package com.mingliang.user.config;

import com.mingliang.common.web.TraceIdFilter;
import com.mingliang.common.web.UserContextFilter;
import feign.RequestInterceptor;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 用户服务调用其他微服务时携带内部令牌与 traceId。
 */
@Configuration
public class FeignInternalTokenConfig {

    @Value("${ml.internal-token}")
    private String internalToken;

    @Bean
    public RequestInterceptor internalTokenInterceptor() {
        return template -> {
            template.header(UserContextFilter.HEADER_INTERNAL, internalToken);
            String traceId = MDC.get(TraceIdFilter.TRACE_ID);
            if (traceId != null && !traceId.isBlank()) {
                template.header(TraceIdFilter.HEADER_TRACE_ID, traceId);
            }
        };
    }
}
