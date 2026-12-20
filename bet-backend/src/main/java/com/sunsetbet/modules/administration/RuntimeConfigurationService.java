package com.sunsetbet.modules.administration;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class RuntimeConfigurationService {
    private final JdbcTemplate jdbc;
    private static final Map<String,String> ALLOWED=Map.of(
        "runtime.sports-feed-freshness-seconds","INTEGER",
        "runtime.settlement-processing-enabled","BOOLEAN",
        "runtime.notifications-enabled","BOOLEAN",
        "runtime.payment-provider-mock-enabled","BOOLEAN");
    public RuntimeConfigurationService(JdbcTemplate jdbc){this.jdbc=jdbc;}

    public List<SettingView> settings(){return jdbc.query("SELECT setting_key,setting_value,value_type,version,updated_at_utc FROM system_settings WHERE setting_key LIKE 'runtime.%' ORDER BY setting_key",(r,n)->new SettingView(r.getString(1),r.getString(2),r.getString(3),r.getLong(4),r.getTimestamp(5).toInstant()));}

    @Transactional public SettingView update(String key,String value,long expectedVersion,long actor){
        String type=ALLOWED.get(key);if(type==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Runtime setting is not editable through this API");
        validate(key,value);
        List<SettingView> current=jdbc.query("SELECT setting_key,setting_value,value_type,version,updated_at_utc FROM system_settings WHERE setting_key=? FOR UPDATE",(r,n)->new SettingView(r.getString(1),r.getString(2),r.getString(3),r.getLong(4),r.getTimestamp(5).toInstant()),key);
        if(current.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Runtime setting not found");SettingView before=current.getFirst();
        if(before.version()!=expectedVersion)throw new ResponseStatusException(HttpStatus.CONFLICT,"Runtime setting changed; reload before updating");
        jdbc.update("UPDATE system_settings SET setting_value=?,version=version+1,value_type=?,updated_by=?,updated_at_utc=UTC_TIMESTAMP(6) WHERE setting_key=? AND version=?",value,type,actor,key,expectedVersion);
        if("runtime.sports-feed-freshness-seconds".equals(key))jdbc.update("UPDATE sports_data_feed_health h JOIN sports_data_provider_configs p ON p.provider_key=h.provider_key AND p.feed_type=h.feed_type SET h.stale_after_seconds=LEAST(p.stale_after_seconds,CAST(? AS UNSIGNED)),h.updated_at_utc=UTC_TIMESTAMP(6)",value);
        jdbc.update("INSERT INTO runtime_settings_history(setting_key,old_value,new_value,version,actor_user_id,changed_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",key,before.value(),value,expectedVersion+1,actor);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'RUNTIME_SETTING_CHANGED','SYSTEM_SETTING',?,'SUCCESS',JSON_OBJECT('valueType',?,'version',?),UTC_TIMESTAMP(6))",actor,key,type,expectedVersion+1);
        return settings().stream().filter(s->s.key().equals(key)).findFirst().orElseThrow();
    }

    public BettingAvailability availability(){Map<String,Object> row=jdbc.queryForMap("SELECT enabled,maintenance_mode,version,updated_at_utc FROM runtime_betting_controls WHERE id=1");return new BettingAvailability((Boolean)row.get("enabled"),(Boolean)row.get("maintenance_mode"),((Number)row.get("version")).longValue(),((java.sql.Timestamp)row.get("updated_at_utc")).toInstant());}
    @Transactional public BettingAvailability updateAvailability(boolean enabled,boolean maintenance,long expectedVersion,long actor){
        jdbc.query("SELECT id FROM trading_exposure_guard WHERE id=1 FOR UPDATE",(r,n)->r.getInt(1));
        int count=jdbc.update("UPDATE runtime_betting_controls SET enabled=?,maintenance_mode=?,version=version+1,updated_by_user_id=?,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=1 AND version=?",enabled,maintenance,actor,expectedVersion);
        if(count!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"Betting availability changed; reload before updating");
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?,'GLOBAL_BETTING_CONTROL','1','SUCCESS',JSON_OBJECT('enabled',?,'maintenanceMode',?,'version',?),UTC_TIMESTAMP(6))",actor,enabled?"GLOBAL_BETTING_ENABLED":"GLOBAL_BETTING_SUSPENDED",enabled,maintenance,expectedVersion+1);
        return availability();
    }
    public List<SportAvailability> sports(){return jdbc.query("SELECT s.id,s.sport_key,s.display_name,COALESCE(c.enabled,TRUE),c.reason,COALESCE(c.version,0) FROM sports s LEFT JOIN sport_betting_controls c ON c.sport_id=s.id ORDER BY s.display_name",(r,n)->new SportAvailability(r.getLong(1),r.getString(2),r.getString(3),r.getBoolean(4),r.getString(5),r.getLong(6)));}
    @Transactional public SportAvailability updateSport(long sportId,boolean enabled,String reason,long expectedVersion,long actor){
        jdbc.query("SELECT id FROM trading_exposure_guard WHERE id=1 FOR UPDATE",(r,n)->r.getInt(1));
        if(reason==null||reason.isBlank()||reason.length()>500)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A suspension reason is required");
        Integer exists=jdbc.query("SELECT id FROM sports WHERE id=? FOR UPDATE",(r,n)->r.getInt(1),sportId).stream().findFirst().orElse(null);
        if(exists==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Sport not found");
        SportAvailability old=jdbc.query("SELECT s.id,s.sport_key,s.display_name,COALESCE(c.enabled,TRUE),c.reason,COALESCE(c.version,0) FROM sports s LEFT JOIN sport_betting_controls c ON c.sport_id=s.id WHERE s.id=?",(r,n)->new SportAvailability(r.getLong(1),r.getString(2),r.getString(3),r.getBoolean(4),r.getString(5),r.getLong(6)),sportId).getFirst();if(old.version()!=expectedVersion)throw new ResponseStatusException(HttpStatus.CONFLICT,"Sport betting control changed; reload before updating");
        jdbc.update("INSERT INTO sport_betting_controls(sport_id,enabled,reason,version,updated_by_user_id,updated_at_utc) VALUES(?,?,?,1,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE enabled=VALUES(enabled),reason=VALUES(reason),version=version+1,updated_by_user_id=VALUES(updated_by_user_id),updated_at_utc=VALUES(updated_at_utc)",sportId,enabled,reason,actor);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?, 'SPORT_BETTING_CONTROL',?,'SUCCESS',JSON_OBJECT('sportKey',?,'enabled',?,'reason',?,'version',?),UTC_TIMESTAMP(6))",actor,enabled?"SPORT_BETTING_ENABLED":"SPORT_BETTING_SUSPENDED",Long.toString(sportId),old.sportKey(),enabled,reason,old.version()+1);
        return sports().stream().filter(s->s.sportId()==sportId).findFirst().orElseThrow();
    }
    private static void validate(String key,String value){if(value==null||value.length()>1000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Runtime setting value is invalid");if(key.endsWith("freshness-seconds")){try{int n=Integer.parseInt(value);if(n<10||n>86400)throw new NumberFormatException();}catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Feed freshness must be 10 to 86400 seconds");}}else if(!"true".equals(value)&&!"false".equals(value))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Boolean runtime values must be true or false");}
    public record SettingView(String key,String value,String type,long version,java.time.Instant updatedAtUtc){}
    public record BettingAvailability(boolean enabled,boolean maintenanceMode,long version,java.time.Instant updatedAtUtc){public boolean acceptingBets(){return enabled&&!maintenanceMode;}}
    public record SportAvailability(long sportId,String sportKey,String name,boolean enabled,String reason,long version){}
}
