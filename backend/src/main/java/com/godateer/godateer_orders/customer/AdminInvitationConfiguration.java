package com.godateer.godateer_orders.customer;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class AdminInvitationConfiguration {
    private final URI page;

    AdminInvitationConfiguration(@Value("${app.admin.invitation-page}") URI page, Environment environment) {
        boolean configured = page != null && !page.toString().isEmpty();
        if (configured && (page.getHost() == null || page.getUserInfo() != null
                || !("https".equalsIgnoreCase(page.getScheme())
                    || !environment.matchesProfiles("prod") && "http".equalsIgnoreCase(page.getScheme())))) {
            throw new IllegalArgumentException(environment.matchesProfiles("prod")
                    ? "APP_ADMIN_INVITATION_PAGE must be an absolute HTTPS URL in production."
                    : "APP_ADMIN_INVITATION_PAGE must be an absolute HTTP or HTTPS URL.");
        }
        this.page = configured ? page : null;
    }

    URI requirePage() {
        if (page == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Invitation delivery is not configured.");
        }
        return page;
    }
}
