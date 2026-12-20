package com.sunsetbet.modules.notifications;

import java.util.Locale;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Resolves stable notification keys using a recipient locale; English is the safe fallback. */
@Component
public class LocalizedNotificationTemplates {
    public record Template(String title, String body) {}
    private final MessageSource messages;
    private final JdbcTemplate jdbc;
    public LocalizedNotificationTemplates(MessageSource messages, JdbcTemplate jdbc) { this.messages = messages; this.jdbc = jdbc; }
    public Template resolveForUser(long userId, String key) {
        String language = jdbc.queryForObject("SELECT COALESCE((SELECT preferred_language FROM customer_profiles WHERE user_id=?),(SELECT preferred_language FROM admin_user_preferences WHERE user_id=?),'en')", String.class, userId, userId);
        return resolve(key, Locale.forLanguageTag(language == null ? "en" : language));
    }
    public Template resolve(String key, Locale locale) {
        String normalized = key.toLowerCase(Locale.ROOT).replace('_', '.');
        String prefix = "notification." + normalized + ".";
        return new Template(messages.getMessage(prefix + "title", null, prefix + "title", locale),
                messages.getMessage(prefix + "body", null, prefix + "body", locale));
    }
}
