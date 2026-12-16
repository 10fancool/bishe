package com.mingliang.common.web;

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 把 @RequireRole 拦截器注册到各 MVC 服务。
 * 网关是 WebFlux，不会被这个配置影响（common 的 web 依赖是 optional，
 * 且网关只扫描自己的包）。
 */
@Configuration
@ConditionalOnClass(name = "org.springframework.web.servlet.config.annotation.WebMvcConfigurer")
public class WebMvcAuthConfig {

    @Bean
    public WebMvcConfigurer roleInterceptorConfigurer() {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registry) {
                registry.addInterceptor(new RoleInterceptor()).addPathPatterns("/**");
            }
        };
    }
}
