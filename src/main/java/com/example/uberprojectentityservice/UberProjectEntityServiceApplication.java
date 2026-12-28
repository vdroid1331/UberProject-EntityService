package com.example.uberprojectentityservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class UberProjectEntityServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(UberProjectEntityServiceApplication.class, args);
    }
}
