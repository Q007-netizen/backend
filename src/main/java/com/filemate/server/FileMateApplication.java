package com.filemate.server;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FileMateApplication {

    public static void main(String[] args) {
        SpringApplication.run(FileMateApplication.class, args);
    }
}
