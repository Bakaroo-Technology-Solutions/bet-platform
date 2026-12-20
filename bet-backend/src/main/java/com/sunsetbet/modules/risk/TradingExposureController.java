package com.sunsetbet.modules.risk;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** Read-only operational liability view. It contains no behavioral or vulnerability profiling. */
@RestController
@RequestMapping("/api/v1/admin/trading/exposure")
@PreAuthorize("hasAuthority('PERM_TRADING_EXPOSURE_READ') or hasAuthority('PERM_RISK_MANAGE')")
public class TradingExposureController {
    private final JdbcTemplate jdbc;
    public TradingExposureController(JdbcTemplate jdbc){this.jdbc=jdbc;}

    @GetMapping
    public Map<String,Object> exposure(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(required=false) String exposureType,@RequestParam(required=false) String search,
            @RequestParam(required=false) String sort){
        if(page<0||size<1||size>100)throw new IllegalArgumentException("Invalid page or size");
        List<Map<String,Object>> rows=new ArrayList<>();
        rows.addAll(jdbc.queryForList("SELECT 'OPERATOR' exposureType,'ETB' currency,NULL eventId,NULL marketId,NULL outcomeId,'All operator exposure' label,COUNT(*) acceptedBets,COALESCE(SUM(stake),0) acceptedStakes,COALESCE(SUM(potential_payout),0) outstandingPotentialPayouts,COALESCE(SUM(CASE WHEN selection_count>1 THEN potential_payout ELSE 0 END),0) accumulatorLiability,100.00 concentrationPct FROM (SELECT p.id,p.stake,p.potential_payout,(SELECT COUNT(*) FROM bet_selections s WHERE s.placement_id=p.id) selection_count FROM bet_placements p WHERE p.status IN ('ACCEPTED','PENDING_SETTLEMENT') AND p.currency_code='ETB') x"));
        rows.addAll(jdbc.queryForList("SELECT 'EVENT' exposureType,'ETB' currency,eventId,NULL marketId,NULL outcomeId,label,COUNT(*) acceptedBets,SUM(stake) acceptedStakes,SUM(payout) outstandingPotentialPayouts,SUM(IF(selection_count>1,payout,0)) accumulatorLiability,ROUND(100*SUM(payout)/NULLIF(SUM(SUM(payout)) OVER (),0),2) concentrationPct FROM (SELECT DISTINCT p.id,p.stake,p.potential_payout payout,(SELECT COUNT(*) FROM bet_selections sx WHERE sx.placement_id=p.id) selection_count,e.id eventId,e.event_key label FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id JOIN betting_markets m ON m.id=s.market_id JOIN sports_events e ON e.id=m.event_id WHERE p.status IN ('ACCEPTED','PENDING_SETTLEMENT') AND p.currency_code='ETB') x GROUP BY eventId,label ORDER BY outstandingPotentialPayouts DESC LIMIT ?",500));
        rows.addAll(jdbc.queryForList("SELECT 'MARKET' exposureType,'ETB' currency,eventId,marketId,NULL outcomeId,label,COUNT(*) acceptedBets,SUM(stake) acceptedStakes,SUM(payout) outstandingPotentialPayouts,SUM(IF(selection_count>1,payout,0)) accumulatorLiability,ROUND(100*SUM(payout)/NULLIF(SUM(SUM(payout)) OVER (),0),2) concentrationPct FROM (SELECT DISTINCT p.id,p.stake,p.potential_payout payout,(SELECT COUNT(*) FROM bet_selections sx WHERE sx.placement_id=p.id) selection_count,e.id eventId,m.id marketId,m.market_key label FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id JOIN betting_markets m ON m.id=s.market_id JOIN sports_events e ON e.id=m.event_id WHERE p.status IN ('ACCEPTED','PENDING_SETTLEMENT') AND p.currency_code='ETB') x GROUP BY eventId,marketId,label ORDER BY outstandingPotentialPayouts DESC LIMIT ?",500));
        rows.addAll(jdbc.queryForList("SELECT 'OUTCOME' exposureType,'ETB' currency,eventId,marketId,outcomeId,label,COUNT(*) acceptedBets,SUM(stake) acceptedStakes,SUM(payout) outstandingPotentialPayouts,SUM(IF(selection_count>1,payout,0)) accumulatorLiability,ROUND(100*SUM(payout)/NULLIF(SUM(SUM(payout)) OVER (),0),2) concentrationPct FROM (SELECT DISTINCT p.id,p.stake,p.potential_payout payout,(SELECT COUNT(*) FROM bet_selections sx WHERE sx.placement_id=p.id) selection_count,e.id eventId,m.id marketId,o.id outcomeId,CONCAT(m.market_key,' / ',o.outcome_key) label FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id JOIN market_outcomes o ON o.id=s.outcome_id JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id WHERE p.status IN ('ACCEPTED','PENDING_SETTLEMENT') AND p.currency_code='ETB') x GROUP BY eventId,marketId,outcomeId,label ORDER BY outstandingPotentialPayouts DESC LIMIT ?",500));
        rows.addAll(jdbc.queryForList("SELECT 'FEED' exposureType,c.provider_key label,c.feed_type feedType,h.freshness_status freshnessStatus,h.last_received_at_utc lastReceivedAtUtc,h.stale_after_seconds staleAfterSeconds,p.circuit_state circuitState,p.last_failure_code lastFailureCode FROM sports_data_provider_configs c LEFT JOIN sports_data_feed_health h ON h.provider_key=c.provider_key AND h.feed_type=c.feed_type LEFT JOIN sports_data_provider_health p ON p.provider_key=c.provider_key ORDER BY c.provider_key,c.feed_type LIMIT ?",500));
        Object refreshed=jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)",java.sql.Timestamp.class);
        rows.forEach(row->row.put("refreshedAtUtc",refreshed));
        if(exposureType!=null&&!exposureType.isBlank())rows.removeIf(r->!exposureType.equalsIgnoreCase(String.valueOf(r.get("exposureType"))));
        if(search!=null&&!search.isBlank())rows.removeIf(r->!String.valueOf(r.getOrDefault("label","")).toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT)));
        Comparator<Map<String,Object>> order=Comparator.comparing(r->String.valueOf(r.get("exposureType")));
        if(sort!=null&&!sort.isBlank()){
            String[] parts=sort.split(",",2); String field=parts[0]; boolean descending=parts.length>1&&"desc".equalsIgnoreCase(parts[1]);
            if(!Set.of("label","exposureType","acceptedBets","acceptedStakes","outstandingPotentialPayouts","accumulatorLiability","concentrationPct","freshnessStatus","lastReceivedAtUtc").contains(field))throw new IllegalArgumentException("Unsupported exposure sort field");
            Comparator<Map<String,Object>> requested=Comparator.comparing(r->String.valueOf(r.getOrDefault(field,"")),String.CASE_INSENSITIVE_ORDER);
            if(Set.of("acceptedBets","acceptedStakes","outstandingPotentialPayouts","accumulatorLiability","concentrationPct").contains(field))requested=Comparator.comparing(r->number(r.get(field)));
            order=requested; if(descending)order=order.reversed();
        } else order=order.thenComparing((a,b)->Double.compare(number(b.get("outstandingPotentialPayouts")),number(a.get("outstandingPotentialPayouts"))));
        rows.sort(order);
        int from=Math.min(rows.size(),page*size),to=Math.min(rows.size(),from+size);
        return Map.of("content",rows.subList(from,to),"page",page,"size",size,"totalElements",rows.size(),"totalPages",(rows.size()+size-1)/size);
    }
    private static double number(Object value){return value instanceof Number n?n.doubleValue():0d;}
}
