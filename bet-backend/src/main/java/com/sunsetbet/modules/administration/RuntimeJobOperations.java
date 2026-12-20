package com.sunsetbet.modules.administration;

import com.sunsetbet.modules.betslip.BetPlacementOutboxPublisher;
import com.sunsetbet.modules.fraud.FraudDetectionScheduler;
import com.sunsetbet.modules.identity.AuthDataMaintenanceJob;
import com.sunsetbet.modules.ledger.FinancialReconciliationService;
import com.sunsetbet.modules.notifications.NotificationDispatcher;
import com.sunsetbet.modules.odds.OddsExpiryScheduler;
import com.sunsetbet.modules.reporting.ScheduledJobExecutionRecorder;
import com.sunsetbet.modules.responsibleplay.ResponsibleGamblingScheduler;
import com.sunsetbet.modules.settlement.SettlementScheduler;
import com.sunsetbet.modules.sportsdata.SportsDataScheduler;
import org.springframework.stereotype.Component;

@Component
public class RuntimeJobOperations {
    private final ScheduledJobExecutionRecorder recorder; private final SportsDataScheduler sports; private final OddsExpiryScheduler odds;
    private final SettlementScheduler settlement; private final FinancialReconciliationService reconciliation;
    private final NotificationDispatcher notifications; private final FraudDetectionScheduler fraud;
    private final AuthDataMaintenanceJob auth; private final ResponsibleGamblingScheduler responsible;
    private final BetPlacementOutboxPublisher outbox;
    private final ScheduledOperationalJobs operational;
    public RuntimeJobOperations(ScheduledJobExecutionRecorder recorder,SportsDataScheduler sports,OddsExpiryScheduler odds,SettlementScheduler settlement,FinancialReconciliationService reconciliation,NotificationDispatcher notifications,FraudDetectionScheduler fraud,AuthDataMaintenanceJob auth,ResponsibleGamblingScheduler responsible,BetPlacementOutboxPublisher outbox,ScheduledOperationalJobs operational){this.recorder=recorder;this.sports=sports;this.odds=odds;this.settlement=settlement;this.reconciliation=reconciliation;this.notifications=notifications;this.fraud=fraud;this.auth=auth;this.responsible=responsible;this.outbox=outbox;this.operational=operational;}
    public void runNow(String key,long actor){recorder.runManual(key,actor,()->{switch(key){
        case "sports-data-synchronization" -> sports.pollAndMaintain();
        case "odds-synchronization" -> sports.runOddsNow();
        case "event-status-updates" -> sports.runEventStatusesNow();
        case "odds-expiration" -> odds.expire();
        case "settlement-processing" -> settlement.poll();
        case "daily-financial-reconciliation" -> reconciliation.scheduled();
        case "notification-delivery" -> notifications.dispatchDue();
        case "fraud-detection-scan" -> fraud.scan();
        case "auth-rate-limit-cleanup" -> auth.runNow();
        case "responsible-gambling-limit-changes" -> responsible.applyScheduledLimitChanges();
        case "bet-placement-outbox" -> outbox.publishPending();
        case "market-closure" -> operational.runMarketClosure();
        case "operational-health-checks" -> operational.runHealthCheck();
        default -> throw new IllegalArgumentException("Unknown scheduled job");
    }});}
}
