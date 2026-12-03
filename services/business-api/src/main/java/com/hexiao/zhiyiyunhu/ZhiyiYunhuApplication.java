package com.hexiao.zhiyiyunhu;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan("com.hexiao.zhiyiyunhu")
@MapperScan(basePackages = "com.hexiao.zhiyiyunhu.modules", annotationClass = org.apache.ibatis.annotations.Mapper.class)
@EnableScheduling
public class ZhiyiYunhuApplication {

    public static void main(String[] args) {
        SpringApplication.run(ZhiyiYunhuApplication.class, args);
    }
}
