package com.reviewbench;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ReviewBenchApplication {

    public static void main(String[] args) {
        SpringApplication.run(ReviewBenchApplication.class, args);
    }
}
