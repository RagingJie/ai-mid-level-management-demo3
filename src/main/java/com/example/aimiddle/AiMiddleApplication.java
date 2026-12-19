package com.example.aimiddle;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot 应用启动入口。
 *
 * <p>{@code @SpringBootApplication} 会开启自动配置，并扫描当前包
 * {@code com.example.aimiddle} 及其子包中的 Spring 组件。</p>
 */
@SpringBootApplication
public class AiMiddleApplication {

    /**
     * 启动 Spring Boot 应用。
     *
     * @param args 命令行参数，会原样交给 Spring Boot 处理
     */
    public static void main(String[] args) {
        SpringApplication.run(AiMiddleApplication.class, args);
    }
}
