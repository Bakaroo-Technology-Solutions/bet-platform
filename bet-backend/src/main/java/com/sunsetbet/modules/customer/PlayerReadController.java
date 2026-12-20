package com.sunsetbet.modules.customer;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** Player-scoped read APIs. Ownership is always derived from the authenticated subject. */
@RestController
@RequestMapping("/api/v1/player")
@PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
public class PlayerReadController {
    private final JdbcTemplate jdbc;
    public PlayerReadController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/sports/events")
    public List<EventView> events(@RequestParam(required=false) String q,
            @RequestParam(required=false) String status,
            @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="25") int size) {
        int safePage = Math.max(0, page); int safeSize = Math.max(1, Math.min(size, 100));
        String search = q == null ? "" : q.trim(); String state = status == null ? "" : status.trim();
        return jdbc.query("SELECT e.id,e.event_key,sp.sport_key,c.name,home.name,away.name,e.scheduled_at_utc,e.status " +
                "FROM sports_events e JOIN competitions c ON c.id=e.competition_id JOIN sports sp ON sp.id=c.sport_id " +
                "JOIN participants home ON home.id=e.home_participant_id JOIN participants away ON away.id=e.away_participant_id " +
                "WHERE (?='' OR e.status=?) AND (?='' OR e.event_key LIKE CONCAT('%',?,'%') OR c.name LIKE CONCAT('%',?,'%') OR home.name LIKE CONCAT('%',?,'%') OR away.name LIKE CONCAT('%',?,'%')) " +
                "ORDER BY e.scheduled_at_utc ASC LIMIT ? OFFSET ?",
                (r,n)->new EventView(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getTimestamp(7).toInstant(),r.getString(8)),
                state,state,search,search,search,search,search,safeSize,(long)safePage*safeSize);
    }

    @GetMapping("/bets")
    public List<BetView> bets(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) {
        int safePage=Math.max(0,page); int safeSize=Math.max(1,Math.min(size,100)); long user=Long.parseLong(jwt.getSubject());
        return jdbc.query("SELECT p.id,CONCAT('SB-',LPAD(p.id,10,'0')),p.status,p.stake,p.currency_code,p.potential_payout,s.payout_amount,p.placed_at_utc " +
                "FROM bet_placements p LEFT JOIN bet_settlements s ON s.placement_id=p.id WHERE p.user_id=? ORDER BY p.placed_at_utc DESC LIMIT ? OFFSET ?",
                (r,n)->new BetView(r.getLong(1),r.getString(2),r.getString(3),r.getBigDecimal(4),r.getString(5),r.getBigDecimal(6),r.getBigDecimal(7),r.getTimestamp(8).toInstant()),
                user,safeSize,(long)safePage*safeSize);
    }

    @GetMapping("/wallet/transactions")
    public List<TransactionView> transactions(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) {
        int safePage=Math.max(0,page); int safeSize=Math.max(1,Math.min(size,100)); long user=Long.parseLong(jwt.getSubject());
        return jdbc.query("SELECT t.id,t.transaction_type,t.amount,t.currency_code,t.created_at_utc,j.source_type,j.source_id " +
                "FROM wallet_transactions t JOIN wallets w ON w.id=t.wallet_id JOIN ledger_journals j ON j.id=t.journal_id " +
                "WHERE w.user_id=? ORDER BY t.created_at_utc DESC LIMIT ? OFFSET ?",
                (r,n)->new TransactionView(r.getLong(1),r.getString(2),r.getBigDecimal(3),r.getString(4),r.getTimestamp(5).toInstant(),r.getString(6),r.getString(7)),
                user,safeSize,(long)safePage*safeSize);
    }
    public record EventView(long id,String eventKey,String sportKey,String competitionName,String homeName,String awayName,java.time.Instant scheduledAtUtc,String status){}
    public record BetView(long id,String receiptId,String status,java.math.BigDecimal stake,String currency,java.math.BigDecimal potentialGrossReturns,java.math.BigDecimal actualReturn,java.time.Instant placedAtUtc){}
    public record TransactionView(long id,String transactionType,java.math.BigDecimal amount,String currency,java.time.Instant createdAtUtc,String sourceType,String sourceId){}
}
