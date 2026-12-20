package com.sunsetbet;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SunsetBetApplication {
    public static void main(String[] args) {
        SpringApplication.run(SunsetBetApplication.class, args);
    }
}
