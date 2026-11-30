package com.inventory.autoconfigure;

import com.inventory.common.exception.GlobalExceptionHandler;
import com.inventory.config.JacksonConfig;
import com.inventory.config.MybatisPlusConfig;
import com.inventory.service.DataPermissionService;
import com.inventory.service.impl.DataPermissionServiceImpl;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/** 平台 Web、分页和数据权限的自动配置。 */
@AutoConfiguration
@Import({JacksonConfig.class, MybatisPlusConfig.class, GlobalExceptionHandler.class})
public class PlatformServiceAutoConfiguration {

    @Bean
    public DataPermissionService dataPermissionService() {
        return new DataPermissionServiceImpl();
    }
}
