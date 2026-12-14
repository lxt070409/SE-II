package com.xilitai;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan(value = "com.xilitai", annotationClass = Mapper.class)
public class XilitaiApplication {

    public static void main(String[] args) {
        SpringApplication.run(XilitaiApplication.class, args);
    }
}
