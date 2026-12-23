package com.godateer.godateer_orders;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class GodateerOrdersApplication {

	public static void main(String[] args) {
		var context = SpringApplication.run(GodateerOrdersApplication.class, args);
		if (context.getEnvironment().matchesProfiles("provision-super-admin")) {
			context.close();
		}
	}

}
