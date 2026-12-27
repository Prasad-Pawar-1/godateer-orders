package com.godateer.godateer_orders.customer;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Fallback;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
@Profile({"dev", "prod"})
@Fallback
class SmtpAdminInvitationSender implements AdminInvitationSender {
    private final JavaMailSender mail;
    private final String from;

    SmtpAdminInvitationSender(JavaMailSender mail, @Value("${app.auth.mail-from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    @Override
    public void send(String recipient, URI link) {
        mail.send(message -> {
            var email = new MimeMessageHelper(message);
            email.setValidateAddresses(true);
            email.setFrom(from);
            email.setTo(recipient);
            email.setSubject("Godateer Orders administrator invitation");
            email.setText("""
                    Open this link to choose your administrator password:

                    %s

                    This link expires in 24 hours. If you were not expecting an invitation, contact the account owner.
                    """.formatted(link.toASCIIString()));
        });
    }
}
