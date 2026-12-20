package com.sunsetbet.modules.notifications;

public interface NotificationChannelProvider {
    String channel();
    DeliveryResult deliver(DeliveryMessage message);
    record DeliveryMessage(long outboxId,long userId,String idempotencyKey,String destination,String title,String body,String locale) {}
    record DeliveryResult(boolean delivered,String providerReference,String failureCode) {
        public static DeliveryResult success(String reference){return new DeliveryResult(true,reference,null);}
        public static DeliveryResult failure(String code){return new DeliveryResult(false,null,code);}
    }
}
