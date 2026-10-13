package com.example.taskmanager;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 任务管理应用启动类
 * 
 * @SpringBootApplication 组合注解：
 *   - @Configuration: 标注为配置类
 *   - @EnableAutoConfiguration: 开启 Spring Boot 自动配置
 *   - @ComponentScan: 扫描当前包及子包下的组件
 * 
 * 注意：不需要 exclude 任何自动配置
 *   - MyBatis-Plus 由 mybatis-plus-spring-boot3-starter 自动配置（提供 SqlSessionFactory 等）
 *   - Mapper 扫描由 MyBatisPlusConfig 上的 @MapperScan 显式负责
 *   - 之前排除 MybatisPlusAutoConfiguration 是错误修复方向，会导致 SqlSessionFactory 缺失
 */
@SpringBootApplication
public class TaskManagerApplication {

    /**
     * 主方法：程序入口
     * 启动 Spring Boot 应用上下文
     * 
     * @param args 命令行参数
     */
    public static void main(String[] args) {
        SpringApplication.run(TaskManagerApplication.class, args);
    }
}
