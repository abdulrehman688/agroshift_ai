package com.agroshift.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** AgroShift server. AI keys live only in this server's environment, never in the Android app. */
@SpringBootApplication
public class AgroShiftBackendApplication {
    public static void main(String[] args) {
        SpringApplication.run(AgroShiftBackendApplication.class, args);
    }
}
