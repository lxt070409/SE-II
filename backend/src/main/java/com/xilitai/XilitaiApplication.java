package com.xilitai;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.xilitai")
public class XilitaiApplication {

    public static void main(String[] args) {
        SpringApplication.run(XilitaiApplication.class, args);
    }
}
