package com.godateer.godateer_orders.customer;

import java.io.Console;
import java.util.Arrays;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.context.WebApplicationContext;

@Component
@Profile("provision-super-admin")
class SuperAdminProvisioningCommand implements ApplicationRunner {
    private final ApplicationContext context;
    private final SuperAdminProvisioningService provisioning;

    SuperAdminProvisioningCommand(ApplicationContext context, SuperAdminProvisioningService provisioning) {
        this.context = context;
        this.provisioning = provisioning;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (context instanceof WebApplicationContext) {
            throw new IllegalStateException("First-owner provisioning requires --spring.main.web-application-type=none");
        }
        Console console = System.console();
        if (console == null) {
            throw new IllegalStateException("First-owner provisioning requires an interactive Java console");
        }

        String name = console.readLine("Owner name: ");
        String email = console.readLine("Verified staff email: ");
        if (!"YES".equals(console.readLine("Confirm the business owner controls this mailbox (type YES): "))) {
            throw new IllegalStateException("Mailbox confirmation is required for first-owner provisioning");
        }

        char[] password = console.readPassword("Owner password: ");
        char[] confirmation = null;
        try {
            confirmation = console.readPassword("Repeat password: ");
            if (password == null || !Arrays.equals(password, confirmation)) {
                throw new IllegalStateException("Passwords must match");
            }
            switch (provisioning.provision(name, email, new String(password))) {
                case CREATED -> console.printf("Initial SUPER_ADMIN created.%n");
                case INVALID_NAME -> throw new IllegalStateException("Enter an owner name of 1–200 characters.");
                case INVALID_EMAIL -> throw new IllegalStateException("Enter a valid staff email of up to 254 characters.");
                case INVALID_PASSWORD -> throw new IllegalStateException("Enter a password of 15–128 valid characters.");
                case ALREADY_EXISTS -> throw new IllegalStateException("A SUPER_ADMIN or an account with that email already exists");
            }
        } finally {
            if (password != null) {
                Arrays.fill(password, '\0');
            }
            if (confirmation != null) {
                Arrays.fill(confirmation, '\0');
            }
        }
    }
}
