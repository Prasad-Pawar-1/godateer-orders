package com.godateer.godateer_orders.customer;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminInvitationConfigurationTests {
    @Test
    void rejectsConfiguredHttpInProduction() {
        assertThatThrownBy(() -> config("prod", "http://example.test/accept-invitation"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
    }

    @Test
    void acceptsHttpsInProductionAndLocalHttpInDevelopment() {
        assertThat(config("prod", "https://example.test/accept-invitation").requirePage().getScheme()).isEqualTo("https");
        assertThat(config("dev", "http://localhost:4200/accept-invitation").requirePage().getScheme()).isEqualTo("http");
    }

    @Test
    void unsetProductionPageLeavesInvitationDeliveryUnavailable() {
        assertThatThrownBy(() -> config("prod", "").requirePage())
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    private AdminInvitationConfiguration config(String profile, String url) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        return new AdminInvitationConfiguration(URI.create(url), environment);
    }
}
