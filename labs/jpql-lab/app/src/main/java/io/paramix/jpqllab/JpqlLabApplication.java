package io.paramix.jpqllab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.web.config.EnableSpringDataWebSupport;

import static org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO;

// VIA_DTO: Page JSON'u kararlı bir biçimde döner ({"content": [...], "page": {"size", "number", "totalElements", "totalPages"}})
@SpringBootApplication
@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)
public class JpqlLabApplication {

    public static void main(String[] args) {
        SpringApplication.run(JpqlLabApplication.class, args);
    }
}
