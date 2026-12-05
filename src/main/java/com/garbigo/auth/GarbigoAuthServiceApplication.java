package com.garbigo.auth;

import com.garbigo.auth.settings.RuntimeSettingsBootListener;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GarbigoAuthServiceApplication {

	public static void main(String[] args) {
		SpringApplication application = new SpringApplication(GarbigoAuthServiceApplication.class);
		// Puts the settings saved from the admin dashboard in front of .env before any bean is built.
		application.addListeners(new RuntimeSettingsBootListener());
		application.run(args);
	}

}