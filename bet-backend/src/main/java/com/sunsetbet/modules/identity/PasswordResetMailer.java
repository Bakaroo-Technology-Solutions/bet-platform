package com.sunsetbet.modules.identity;

public interface PasswordResetMailer {
    void send(String recipient, String resetUrl);
}
