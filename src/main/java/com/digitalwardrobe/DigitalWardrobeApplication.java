package com.digitalwardrobe;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("com.digitalwardrobe.mapper")
public class DigitalWardrobeApplication {

    public static void main(String[] args) {
        SpringApplication.run(DigitalWardrobeApplication.class, args);
    }
}
