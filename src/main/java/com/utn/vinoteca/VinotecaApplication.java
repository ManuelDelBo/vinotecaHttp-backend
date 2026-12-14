package com.utn.vinoteca;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class VinotecaApplication {

	public static void main(String[] args) {
		SpringApplication.run(VinotecaApplication.class, args);
	}

}
