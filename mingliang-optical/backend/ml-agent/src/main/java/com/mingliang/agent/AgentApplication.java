package com.mingliang.agent;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

@SpringBootApplication(scanBasePackages = {"com.mingliang.agent", "com.mingliang.common"})
@MapperScan("com.mingliang.agent.mapper")
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.mingliang.agent.client")
public class AgentApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentApplication.class, args);
    }
}
