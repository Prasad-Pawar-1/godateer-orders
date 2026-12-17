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
class SmtpVerificationEmailSender implements VerificationEmailSender {
    private final JavaMailSender mail;
    private final String from;

    SmtpVerificationEmailSender(JavaMailSender mail, @Value("${app.auth.mail-from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    @Override
    public void send(String recipient, URI confirmationLink) {
        mail.send(message -> {
            var email = new MimeMessageHelper(message);
            email.setValidateAddresses(true);
            email.setFrom(from);
            email.setTo(recipient);
            email.setSubject("Verify your Godateer Orders email");
            email.setText("""
                    Open this link to confirm your email address:

                    %s

                    The link expires in 30 minutes. Enter your signup password on the confirmation page.
                    If you did not register, you can ignore this email.
                    """.formatted(confirmationLink.toASCIIString()));
        });
    }
}
