package com.sunsetbet.modules.ledger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Sole application posting path for immutable, balanced general-ledger journals. */
@Service
public class LedgerPostingService {
    private final JdbcTemplate jdbc;
    public LedgerPostingService(JdbcTemplate jdbc){this.jdbc=jdbc;}

    @Transactional
    public long post(String sourceType,String sourceId,String eventType,String idempotencyKey,String currency,
                     String description,List<Line> lines,WalletTransaction walletTransaction){
        return post(sourceType,sourceId,eventType,idempotencyKey,currency,description,lines,walletTransaction,null);
    }

    @Transactional
    public long post(String sourceType,String sourceId,String eventType,String idempotencyKey,String currency,
                     String description,List<Line> lines,WalletTransaction walletTransaction,Long reversesJournalId){
        validate(currency,lines);
        String hash=payloadHash(sourceType,sourceId,eventType,currency,lines,walletTransaction,reversesJournalId);
        List<Long> prior=jdbc.query("SELECT id FROM ledger_journals WHERE idempotency_key=?",(r,n)->r.getLong(1),idempotencyKey);
        if(!prior.isEmpty()){
            List<String> hashes=jdbc.query("SELECT payload_hash FROM financial_posting_controls WHERE journal_id=?",(r,n)->r.getString(1),prior.getFirst());
            if(hashes.isEmpty())throw conflict("Idempotency key belongs to a legacy journal without posting evidence");
            String old=hashes.getFirst();
            if(!hash.equals(old))throw conflict("Ledger idempotency key was reused with a different posting");
            return prior.getFirst();
        }
        jdbc.update("INSERT INTO ledger_journals(source_type,source_id,event_type,idempotency_key,reverses_journal_id,description,posted_at_utc) VALUES(?,?,?,?,?,?,?)",sourceType,sourceId,eventType,idempotencyKey,reversesJournalId,description,Timestamp.from(Instant.now()));
        long journal=jdbc.queryForObject("SELECT id FROM ledger_journals WHERE idempotency_key=?",Long.class,idempotencyKey);
        BigDecimal debits=BigDecimal.ZERO,credits=BigDecimal.ZERO; int number=0;
        for(Line line:lines){
            long accountId=account(currency,line.accountCode(),line.ownerUserId());
            jdbc.update("INSERT INTO ledger_entries(journal_id,entry_number,account_id,direction,amount,currency_code,created_at_utc) VALUES(?,?,?,?,?,?,UTC_TIMESTAMP(6))",journal,++number,accountId,line.direction(),line.amount(),currency);
            if("DEBIT".equals(line.direction()))debits=debits.add(line.amount());else credits=credits.add(line.amount());
        }
        jdbc.update("INSERT INTO financial_posting_controls(journal_id,debit_total,credit_total,payload_hash,posted_at_utc) VALUES(?,?,?,?,UTC_TIMESTAMP(6))",journal,debits,credits,hash);
        if(walletTransaction!=null){
            int inserted=jdbc.update("INSERT INTO wallet_transactions(wallet_id,journal_id,transaction_type,amount,currency_code,created_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",walletTransaction.walletId(),journal,walletTransaction.type(),walletTransaction.amount(),currency);
            if(inserted!=1)throw new IllegalStateException("Wallet subledger transaction was not recorded");
        }
        return journal;
    }

    @Transactional
    public long reverse(long originalJournalId,String reversalSourceType,String reversalSourceId,String idempotencyKey,String description,WalletTransaction walletTransaction){
        Map<String,Object> original=jdbc.queryForMap("SELECT source_type,source_id,event_type FROM ledger_journals WHERE id=? FOR UPDATE",originalJournalId);
        String currency=jdbc.queryForObject("SELECT currency_code FROM ledger_entries WHERE journal_id=? LIMIT 1",String.class,originalJournalId);
        List<Line> opposite=jdbc.query("SELECT a.chart_account_code,a.owner_user_id,e.direction,e.amount FROM ledger_entries e JOIN ledger_accounts a ON a.id=e.account_id WHERE e.journal_id=? ORDER BY e.entry_number",(r,n)->new Line(r.getString(1),r.getObject(2)==null?null:r.getLong(2),"DEBIT".equals(r.getString(3))?"CREDIT":"DEBIT",r.getBigDecimal(4)),originalJournalId);
        return post(reversalSourceType,reversalSourceId,"REVERSAL_"+original.get("event_type"),idempotencyKey,currency,description,opposite,walletTransaction,originalJournalId);
    }

    public long account(String currency,String chartCode,Long owner){
        String scope=jdbc.queryForObject("SELECT account_scope FROM chart_of_accounts WHERE account_code=? AND active=TRUE",String.class,chartCode);
        if("PLAYER".equals(scope)!=(owner!=null))throw new IllegalArgumentException("Chart account scope does not match its owner");
        String accountCode=chartCode;
        if("PLAYER".equals(scope)){String suffix=switch(chartCode){case "PLAYER_AVAILABLE"->"_AVAILABLE";case "PLAYER_RESERVED"->"_RESERVED";case "BETTING_LIABILITY"->"_BETTING_LIABILITY";default->throw new IllegalArgumentException("Unsupported player-scoped chart account: "+chartCode);};accountCode="PLAYER_"+owner+suffix;}
        String accountClass=jdbc.queryForObject("SELECT account_class FROM chart_of_accounts WHERE account_code=?",String.class,chartCode);
        jdbc.update("INSERT IGNORE INTO ledger_accounts(currency_code,account_code,account_type,owner_user_id,chart_account_code) VALUES(?,?,?,?,?)",currency,accountCode,accountClass,owner,chartCode);
        Long id=jdbc.queryForObject("SELECT id FROM ledger_accounts WHERE currency_code=? AND account_code=? AND chart_account_code=?",Long.class,currency,accountCode,chartCode);
        return id;
    }

    /** Allows only a short, explicit wallet balance mutation inside the active ledger transaction. */
    public void mutateWallet(Runnable mutation){
        jdbc.execute("SET @sunsetbet_wallet_posting=1");
        try{mutation.run();}finally{jdbc.execute("SET @sunsetbet_wallet_posting=0");}
    }

    public static void validate(String currency,List<Line> lines){
        if(currency==null||!currency.matches("[A-Z]{3}")||lines==null||lines.size()<2)throw new IllegalArgumentException("A journal requires currency and at least two lines");
        BigDecimal debit=BigDecimal.ZERO,credit=BigDecimal.ZERO;
        for(Line line:lines){
            if(line==null||line.accountCode()==null||line.direction()==null||line.amount()==null)throw new IllegalArgumentException("Journal lines must be complete");
            if(!Set.of("DEBIT","CREDIT").contains(line.direction()))throw new IllegalArgumentException("Direction must be DEBIT or CREDIT");
            if(line.amount().signum()<=0||line.amount().setScale(4,RoundingMode.UNNECESSARY).compareTo(line.amount())!=0)throw new IllegalArgumentException("Ledger amounts must be positive with at most four decimal places");
            boolean playerAccount=line.accountCode().startsWith("PLAYER_")||"BETTING_LIABILITY".equals(line.accountCode());
            if(playerAccount!=(line.ownerUserId()!=null))throw new IllegalArgumentException("Player ledger accounts require an owner");
            if("DEBIT".equals(line.direction()))debit=debit.add(line.amount());else credit=credit.add(line.amount());
        }
        if(debit.compareTo(credit)!=0||debit.signum()<=0)throw new IllegalArgumentException("Journal is unbalanced");
    }

    private String payloadHash(String source,String id,String event,String currency,List<Line> lines,WalletTransaction wallet,Long reverses){
        String canonical=source+"|"+id+"|"+event+"|"+currency+"|"+lines.stream().map(l->l.accountCode()+":"+l.ownerUserId()+":"+l.direction()+":"+l.amount().setScale(4).toPlainString()).sorted().reduce("",(a,b)->a+";"+b)+"|"+(wallet==null?"":wallet.walletId()+":"+wallet.type()+":"+wallet.amount().setScale(4).toPlainString())+"|"+reverses;
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}
    }
    private static ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
    public record Line(String accountCode,Long ownerUserId,String direction,BigDecimal amount){public Line{if(amount!=null)try{amount=amount.setScale(4,RoundingMode.UNNECESSARY);}catch(ArithmeticException e){throw new IllegalArgumentException("Ledger amounts support at most four decimal places",e);}}}
    public record WalletTransaction(long walletId,String type,BigDecimal amount){public WalletTransaction{try{amount=amount.setScale(4,RoundingMode.UNNECESSARY);}catch(ArithmeticException e){throw new IllegalArgumentException("Wallet transactions support at most four decimal places",e);}if(amount.signum()<=0)throw new IllegalArgumentException("Wallet transaction must be positive");}}
}
