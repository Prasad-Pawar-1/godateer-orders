package com.godateer.godateer_orders.customer;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Fallback;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
@Profile({"dev", "prod"})
@Fallback
class SmtpPasswordChangeSender implements PasswordChangeSender {
    private final JavaMailSender mail;
    private final String from;

    SmtpPasswordChangeSender(JavaMailSender mail, @Value("${app.auth.mail-from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    @Override
    public void send(String recipient, Instant changedAt) {
        mail.send(message -> {
            var email = new MimeMessageHelper(message);
            email.setValidateAddresses(true);
            email.setFrom(from);
            email.setTo(recipient);
            email.setSubject("Your Godateer Orders password was changed");
            email.setText("""
                    Your Godateer Orders password was changed at %s (UTC).

                    If this was you, no action is needed. If you did not make this change, open Godateer Orders directly
                    and use Forgot Password to secure your account. Report the change to Godateer Orders through your
                    usual support channel. Do not share your password or reset links.
                    """.formatted(DateTimeFormatter.ISO_INSTANT.format(changedAt)));
        });
    }
}
