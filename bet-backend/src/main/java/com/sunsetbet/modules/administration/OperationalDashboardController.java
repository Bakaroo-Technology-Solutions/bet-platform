package com.sunsetbet.modules.administration;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZoneId;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Read-only, permission-scoped aggregates. Reporting days follow Africa/Addis_Ababa. */
@RestController
@RequestMapping("/api/v1/admin/dashboard")
@PreAuthorize("hasAnyAuthority('PERM_BETTING_READ','PERM_FINANCE_LEDGER_READ','PERM_FINANCE_DEPOSIT_REVIEW','PERM_FINANCE_DEPOSIT_APPROVE','PERM_FINANCE_WITHDRAWAL_APPROVE','PERM_FINANCE_RECONCILIATION_MANAGE','PERM_EVENTS_MANAGE','PERM_SPORT_CATALOG_MANAGE','PERM_SPORT_DATA_MANAGE','PERM_BET_SETTLEMENT_REVIEW','PERM_COMPLIANCE_REVIEW','PERM_RISK_MANAGE','PERM_REPORTS_READ')")
public class OperationalDashboardController {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Africa/Addis_Ababa");
    private final JdbcTemplate jdbc;
    public OperationalDashboardController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping
    public Map<String,Object> dashboard(@RequestParam(required=false) LocalDate from,
            @RequestParam(required=false) LocalDate to, Authentication authentication) {
        LocalDate end = to == null ? LocalDate.now(BUSINESS_ZONE) : to;
        LocalDate start = from == null ? end.minusDays(6) : from;
        if (start.isAfter(end) || start.isBefore(end.minusDays(366))) throw new IllegalArgumentException("Date range must be ordered and no longer than 367 days");
        Instant startUtc = start.atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant endUtc = end.plusDays(1).atStartOfDay(BUSINESS_ZONE).toInstant();
        Instant compareStart = start.minusDays(end.toEpochDay()-start.toEpochDay()+1).atStartOfDay(BUSINESS_ZONE).toInstant();
        long periodDays = end.toEpochDay()-start.toEpochDay()+1;
        boolean finance = has(authentication,"PERM_FINANCE_LEDGER_READ","PERM_FINANCE_DEPOSIT_REVIEW","PERM_FINANCE_DEPOSIT_APPROVE","PERM_FINANCE_WITHDRAWAL_APPROVE","PERM_FINANCE_RECONCILIATION_MANAGE");
        boolean betting = has(authentication,"PERM_BETTING_READ");
        boolean exposure = finance || has(authentication,"PERM_RISK_MANAGE");
        boolean sports = has(authentication,"PERM_EVENTS_MANAGE","PERM_SPORT_CATALOG_MANAGE","PERM_SPORT_DATA_MANAGE");
        boolean risk = has(authentication,"PERM_RISK_MANAGE","PERM_COMPLIANCE_REVIEW","PERM_BET_SETTLEMENT_REVIEW");
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("refreshedAtUtc", jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", java.sql.Timestamp.class).toInstant());
        out.put("range", Map.of("from",start,"to",end,"comparisonFrom",compareStart,"comparisonTo",startUtc.minusMillis(1)));
        Map<String,Object> metrics = new LinkedHashMap<>();
        if (finance) {
            metrics.put("walletLiability", scalar("SELECT COALESCE(SUM(available_balance+reserved_balance),0) FROM wallets WHERE currency_code='ETB'"));
            metrics.put("pendingWithdrawals", count("SELECT COUNT(*) FROM withdrawal_requests WHERE status IN ('REQUESTED','PENDING','APPROVED')"));
            metrics.put("pendingDeposits", count("SELECT COUNT(*) FROM deposit_requests WHERE status IN ('REQUESTED','PENDING')"));
            metrics.put("dailyFinance", dailyFinance(startUtc,endUtc));
            metrics.put("dailyDepositsWithdrawals", dailyPayments(startUtc,endUtc));
            metrics.put("financialObligations", obligations());
            metrics.put("ggr", scalar("SELECT COALESCE(SUM(p.stake-s.payout_amount),0) FROM bet_placements p JOIN bet_settlements s ON s.placement_id=p.id WHERE s.settled_at_utc>=? AND s.settled_at_utc<? AND p.currency_code='ETB'",startUtc,endUtc));
            metrics.put("dailyGgr", dailyGgr(startUtc,endUtc));
            Map<String,Object> comparison=new LinkedHashMap<>();
            comparison.put("stakesPreviousPeriod",scalar("SELECT COALESCE(SUM(stake),0) FROM bet_placements WHERE placed_at_utc>=? AND placed_at_utc<? AND currency_code='ETB'",compareStart,startUtc));
            comparison.put("ggrPreviousPeriod",scalar("SELECT COALESCE(SUM(p.stake-s.payout_amount),0) FROM bet_settlements s JOIN bet_placements p ON p.id=s.placement_id WHERE s.settled_at_utc>=? AND s.settled_at_utc<? AND p.currency_code='ETB'",compareStart,startUtc));
            metrics.put("comparison",comparison);
            metrics.put("reconciliationDiscrepancies", count("SELECT COUNT(*) FROM financial_reconciliation_exceptions WHERE reconciliation_status IN ('UNMATCHED','DISCREPANCY','UNDER_REVIEW')"));
        }
        if (betting) {
            metrics.put("totalStakes", scalar("SELECT COALESCE(SUM(stake),0) FROM bet_placements WHERE placed_at_utc>=? AND placed_at_utc<? AND currency_code='ETB'",startUtc,endUtc));
            metrics.put("unsettledBets", count("SELECT COUNT(*) FROM bet_placements WHERE status IN ('ACCEPTED','PENDING_SETTLEMENT')"));
            metrics.put("dailyStakes", dailyStakes(startUtc,endUtc));
            metrics.put("activityBySport", sportActivity(startUtc,endUtc));
        }
        if (finance) metrics.put("dailyBetting", dailyBetting(startUtc,endUtc));
        if (exposure) metrics.put("potentialPayoutExposureEstimate", scalar("SELECT COALESCE(SUM(potential_payout),0) FROM bet_placements WHERE status IN ('ACCEPTED','PENDING_SETTLEMENT') AND currency_code='ETB'"));
        if (sports) {
            metrics.put("activeEvents", count("SELECT COUNT(*) FROM sports_events WHERE status IN ('SCHEDULED','LIVE')"));
            metrics.put("openMarkets", count("SELECT COUNT(*) FROM betting_markets WHERE status='OPEN'"));
            metrics.put("suspendedMarkets", count("SELECT COUNT(*) FROM betting_markets WHERE status='SUSPENDED'"));
            metrics.put("providerHealth", jdbc.queryForList("SELECT c.provider_key providerKey,c.feed_type feedType,h.freshness_status freshnessStatus,p.circuit_state circuitState,h.last_received_at_utc lastReceivedAtUtc,p.last_failure_code lastFailureCode FROM sports_data_provider_configs c LEFT JOIN sports_data_feed_health h ON h.provider_key=c.provider_key AND h.feed_type=c.feed_type LEFT JOIN sports_data_provider_health p ON p.provider_key=c.provider_key ORDER BY c.provider_key,c.feed_type"));
        }
        if (risk) {
            metrics.put("settlementExceptions", count("SELECT COUNT(*) FROM settlement_jobs WHERE status IN ('PENDING','REVIEW','FAILED')"));
            metrics.put("complianceAlerts", count("SELECT COUNT(*) FROM risk_assessments WHERE decision IN ('REVIEW','REJECT') AND assessed_at_utc>=? AND assessed_at_utc<?",startUtc,endUtc));
            metrics.put("queues", queues());
        }
        out.put("metrics",metrics);
        return out;
    }
    private boolean has(Authentication a,String... authorities){return a.getAuthorities().stream().anyMatch(g->Arrays.asList(authorities).contains(g.getAuthority()));}
    private BigDecimal scalar(String sql,Object... args){return jdbc.queryForObject(sql,BigDecimal.class,args);}
    private Long count(String sql,Object... args){return jdbc.queryForObject(sql,Long.class,args);}
    // Current Ethiopian civil time is UTC+03:00 without daylight-saving changes. The ZoneId above
    // defines interval boundaries; the fixed offset below groups instants into the same local day.
    private List<Map<String,Object>> dailyFinance(Instant from,Instant to){return jdbc.queryForList("SELECT DATE(DATE_ADD(created_at_utc, INTERVAL 3 HOUR)) day,currency_code currency, SUM(CASE WHEN direction='DEBIT' THEN amount ELSE 0 END) debits,SUM(CASE WHEN direction='CREDIT' THEN amount ELSE 0 END) credits FROM ledger_entries WHERE created_at_utc>=? AND created_at_utc<? AND currency_code='ETB' GROUP BY DATE(DATE_ADD(created_at_utc, INTERVAL 3 HOUR)),currency_code ORDER BY day",from,to);}
    private List<Map<String,Object>> dailyPayments(Instant from,Instant to){return jdbc.queryForList("SELECT day,SUM(deposits) deposits,SUM(withdrawals) withdrawals FROM (SELECT DATE(DATE_ADD(created_at_utc, INTERVAL 3 HOUR)) day,amount deposits,0 withdrawals FROM deposit_requests WHERE status='COMPLETED' AND currency_code='ETB' AND created_at_utc>=? AND created_at_utc<? UNION ALL SELECT DATE(DATE_ADD(updated_at_utc, INTERVAL 3 HOUR)) day,0 deposits,amount withdrawals FROM withdrawal_requests WHERE status='COMPLETED' AND currency_code='ETB' AND updated_at_utc>=? AND updated_at_utc<?) p GROUP BY day ORDER BY day",from,to,from,to);}
    private List<Map<String,Object>> dailyBetting(Instant from,Instant to){return jdbc.queryForList("SELECT day,SUM(stakes) stakes,SUM(settlements) settlements FROM (SELECT DATE(DATE_ADD(placed_at_utc, INTERVAL 3 HOUR)) day,SUM(stake) stakes,0 settlements FROM bet_placements WHERE placed_at_utc>=? AND placed_at_utc<? AND currency_code='ETB' GROUP BY DATE(DATE_ADD(placed_at_utc, INTERVAL 3 HOUR)) UNION ALL SELECT DATE(DATE_ADD(s.settled_at_utc, INTERVAL 3 HOUR)) day,0 stakes,SUM(s.payout_amount) settlements FROM bet_settlements s JOIN bet_placements p ON p.id=s.placement_id WHERE s.settled_at_utc>=? AND s.settled_at_utc<? AND p.currency_code='ETB' GROUP BY DATE(DATE_ADD(s.settled_at_utc, INTERVAL 3 HOUR))) daily GROUP BY day ORDER BY day",from,to,from,to);}
    private List<Map<String,Object>> dailyStakes(Instant from,Instant to){return jdbc.queryForList("SELECT DATE(DATE_ADD(placed_at_utc, INTERVAL 3 HOUR)) day,SUM(stake) stakes FROM bet_placements WHERE placed_at_utc>=? AND placed_at_utc<? AND currency_code='ETB' GROUP BY DATE(DATE_ADD(placed_at_utc, INTERVAL 3 HOUR)) ORDER BY day",from,to);}
    private List<Map<String,Object>> dailyGgr(Instant from,Instant to){return jdbc.queryForList("SELECT DATE(DATE_ADD(s.settled_at_utc, INTERVAL 3 HOUR)) day,SUM(p.stake-s.payout_amount) ggr FROM bet_settlements s JOIN bet_placements p ON p.id=s.placement_id WHERE s.settled_at_utc>=? AND s.settled_at_utc<? AND p.currency_code='ETB' GROUP BY DATE(DATE_ADD(s.settled_at_utc, INTERVAL 3 HOUR)) ORDER BY day",from,to);}
    private List<Map<String,Object>> sportActivity(Instant from,Instant to){return jdbc.queryForList("SELECT COALESCE(sp.sport_key,'UNKNOWN') sport,SUM(p.stake) stakes,COUNT(DISTINCT p.id) betCount FROM bet_placements p JOIN bet_selections bs ON bs.placement_id=p.id JOIN market_outcomes mo ON mo.id=bs.outcome_id JOIN betting_markets bm ON bm.id=mo.market_id JOIN sports_events e ON e.id=bm.event_id JOIN competitions c ON c.id=e.competition_id JOIN sports sp ON sp.id=c.sport_id WHERE p.placed_at_utc>=? AND p.placed_at_utc<? AND p.currency_code='ETB' GROUP BY sp.sport_key ORDER BY stakes DESC",from,to);}
    private List<Map<String,Object>> obligations(){return jdbc.queryForList("SELECT currency_code currency, SUM(available_balance+reserved_balance) walletLiability, (SELECT COALESCE(SUM(potential_payout),0) FROM bet_placements WHERE status IN ('ACCEPTED','PENDING_SETTLEMENT') AND currency_code=w.currency_code) estimatedPotentialPayout FROM wallets w GROUP BY currency_code");}
    private Map<String,Object> queues(){Map<String,Object> q=new LinkedHashMap<>();q.put("settlements",jdbc.queryForList("SELECT id,event_id eventId,status,attempts,created_at_utc createdAtUtc FROM settlement_jobs WHERE status IN ('PENDING','REVIEW','FAILED') ORDER BY created_at_utc LIMIT 10"));q.put("reconciliation",jdbc.queryForList("SELECT id,exception_type exceptionType,reference_type referenceType,reference_id referenceId,currency_code currency,detected_at_utc detectedAtUtc,reconciliation_status status FROM financial_reconciliation_exceptions WHERE reconciliation_status IN ('UNMATCHED','DISCREPANCY','UNDER_REVIEW') ORDER BY detected_at_utc LIMIT 10"));return q;}
}
