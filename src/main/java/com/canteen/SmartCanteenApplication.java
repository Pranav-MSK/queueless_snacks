package com.canteen;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Spring Boot entry point for the Smart Canteen Pre-Order System.
 */
@SpringBootApplication
@EnableScheduling
public class SmartCanteenApplication {

    public static void main(String[] args) {
        SpringApplication.run(SmartCanteenApplication.class, args);
    }
}
