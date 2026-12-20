package com.sunsetbet.modules.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.jdbc.core.JdbcTemplate;

class NotificationTemplateTest {
    @Test void everyRequiredAccountEventHasLocalizedSafeEnglishCopy(){
        var source=new ResourceBundleMessageSource();source.setBasename("messages");source.setDefaultEncoding("UTF-8");
        var templates=new LocalizedNotificationTemplates(source,mock(JdbcTemplate.class));
        for(NotificationEvent event:NotificationEvent.values()){
            var template=templates.resolve(event.templateKey(),java.util.Locale.ENGLISH);
            assertThat(template.title()).as(event.name()+" title").isNotBlank();
            assertThat(template.body()).as(event.name()+" body").isNotBlank();
            assertThat(template.body()).doesNotContain("${");
        }
    }
    @Test void previewCopyDoesNotContainMoneyOrIdentityPlaceholders(){
        var source=new ResourceBundleMessageSource();source.setBasename("messages");source.setDefaultEncoding("UTF-8");
        var templates=new LocalizedNotificationTemplates(source,mock(JdbcTemplate.class));
        for(NotificationEvent event:NotificationEvent.values())if(event.name().startsWith("DEPOSIT")||event.name().startsWith("WITHDRAWAL")||event.name().startsWith("IDENTITY")||event.name().startsWith("BET_")){
            var body=templates.resolve(event.templateKey(),java.util.Locale.ENGLISH).body().toLowerCase(java.util.Locale.ROOT);
            assertThat(body).doesNotContain("${amount}","${name}","${document}");
        }
    }
}
