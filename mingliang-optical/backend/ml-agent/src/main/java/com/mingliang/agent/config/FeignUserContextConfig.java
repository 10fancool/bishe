package com.mingliang.agent.config;

import com.mingliang.common.context.LoginUser;
import com.mingliang.common.context.UserContext;
import com.mingliang.common.web.TraceIdFilter;
import com.mingliang.common.web.UserContextFilter;
import feign.RequestInterceptor;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Agent 调业务服务时保留当前用户身份，并附加内部调用令牌。
 */
@Configuration
public class FeignUserContextConfig {

    @Value("${ml.internal-token}")
    private String internalToken;

    @Bean
    public RequestInterceptor userContextRequestInterceptor() {
        return template -> {
            template.header(UserContextFilter.HEADER_INTERNAL, internalToken);
            String traceId = MDC.get(TraceIdFilter.TRACE_ID);
            if (traceId != null && !traceId.isBlank()) {
                template.header(TraceIdFilter.HEADER_TRACE_ID, traceId);
            }

            LoginUser user = UserContext.get();
            if (user == null) {
                return;
            }
            if (user.getUserId() != null) {
                template.header(UserContextFilter.HEADER_USER_ID, String.valueOf(user.getUserId()));
            }
            if (user.getUsername() != null) {
                template.header(UserContextFilter.HEADER_USERNAME, user.getUsername());
            }
            if (user.getStoreId() != null) {
                template.header(UserContextFilter.HEADER_STORE_ID, String.valueOf(user.getStoreId()));
            }
            if (user.getMemberId() != null) {
                template.header("X-Member-Id", String.valueOf(user.getMemberId()));
            }
            if (user.getRoles() != null) {
                template.header(UserContextFilter.HEADER_ROLES, String.join(",", user.getRoles()));
            }
        };
    }
}
