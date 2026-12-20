package com.sunsetbet.modules.notifications;

/** Stable account-event vocabulary; event keys are independent of delivery channels. */
public enum NotificationEvent {
    BET_ACCEPTED("bet.accepted"), BET_REJECTED("bet.rejected"), BET_SETTLED("bet.settled"), BET_VOIDED("bet.voided"), SETTLEMENT_CORRECTED("settlement.corrected"),
    DEPOSIT_SUBMITTED("deposit.submitted"), DEPOSIT_APPROVED("deposit.approved"), DEPOSIT_REJECTED("deposit.rejected"),
    WITHDRAWAL_REQUESTED("withdrawal.requested"), WITHDRAWAL_APPROVED("withdrawal.approved"), WITHDRAWAL_REJECTED("withdrawal.rejected"), WITHDRAWAL_COMPLETED("withdrawal.completed"), REFUND_COMPLETED("refund.completed"),
    NEW_DEVICE_LOGIN("security.new.device.login"), PASSWORD_CHANGED("security.password.changed"), SUSPICIOUS_LOGIN_DETECTED("security.suspicious.login"), IDENTITY_VERIFICATION_DECISION("security.identity.decision"), ACCOUNT_RESTRICTION("security.account.restriction"),
    LIMIT_REACHED("responsible.limit.reached"), LIMIT_CHANGE_CONFIRMATION("responsible.limit.change"), COOLING_OFF_CONFIRMATION("responsible.cooling.off"), SELF_EXCLUSION_CONFIRMATION("responsible.self.exclusion");
    private final String templateKey;
    NotificationEvent(String templateKey){this.templateKey=templateKey;}
    public String templateKey(){return templateKey;}
}
