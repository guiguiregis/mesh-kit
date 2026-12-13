package dev.meshline.cloud;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class MeshlineApplication {
    public static void main(String[] args) {
        SpringApplication.run(MeshlineApplication.class, args);
    }
}
