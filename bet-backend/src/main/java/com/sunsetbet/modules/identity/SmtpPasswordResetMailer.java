package com.sunsetbet.modules.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
class SmtpPasswordResetMailer implements PasswordResetMailer {
    private final JavaMailSender mailSender;
    private final String baseUrl;
    private final String from;

    SmtpPasswordResetMailer(JavaMailSender mailSender,
            @Value("${app.security.password-reset-base-url}") String baseUrl,
            @Value("${SMTP_FROM:no-reply@sunsetbet.invalid}") String from) {
        this.mailSender = mailSender;
        if (!baseUrl.startsWith("https://")) throw new IllegalStateException("PASSWORD_RESET_BASE_URL must use HTTPS");
        this.baseUrl = baseUrl;
        this.from = from;
    }

    @Override
    public void send(String recipient, String token) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject("Sunset Bet password reset");
        message.setText("Use this link to reset your password. It expires in 30 minutes:\n" + resetUrl(token));
        mailSender.send(message);
    }

    String resetUrl(String token) {
        return baseUrl + (baseUrl.contains("#") ? "&" : "#") + "token=" + token;
    }
}
