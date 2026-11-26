package com.foodstore;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class FoodstoreApplication {

    public static void main(String[] args) {
        SpringApplication.run(FoodstoreApplication.class, args);
    }
}
