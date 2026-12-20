package com.sunsetbet.modules.notifications;

import org.springframework.stereotype.Component;

/** Provider adapters are deliberately mock-backed until contracts and credentials are approved. */
abstract class MockNotificationProvider implements NotificationChannelProvider {
    private final String channel;
    MockNotificationProvider(String channel){this.channel=channel;}
    @Override public String channel(){return channel;}
    @Override public DeliveryResult deliver(DeliveryMessage message){return DeliveryResult.success("SIMULATED-"+channel+"-"+message.outboxId());}
}
@Component class InAppNotificationProvider extends MockNotificationProvider { InAppNotificationProvider(){super("IN_APP");} }
@Component class FirebaseCloudMessagingProvider extends MockNotificationProvider { FirebaseCloudMessagingProvider(){super("FCM");} }
@Component class EmailNotificationProvider extends MockNotificationProvider { EmailNotificationProvider(){super("EMAIL");} }
@Component class SmsNotificationProvider extends MockNotificationProvider { SmsNotificationProvider(){super("SMS");} }
