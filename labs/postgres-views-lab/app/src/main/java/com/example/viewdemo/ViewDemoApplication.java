package com.example.viewdemo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ViewDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(ViewDemoApplication.class, args);
    }
}
