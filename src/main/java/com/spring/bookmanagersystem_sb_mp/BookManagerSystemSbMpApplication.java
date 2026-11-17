package com.spring.bookmanagersystem_sb_mp;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.spring")
@MapperScan("com.spring.mapper")
public class BookManagerSystemSbMpApplication {

    public static void main(String[] args) {
        SpringApplication.run(BookManagerSystemSbMpApplication.class, args);
    }

}
