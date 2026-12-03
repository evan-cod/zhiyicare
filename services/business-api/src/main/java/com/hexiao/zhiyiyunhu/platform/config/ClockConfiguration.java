package com.hexiao.zhiyiyunhu.platform.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 统一时钟，便于测试中固定时间。业务时间按 UTC 存储，展示层转换时区。 */
@Configuration
public class ClockConfiguration {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
