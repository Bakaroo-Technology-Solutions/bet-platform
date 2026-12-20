package com.sunsetbet.modules.betslip;

import static com.sunsetbet.modules.betslip.BetSlipDtos.*;
import com.sunsetbet.modules.customer.PlayerOnboardingService;
import com.sunsetbet.modules.ledger.LedgerPostingService;
import com.sunsetbet.modules.odds.OddsManagementService;
import com.sunsetbet.modules.odds.OddsDtos.AcceptedOdds;
import com.sunsetbet.modules.responsibleplay.ResponsibleGamblingService;
import com.sunsetbet.modules.notifications.NotificationService;
import com.sunsetbet.modules.notifications.NotificationEvent;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BetSlipService {
    private final JdbcTemplate jdbc;
    private final OddsManagementService odds;
    private final PlayerOnboardingService eligibility;
    private final LedgerPostingService ledger;
    private ResponsibleGamblingService responsiblePlay;
    private NotificationService notifications;
    @Autowired public BetSlipService(JdbcTemplate jdbc, OddsManagementService odds, PlayerOnboardingService eligibility,LedgerPostingService ledger) {
        this.jdbc=jdbc; this.odds=odds; this.eligibility=eligibility;this.ledger=ledger;
    }
    @Autowired(required=false) public void setResponsibleGamblingService(ResponsibleGamblingService service){this.responsiblePlay=service;}
    @Autowired(required=false) public void setNotificationService(NotificationService service){this.notifications=service;}
    public BetSlipService(JdbcTemplate jdbc,OddsManagementService odds,PlayerOnboardingService eligibility){this(jdbc,odds,eligibility,new LedgerPostingService(jdbc));}

    @Transactional
    public BetSlipView add(long userId,long outcomeId) {
        eligibility.assertEligibleToBet(userId);
        long slipId=draft(userId);
        Slip slip=lockSlip(userId,slipId);
        Selection selection=selection(outcomeId);
        assertSportBettingEnabled(outcomeId);
        if (!selection.marketStatus.equals("OPEN") || !selection.outcomeStatus.equals("ACTIVE") || selection.expiry==null || !selection.expiry.isAfter(Instant.now())) throw conflict("Selection is unavailable; refresh the event odds");
        Integer exists=jdbc.queryForObject("SELECT COUNT(*) FROM bet_slip_items WHERE slip_id=? AND outcome_id=?",Integer.class,slip.id,outcomeId);
        if(exists!=null&&exists>0)return view(slip.id);
        Control control=controls();
        if(!control.enabled)throw conflict("Bet placement is temporarily unavailable");
        List<Long> eventIds=jdbc.query("SELECT DISTINCT e.id FROM bet_slip_items i JOIN market_outcomes o ON o.id=i.outcome_id JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id WHERE i.slip_id=?",(r,n)->r.getLong(1),slip.id);
        if(control.restrictSameEvent && eventIds.contains(selection.eventId))throw bad("Correlated selections from the same event are not supported");
        if(eventIds.size()+1>control.maxSelections)throw bad("Maximum selection count exceeded");
        jdbc.update("INSERT INTO bet_slip_items(slip_id,outcome_id,quoted_odds,added_at_utc) VALUES(?,?,?,UTC_TIMESTAMP(6))",slip.id,outcomeId,selection.price);
        jdbc.update("UPDATE bet_slips SET version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=?",slip.id);
        return view(slip.id);
    }

    @Transactional(readOnly=true)
    public BetSlipView current(long userId) {
        List<Long> ids=jdbc.query("SELECT id FROM bet_slips WHERE user_id=? AND status='DRAFT' ORDER BY updated_at_utc DESC,id DESC LIMIT 1",(r,n)->r.getLong(1),userId);
        return ids.isEmpty()?new BetSlipView(0,"DRAFT","EMPTY","ETB",List.of(),null,null,null,null,false):view(ids.getFirst());
    }

    @Transactional(readOnly=true)
    public BetSlipView quote(long userId,BigDecimal stake) {
        BetSlipView base=current(userId);
        if(base.selections().isEmpty())throw bad("Add at least one selection before requesting a quote");
        Control control=controls(); BigDecimal amount=stake.setScale(2);
        if(amount.compareTo(control.minStake)<0||amount.compareTo(control.maxStake)>0)throw bad("Stake is outside the configured limits");
        for(SelectionView selection:base.selections()){
            assertSportBettingEnabled(selection.outcomeId());
            List<QuoteAvailability> states=jdbc.query("SELECT m.status,o.status,COALESCE(m.betting_cutoff_at_utc,e.scheduled_at_utc),e.status FROM market_outcomes o JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id WHERE o.id=?",(r,n)->new QuoteAvailability(r.getString(1),r.getString(2),r.getTimestamp(3).toInstant(),r.getString(4)),selection.outcomeId());
            if(states.isEmpty()||!"OPEN".equals(states.getFirst().marketStatus)||!"ACTIVE".equals(states.getFirst().outcomeStatus))throw conflict("A selection is closed or suspended");
            QuoteAvailability state=states.getFirst();
            if(!state.cutoff.isAfter(Instant.now())||List.of("FINISHED","CANCELLED","ABANDONED","POSTPONED","SUSPENDED").contains(state.eventStatus))throw conflict("Betting cutoff has passed for this event");
            if(selection.currentOdds()==null||selection.oddsExpireAt()==null||!selection.oddsExpireAt().isAfter(Instant.now()))throw conflict("Odds expired; refresh the bet slip");
        }
        BetSlipCalculation.Quote q=BetSlipCalculation.quote(amount,base.selections().stream().map(SelectionView::currentOdds).toList());
        if(q.potentialGrossReturns().compareTo(control.maxReturn)>0)throw bad("Potential gross returns exceed the configured maximum");
        return new BetSlipView(base.slipId(),base.status(),base.betType(),base.currency(),base.selections(),amount,q.combinedOdds(),q.potentialGrossReturns(),q.potentialNetWinnings(),false);
    }

    @Transactional(readOnly=true)
    public BettingControlsView bettingControls(){Control c=controls();return new BettingControlsView(c.minStake,c.maxStake,c.maxSelections,c.maxReturn,c.restrictSameEvent,c.enabled,c.version);}

    @Transactional
    public BettingControlsView updateBettingControls(long actorId,BettingControlsRequest request){
        if(request.minimumStake().compareTo(request.maximumStake())>0)throw bad("Minimum stake cannot exceed maximum stake");
        int changed=jdbc.update("UPDATE betting_controls SET minimum_stake=?,maximum_stake=?,maximum_selections=?,maximum_potential_return=?,restrict_same_event_accumulators=?,enabled=?,version=version+1 WHERE id=1 AND version=?",request.minimumStake(),request.maximumStake(),request.maximumSelections(),request.maximumPotentialReturn(),request.restrictSameEventAccumulators(),request.enabled(),request.expectedVersion());
        if(changed==0)throw conflict("Betting controls changed; reload before updating");
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'BETTING_CONTROLS_CHANGED','BETTING_CONTROLS','1','SUCCESS',JSON_OBJECT('minimumStake',?,'maximumStake',?,'maximumSelections',?,'maximumPotentialReturn',?,'enabled',?),UTC_TIMESTAMP(6))",actorId,request.minimumStake().toPlainString(),request.maximumStake().toPlainString(),request.maximumSelections(),request.maximumPotentialReturn().toPlainString(),request.enabled());
        return bettingControls();
    }

    @Transactional(readOnly=true)
    public RiskControlsView riskControls(){RiskControl c=riskControl();return new RiskControlsView(c.playerLimit,c.eventLimit,c.marketLimit,c.operatorLimit,c.enabled,c.version);}

    @Transactional
    public RiskControlsView updateRiskControls(long actorId,RiskControlsRequest request){
        jdbc.query("SELECT id FROM trading_exposure_guard WHERE id=1 FOR UPDATE",(r,n)->r.getInt(1));
        int changed=jdbc.update("UPDATE betting_risk_controls SET maximum_player_liability=?,maximum_event_liability=?,maximum_market_liability=?,maximum_operator_liability=?,enabled=?,version=version+1,updated_by=?,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=1 AND version=?",request.maximumPlayerLiability(),request.maximumEventLiability(),request.maximumMarketLiability(),request.maximumOperatorLiability(),request.enabled(),actorId,request.expectedVersion());
        if(changed==0)throw conflict("Risk controls changed; reload before updating");
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'BET_RISK_CONTROLS_CHANGED','BET_RISK_CONTROLS','1','SUCCESS',JSON_OBJECT('maximumPlayerLiability',?,'maximumEventLiability',?,'maximumMarketLiability',?,'maximumOperatorLiability',?,'enabled',?),UTC_TIMESTAMP(6))",actorId,request.maximumPlayerLiability().toPlainString(),request.maximumEventLiability().toPlainString(),request.maximumMarketLiability().toPlainString(),request.maximumOperatorLiability().toPlainString(),request.enabled());
        if(request.enabled())suspendMarketsOverConfiguredLimits(request.maximumEventLiability(),request.maximumMarketLiability(),request.maximumOperatorLiability());
        return riskControls();
    }

    @Transactional
    public BetSlipView remove(long userId,long outcomeId) {
        long slipId=draft(userId); lockSlip(userId,slipId);
        int removed=jdbc.update("DELETE FROM bet_slip_items WHERE slip_id=? AND outcome_id=?",slipId,outcomeId);
        if(removed==0)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Selection not found in current bet slip");
        jdbc.update("UPDATE bet_slips SET version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=?",slipId);
        return view(slipId);
    }

    @Transactional(noRollbackFor=ExposureLimitExceededException.class)
    public BetAcceptedView submit(long userId,SubmitBetRequest request) {
        return submit(userId,request,null);
    }

    @Transactional(noRollbackFor=ExposureLimitExceededException.class)
    public BetAcceptedView submit(long userId,SubmitBetRequest request,String sessionId) {
        if(request.idempotencyKey()==null||request.idempotencyKey().isBlank())throw bad("An idempotency key is required");
        jdbc.query("SELECT id FROM users WHERE id=? FOR UPDATE",(r,n)->r.getLong(1),userId);
        jdbc.query("SELECT user_id FROM customer_profiles WHERE user_id=? FOR UPDATE",(r,n)->r.getLong(1),userId);
        eligibility.assertEligibleToBet(userId);
        List<PriorPlacement> prior=jdbc.query("SELECT id,receipt_id,status,currency_code,stake,potential_payout,placed_at_utc FROM bet_placements WHERE user_id=? AND idempotency_key=?",(r,n)->new PriorPlacement(r.getLong("id"),r.getString("receipt_id"),r.getString("status"),r.getString("currency_code"),r.getBigDecimal("stake"),r.getBigDecimal("potential_payout"),r.getTimestamp("placed_at_utc").toInstant()),userId,request.idempotencyKey());
        long slipId=prior.isEmpty()?currentDraftId(userId):0;
        List<Long> requestOutcomes=prior.isEmpty()
                ?jdbc.query("SELECT outcome_id FROM bet_slip_items WHERE slip_id=? ORDER BY outcome_id",(r,n)->r.getLong(1),slipId)
                :jdbc.query("SELECT outcome_id FROM bet_selections WHERE placement_id=? ORDER BY outcome_id",(r,n)->r.getLong(1),prior.getFirst().id);
        String versions=request.acceptedOdds().stream().sorted(Comparator.comparingLong(AcceptedOddsVersion::outcomeId)).map(v->v.outcomeId()+":"+v.version()).toList().toString();
        String hash=sha256(request.stake().setScale(2).toPlainString()+"|"+request.confirmChangedOdds()+"|"+requestOutcomes+"|"+versions);
        if(!prior.isEmpty()) {
            String previous=jdbc.queryForObject("SELECT request_hash FROM bet_placements WHERE user_id=? AND idempotency_key=?",String.class,userId,request.idempotencyKey());
            if(!hash.equals(previous))throw conflict("Idempotency key was already used with a different request");
            PriorPlacement old=prior.getFirst();
            List<BigDecimal> prices=jdbc.query("SELECT odds_at_placement FROM bet_selections WHERE placement_id=? ORDER BY id",(r,n)->r.getBigDecimal(1),old.id);
            BetSlipCalculation.Quote oldQuote=BetSlipCalculation.quote(old.stake,prices);
            return new BetAcceptedView(old.id,old.receiptId,old.status,prices.size()==1?"SINGLE":"ACCUMULATOR",old.currency,old.stake,oldQuote.combinedOdds(),old.gross,old.gross.subtract(old.stake).setScale(2),false,acceptedSelectionViews(old.id),old.at);
        }
        lockSlip(userId,slipId);
        List<SlipItem> items=jdbc.query("SELECT i.outcome_id,i.quoted_odds,e.id event_id,m.id market_id,m.market_key,o.outcome_key,o.status outcome_status,m.status market_status FROM bet_slip_items i JOIN market_outcomes o ON o.id=i.outcome_id JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id WHERE i.slip_id=? ORDER BY e.id,m.id,o.id",(r,n)->new SlipItem(r.getLong("outcome_id"),r.getBigDecimal("quoted_odds"),r.getLong("event_id"),r.getLong("market_id"),r.getString("market_key"),r.getString("outcome_key"),r.getString("outcome_status"),r.getString("market_status")),slipId);
        if(items.isEmpty())throw bad("Add at least one selection before submitting");
        Control control=controls();
        if(!control.enabled)throw conflict("Bet placement is temporarily unavailable");
        List<Long> requestedVersions=request.acceptedOdds().stream().map(AcceptedOddsVersion::outcomeId).sorted().toList();
        List<Long> slipOutcomeIds=items.stream().map(SlipItem::outcomeId).sorted().toList();
        if(!requestedVersions.equals(slipOutcomeIds)||request.acceptedOdds().stream().map(AcceptedOddsVersion::outcomeId).distinct().count()!=request.acceptedOdds().size())throw bad("Reviewed odds versions must match every slip selection exactly");
        if(items.size()>control.maxSelections)throw bad("Maximum selection count exceeded");
        if(items.size()>1 && control.restrictSameEvent && items.stream().map(SlipItem::eventId).distinct().count()!=items.size())throw bad("Correlated selections from the same event are not supported");
        BigDecimal stake=request.stake().setScale(2);
        if(stake.compareTo(control.minStake)<0 || stake.compareTo(control.maxStake)>0)throw bad("Stake is outside the configured limits");
        // Shared guard serializes exposure reads and bet inserts across all events and players.
        // At initial scale this trades throughput for a simple, provable no-overdraft invariant.
        jdbc.query("SELECT id FROM trading_exposure_guard WHERE id=1 FOR UPDATE",(r,n)->r.getInt(1));
        control=controls();
        if(!control.enabled)throw conflict("Bet placement is temporarily unavailable");
        // Keep deterministic event lock ordering for sports updates and market suspensions.
        List<Long> eventIds=items.stream().map(SlipItem::eventId).distinct().sorted().toList();
        for(long eventId:eventIds)jdbc.query("SELECT id FROM sports_events WHERE id=? FOR UPDATE",(r,n)->r.getLong(1),eventId);
        List<Wallet> wallets=jdbc.query("SELECT id,available_balance,status FROM wallets WHERE user_id=? AND currency_code='ETB' FOR UPDATE",(r,n)->new Wallet(r.getLong(1),r.getBigDecimal(2),r.getString(3)),userId);
        if(wallets.isEmpty()||!"ACTIVE".equals(wallets.getFirst().status))throw conflict("ETB wallet is unavailable");
        Wallet wallet=wallets.getFirst(); if(wallet.available.compareTo(stake)<0)throw conflict("Insufficient available funds");
        if(responsiblePlay!=null)responsiblePlay.assertBetAllowed(userId,stake,sessionId);else assertResponsibleLimit(userId,stake);
        List<BigDecimal> acceptedPrices=new ArrayList<>(); List<AcceptedOdds> accepted=new ArrayList<>();
        boolean acceptedChangedOdds=false;
        for(SlipItem item:items) {
            assertSportBettingEnabled(item.outcomeId);
            if(!"OPEN".equals(item.marketStatus)||!"ACTIVE".equals(item.outcomeStatus))throw conflict("A selection is closed or suspended");
            long reviewedVersion=request.acceptedOdds().stream().filter(v->v.outcomeId()==item.outcomeId).findFirst().orElseThrow().version();
            AcceptedOdds currentOdds=odds.acceptForPlacement(item.outcomeId,item.quotedOdds,request.confirmChangedOdds(),reviewedVersion);
            if(currentOdds.decimalOdds().compareTo(item.quotedOdds)!=0)acceptedChangedOdds=true;
            accepted.add(currentOdds); acceptedPrices.add(currentOdds.decimalOdds());
        }
        BetSlipCalculation.Quote quote=BetSlipCalculation.quote(stake,acceptedPrices);
        if(quote.potentialGrossReturns().compareTo(control.maxReturn)>0)throw bad("Potential gross returns exceed the configured maximum");
        RiskControl risk=riskControl();
        if(risk.enabled){
            BigDecimal playerExposure=jdbc.queryForObject("SELECT COALESCE(SUM(p.potential_payout),0) FROM bet_placements p WHERE p.user_id=? AND p.status IN ('ACCEPTED','PENDING_SETTLEMENT')",BigDecimal.class,userId);
            if(playerExposure.add(quote.potentialGrossReturns()).compareTo(risk.playerLimit)>0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Player risk exposure limit would be exceeded");
            for(long eventId:eventIds){
                BigDecimal eventExposure=jdbc.queryForObject("SELECT COALESCE(SUM(payout),0) FROM (SELECT DISTINCT p.id,p.potential_payout payout FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id JOIN betting_markets m ON m.id=s.market_id WHERE m.event_id=? AND p.status IN ('ACCEPTED','PENDING_SETTLEMENT')) e",BigDecimal.class,eventId);
                if(eventExposure.add(quote.potentialGrossReturns()).compareTo(risk.eventLimit)>0)throw suspendForExposure(items.stream().filter(i->i.eventId==eventId).map(SlipItem::marketId).distinct().toList(),"EVENT_LIMIT","Event risk exposure limit would be exceeded",eventId);
            }
            BigDecimal operatorExposure=jdbc.queryForObject("SELECT COALESCE(SUM(potential_payout),0) FROM bet_placements WHERE status IN ('ACCEPTED','PENDING_SETTLEMENT')",BigDecimal.class);
            if(operatorExposure.add(quote.potentialGrossReturns()).compareTo(risk.operatorLimit)>0)throw suspendForExposure(items.stream().map(SlipItem::marketId).distinct().toList(),"OPERATOR_LIMIT","Operator risk exposure limit would be exceeded",1L);
            for(long marketId:items.stream().map(SlipItem::marketId).distinct().toList()){
                BigDecimal marketExposure=jdbc.queryForObject("SELECT COALESCE(SUM(payout),0) FROM (SELECT DISTINCT p.id,p.potential_payout payout FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id WHERE s.market_id=? AND p.status IN ('ACCEPTED','PENDING_SETTLEMENT')) m",BigDecimal.class,marketId);
                if(marketExposure.add(quote.potentialGrossReturns()).compareTo(risk.marketLimit)>0)throw suspendForExposure(List.of(marketId),"MARKET_LIMIT","Market risk exposure limit would be exceeded",marketId);
            }
        }
        Instant now=Instant.now();
        String receiptId=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO bet_placements(slip_id,user_id,currency_code,stake,potential_payout,potential_net_winnings,receipt_id,status,idempotency_key,request_hash,placed_at_utc,accepted_changed_odds) VALUES(?,?,'ETB',?,?,?,?,'ACCEPTED',?,?,?,?)",slipId,userId,stake,quote.potentialGrossReturns(),quote.potentialNetWinnings(),receiptId,request.idempotencyKey(),hash,Timestamp.from(now),acceptedChangedOdds);
        long placementId=jdbc.queryForObject("SELECT id FROM bet_placements WHERE user_id=? AND idempotency_key=?",Long.class,userId,request.idempotencyKey());
        for(int i=0;i<items.size();i++) {
            SlipItem item=items.get(i);
            jdbc.update("INSERT INTO bet_selections(placement_id,outcome_id,market_key_snapshot,outcome_key_snapshot,odds_at_placement,odds_version_snapshot,market_id,settlement_rule_version_snapshot,settlement_rule_snapshot) SELECT ?,?,?,?,?,?,m.id,r.rule_version,JSON_OBJECT('ruleVersion',r.rule_version,'scoringScope',r.scoring_scope,'matchPeriod',r.match_period,'cancellationRule',r.cancellation_rule,'conditions',r.settlement_conditions) FROM betting_markets m JOIN market_settlement_rules r ON r.market_id=m.id AND r.rule_version=m.current_rule_version WHERE m.id=?",placementId,item.outcomeId,item.marketKey,item.outcomeKey,accepted.get(i).decimalOdds(),accepted.get(i).version(),item.marketId);
        }
        int[] debited={0}; ledger.mutateWallet(()->debited[0]=jdbc.update("UPDATE wallets SET available_balance=available_balance-?,reserved_balance=reserved_balance+?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND available_balance>=? AND status='ACTIVE'",stake,stake,wallet.id,stake));
        if(debited[0]!=1)throw conflict("Insufficient available funds");
        postStakeReservation(userId,wallet.id,placementId,stake);
        jdbc.update("UPDATE bet_slips SET status='SUBMITTED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND status='DRAFT'",slipId);
        jdbc.update("INSERT INTO bet_placement_outbox(event_id,placement_id,event_type,payload,status,available_at_utc,created_at_utc) VALUES(?,?,'BET_PLACED',JSON_OBJECT('eventId',?,'placementId',?,'receiptId',?,'playerId',?,'currency','ETB','stake',CAST(? AS CHAR),'potentialGrossReturns',CAST(? AS CHAR),'potentialNetWinnings',CAST(? AS CHAR),'selections',(SELECT JSON_ARRAYAGG(JSON_OBJECT('outcomeId',s.outcome_id,'marketId',s.market_id,'marketKey',s.market_key_snapshot,'outcomeKey',s.outcome_key_snapshot,'odds',CAST(s.odds_at_placement AS CHAR),'oddsVersion',s.odds_version_snapshot)) FROM bet_selections s WHERE s.placement_id=?)), 'PENDING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",receiptId,placementId,receiptId,placementId,receiptId,userId,stake.toPlainString(),quote.potentialGrossReturns().toPlainString(),quote.potentialNetWinnings().toPlainString(),placementId);
        if(notifications!=null)notifications.essential(userId,NotificationEvent.BET_ACCEPTED,"BET_PLACEMENT",Long.toString(placementId),"BET_ACCEPTED:"+placementId);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'BET_PLACED','BET_PLACEMENT',?,'SUCCESS',JSON_OBJECT('currency','ETB','selectionCount',?),UTC_TIMESTAMP(6))",userId,Long.toString(placementId),items.size());
        return new BetAcceptedView(placementId,receiptId,"ACCEPTED",items.size()==1?"SINGLE":"ACCUMULATOR","ETB",stake,quote.combinedOdds(),quote.potentialGrossReturns(),quote.potentialNetWinnings(),false,acceptedSelectionViews(placementId),now);
    }

    private List<AcceptedSelectionView> acceptedSelectionViews(long placementId){return jdbc.query("SELECT outcome_id,market_key_snapshot,outcome_key_snapshot,odds_at_placement,odds_version_snapshot FROM bet_selections WHERE placement_id=? ORDER BY id",(r,n)->new AcceptedSelectionView(r.getLong(1),r.getString(2),r.getString(3),r.getBigDecimal(4),r.getLong(5)),placementId);}

    private void postStakeReservation(long userId,long walletId,long placementId,BigDecimal amount) {
        String key="BET_STAKE:"+placementId;
        var lines=List.of(new LedgerPostingService.Line("PLAYER_AVAILABLE",userId,"DEBIT",amount),new LedgerPostingService.Line("PLAYER_RESERVED",userId,"CREDIT",amount),new LedgerPostingService.Line("PLAYER_RESERVED",userId,"DEBIT",amount),new LedgerPostingService.Line("BETTING_LIABILITY",userId,"CREDIT",amount));
        ledger.post("BET_PLACEMENT",Long.toString(placementId),"STAKE_RESERVED",key,"ETB","Simulated bet stake reserve and betting liability",lines,new LedgerPostingService.WalletTransaction(walletId,"BET_STAKE_RESERVED",amount));
    }

    private void assertResponsibleLimit(long userId,BigDecimal stake) {
        List<MapLimit> limits=jdbc.query("SELECT amount,period_type FROM responsible_gambling_limits WHERE user_id=? AND limit_type IN ('STAKE','WAGER') AND currency_code='ETB' AND effective_at_utc<=UTC_TIMESTAMP(6) AND (expires_at_utc IS NULL OR expires_at_utc>UTC_TIMESTAMP(6)) ORDER BY effective_at_utc DESC",(r,n)->new MapLimit(r.getBigDecimal(1),r.getString(2)),userId);
        for(MapLimit limit:limits) {
            Instant since=switch(limit.period.toUpperCase(Locale.ROOT)){case "DAILY","DAY"->Instant.now().minusSeconds(86400);case "WEEKLY","WEEK"->Instant.now().minusSeconds(604800);case "MONTHLY","MONTH"->Instant.now().minusSeconds(2592000);default->null;};
            if(since==null)continue;
            BigDecimal used=jdbc.queryForObject("SELECT COALESCE(SUM(stake),0) FROM bet_placements WHERE user_id=? AND status IN ('ACCEPTED','PENDING_SETTLEMENT','SETTLED') AND placed_at_utc>=?",BigDecimal.class,userId,Timestamp.from(since));
            if(used.add(stake).compareTo(limit.amount)>0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Responsible gambling stake limit would be exceeded");
        }
    }

    private BetSlipView view(long id) {
        List<SelectionView> selections=jdbc.query("SELECT i.outcome_id,CONCAT(h.name,' vs ',a.name) event,m.market_key,o.label,i.quoted_odds,c.decimal_odds,c.source_version,c.expires_at_utc FROM bet_slip_items i JOIN market_outcomes o ON o.id=i.outcome_id JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id JOIN participants h ON h.id=e.home_participant_id JOIN participants a ON a.id=e.away_participant_id LEFT JOIN odds_current c ON c.outcome_id=o.id WHERE i.slip_id=? ORDER BY i.id",(r,n)->new SelectionView(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getBigDecimal(5),r.getBigDecimal(6),r.getLong(7),r.getTimestamp(8)==null?null:r.getTimestamp(8).toInstant()),id);
        List<Map<String,Object>> slip=jdbc.queryForList("SELECT status,currency_code FROM bet_slips WHERE id=?",id);
        if(slip.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Bet slip not found");
        return new BetSlipView(id,(String)slip.getFirst().get("status"),selections.isEmpty()?"EMPTY":selections.size()==1?"SINGLE":"ACCUMULATOR",(String)slip.getFirst().get("currency_code"),selections,null,null,null,null,false);
    }
    private long draft(long userId){jdbc.query("SELECT id FROM users WHERE id=? FOR UPDATE",(r,n)->r.getLong(1),userId);List<Long> ids=jdbc.query("SELECT id FROM bet_slips WHERE user_id=? AND status='DRAFT' ORDER BY updated_at_utc DESC,id DESC LIMIT 1",(r,n)->r.getLong(1),userId);if(!ids.isEmpty())return ids.getFirst();jdbc.update("INSERT INTO bet_slips(user_id,currency_code,status,created_at_utc,updated_at_utc) VALUES(?,'ETB','DRAFT',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",userId);return jdbc.queryForObject("SELECT id FROM bet_slips WHERE user_id=? AND status='DRAFT' ORDER BY id DESC LIMIT 1",Long.class,userId);}
    private long currentDraftId(long u){List<Long>x=jdbc.query("SELECT id FROM bet_slips WHERE user_id=? AND status='DRAFT' ORDER BY updated_at_utc DESC,id DESC LIMIT 1",(r,n)->r.getLong(1),u);if(x.isEmpty())throw conflict("No open bet slip");return x.getFirst();}
    private Slip lockSlip(long user,long id){List<Slip>x=jdbc.query("SELECT id FROM bet_slips WHERE id=? AND user_id=? AND status='DRAFT' FOR UPDATE",(r,n)->new Slip(r.getLong(1)),id,user);if(x.isEmpty())throw conflict("Bet slip is no longer open");return x.getFirst();}
    private Selection selection(long id){List<Selection>x=jdbc.query("SELECT e.id event_id,m.id market_id,m.status market_status,o.status outcome_status,c.decimal_odds,c.expires_at_utc FROM market_outcomes o JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id LEFT JOIN odds_current c ON c.outcome_id=o.id WHERE o.id=?",(r,n)->new Selection(r.getLong("event_id"),r.getLong("market_id"),r.getString("market_status"),r.getString("outcome_status"),r.getBigDecimal("decimal_odds"),r.getTimestamp("expires_at_utc")==null?null:r.getTimestamp("expires_at_utc").toInstant()),id);if(x.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Outcome not found");return x.getFirst();}
    private Control controls(){return jdbc.queryForObject("SELECT c.minimum_stake,c.maximum_stake,c.maximum_selections,c.maximum_potential_return,c.restrict_same_event_accumulators,(c.enabled AND g.enabled AND NOT g.maintenance_mode),c.version FROM betting_controls c JOIN runtime_betting_controls g ON g.id=1 WHERE c.id=1",(r,n)->new Control(r.getBigDecimal(1),r.getBigDecimal(2),r.getInt(3),r.getBigDecimal(4),r.getBoolean(5),r.getBoolean(6),r.getLong(7)));}
    private void assertSportBettingEnabled(long outcomeId){Integer allowed=jdbc.queryForObject("SELECT CASE WHEN COALESCE(c.enabled,TRUE) THEN 1 ELSE 0 END FROM market_outcomes o JOIN betting_markets m ON m.id=o.market_id JOIN sports_events e ON e.id=m.event_id JOIN competitions cp ON cp.id=e.competition_id LEFT JOIN sport_betting_controls c ON c.sport_id=cp.sport_id WHERE o.id=?",Integer.class,outcomeId);if(allowed==null||allowed!=1)throw conflict("Betting is suspended for this sport");}
    private RiskControl riskControl(){return jdbc.queryForObject("SELECT maximum_player_liability,maximum_event_liability,maximum_market_liability,maximum_operator_liability,enabled,version FROM betting_risk_controls WHERE id=1",(r,n)->new RiskControl(r.getBigDecimal(1),r.getBigDecimal(2),r.getBigDecimal(3),r.getBigDecimal(4),r.getBoolean(5),r.getLong(6)));}
    private ExposureLimitExceededException suspendForExposure(List<Long> marketIds,String reason,String message,long targetId){
        suspendMarkets(marketIds,reason,targetId);
        return new ExposureLimitExceededException(message);
    }
    private void suspendMarketsOverConfiguredLimits(BigDecimal eventLimit,BigDecimal marketLimit,BigDecimal operatorLimit){
        List<Long> overMarkets=jdbc.query("SELECT market_id FROM (SELECT s.market_id,SUM(p.potential_payout) liability FROM (SELECT DISTINCT p.id,p.potential_payout,s.market_id FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id WHERE p.status IN ('ACCEPTED','PENDING_SETTLEMENT')) s JOIN bet_placements p ON p.id=s.id GROUP BY market_id) x WHERE liability>?",(r,n)->r.getLong(1),marketLimit);
        suspendMarkets(overMarkets,"MARKET_LIMIT_REDUCED",0);
        List<Long> overEvents=jdbc.query("SELECT event_id FROM (SELECT event_id,SUM(payout) liability FROM (SELECT DISTINCT p.id,p.potential_payout payout,m.event_id FROM bet_placements p JOIN bet_selections s ON s.placement_id=p.id JOIN betting_markets m ON m.id=s.market_id WHERE p.status IN ('ACCEPTED','PENDING_SETTLEMENT')) x GROUP BY event_id) e WHERE liability>?",(r,n)->r.getLong(1),eventLimit);
        if(!overEvents.isEmpty()){
            for(Long event:overEvents){List<Long> affected=jdbc.query("SELECT id FROM betting_markets WHERE status='OPEN' AND event_id=?",(r,n)->r.getLong(1),event);suspendMarkets(affected,"EVENT_LIMIT_REDUCED",event);}
        }
        BigDecimal operatorExposure=jdbc.queryForObject("SELECT COALESCE(SUM(potential_payout),0) FROM bet_placements WHERE status IN ('ACCEPTED','PENDING_SETTLEMENT')",BigDecimal.class);
        if(operatorExposure.compareTo(operatorLimit)>0){List<Long> affected=jdbc.query("SELECT DISTINCT m.id FROM betting_markets m JOIN bet_selections s ON s.market_id=m.id JOIN bet_placements p ON p.id=s.placement_id WHERE m.status='OPEN' AND p.status IN ('ACCEPTED','PENDING_SETTLEMENT')",(r,n)->r.getLong(1));suspendMarkets(affected,"OPERATOR_LIMIT_REDUCED",1);}
    }
    private void suspendMarkets(List<Long> marketIds,String reason,long triggerId){
        for(long marketId:marketIds){int count=jdbc.update("UPDATE betting_markets SET status='SUSPENDED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND status='OPEN'",marketId);if(count==1)jdbc.update("INSERT INTO audit_events(action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES('TRADING_AUTO_SUSPENSION','BETTING_MARKET',?,'SUCCESS',JSON_OBJECT('reason',?,'triggerId',?),UTC_TIMESTAMP(6))",Long.toString(marketId),reason,triggerId);}
    }
    private static final class ExposureLimitExceededException extends ResponseStatusException {
        ExposureLimitExceededException(String message){super(HttpStatus.FORBIDDEN,message);}
    }
    private static String sha256(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    private static ResponseStatusException bad(String s){return new ResponseStatusException(HttpStatus.BAD_REQUEST,s);} private static ResponseStatusException conflict(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
    private record Slip(long id){} private record Wallet(long id,BigDecimal available,String status){} private record Selection(long eventId,long marketId,String marketStatus,String outcomeStatus,BigDecimal price,Instant expiry){} private record Control(BigDecimal minStake,BigDecimal maxStake,int maxSelections,BigDecimal maxReturn,boolean restrictSameEvent,boolean enabled,long version){} private record RiskControl(BigDecimal playerLimit,BigDecimal eventLimit,BigDecimal marketLimit,BigDecimal operatorLimit,boolean enabled,long version){} private record SlipItem(long outcomeId,BigDecimal quotedOdds,long eventId,long marketId,String marketKey,String outcomeKey,String outcomeStatus,String marketStatus){} private record MapLimit(BigDecimal amount,String period){} private record PriorPlacement(long id,String receiptId,String status,String currency,BigDecimal stake,BigDecimal gross,Instant at){}
    private record QuoteAvailability(String marketStatus,String outcomeStatus,Instant cutoff,String eventStatus){}
}
