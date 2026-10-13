package com.example.taskmanager.config;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus 配置类
 * 
 * 配置分页拦截器、乐观锁等插件
 * 
 * @Configuration 标注为配置类
 * @MapperScan 指定 Mapper 扫描包路径，自动注册 Mapper 接口
 */
@Configuration
@MapperScan("com.example.taskmanager.mapper")
public class MyBatisPlusConfig {

    /**
     * 分页拦截器 Bean
     * 
     * 自动处理分页逻辑，无需在 SQL 中手写 LIMIT
     * Service 中调用 selectPage 时自动拼接 LIMIT 语句
     * 
     * @return 分页拦截器
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        
        // 添加分页拦截器
        // PaginationInnerInterceptor 支持多种数据库方言，自动识别 MySQL
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor());
        
        return interceptor;
    }
}