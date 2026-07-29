package com.filemate.server.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Instant;

/**
 * MyBatis-Plus 配置。
 * 分页插件后续需要时再启用。
 */
@Configuration
public class MyBatisPlusConfig {

    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        return new MybatisPlusInterceptor();
    }

    /**
     * 自动填充 createdAt / updatedAt。
     * 配合实体类上的 @TableField(fill = FieldFill.INSERT / INSERT_UPDATE) 使用。
     */
   @Bean
   public MetaObjectHandler autoFillMetaObjectHandler() {
        return new MetaObjectHandler() {
           @Override
            public void insertFill(MetaObject metaObject) {
                Instant now = Instant.now();
                this.strictInsertFill(metaObject, "createdAt", Instant.class, now);
                this.strictInsertFill(metaObject, "updatedAt", Instant.class, now);
            }

            @Override
            public void updateFill(MetaObject metaObject) {
                this.strictUpdateFill(metaObject, "updatedAt", Instant.class, Instant.now());
            }
        };
     }
}
