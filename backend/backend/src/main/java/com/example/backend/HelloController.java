package com.example.backend;

import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class HelloController {

    @GetMapping("/api/hello")
    public String hello() {
        return "Hallo vom Spring Boot Backend!";
    }
}