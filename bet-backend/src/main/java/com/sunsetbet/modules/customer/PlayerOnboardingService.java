package com.sunsetbet.modules.customer;

import com.sunsetbet.modules.customer.PlayerOnboardingDtos.*;
import com.sunsetbet.platform.security.PiiProtection;
import com.sunsetbet.modules.fraud.FraudDetectionService;
import com.sunsetbet.modules.notifications.NotificationService;
import com.sunsetbet.modules.notifications.NotificationEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class PlayerOnboardingService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final PiiProtection pii;
    private final String displayZone;
    private final boolean realMoneyEnabled;
    private final String termsVersion;
    private final String privacyVersion;
    private FraudDetectionService fraud;
    private NotificationService notifications;

    public PlayerOnboardingService(JdbcTemplate jdbc, PasswordEncoder passwords, PiiProtection pii,
            @Value("${app.display-time-zone:Africa/Addis_Ababa}") String displayZone,
            @Value("${app.real-money-enabled:false}") boolean realMoneyEnabled,
            @Value("${app.customer.terms-version:v1}") String termsVersion,
            @Value("${app.customer.privacy-version:v1}") String privacyVersion) {
        this.jdbc=jdbc; this.passwords=passwords; this.pii=pii; this.displayZone=displayZone; this.realMoneyEnabled=realMoneyEnabled; this.termsVersion=termsVersion; this.privacyVersion=privacyVersion;
    }
    @Autowired(required=false) public void setFraudDetectionService(FraudDetectionService fraud){this.fraud=fraud;}
    @Autowired(required=false) public void setNotificationService(NotificationService service){this.notifications=service;}

    @Transactional
    public RegistrationResponse register(RegistrationRequest request) {
        return register(request,null);
    }

    @Transactional
    public RegistrationResponse register(RegistrationRequest request,String remoteAddress) {
        String country = request.countryCode() == null ? "ET" : request.countryCode();
        Map<String,Object> policy = policy(country);
        pii.requireConfigured();
        if (!termsVersion.equals(request.termsVersion()) || !privacyVersion.equals(request.privacyVersion())) throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"The current terms and privacy versions must be accepted");
        if (policy.isEmpty() || !Boolean.TRUE.equals(policy.get("enabled"))) throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"Player registration is not enabled for this jurisdiction");
        if (request.dateOfBirth().isAfter(LocalDate.now(java.time.ZoneId.of(displayZone)))) throw new ResponseStatusException(BAD_REQUEST,"Date of birth must be in the past");
        if (request.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72 || request.password().chars().anyMatch(Character::isISOControl)) throw new ResponseStatusException(BAD_REQUEST,"Password does not meet the password policy");
        if (Period.between(request.dateOfBirth(), LocalDate.now(java.time.ZoneId.of(displayZone))).getYears() < ((Number)policy.get("minimum_age")).intValue()) throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"Player does not meet the minimum age for this jurisdiction");
        String email = normalize(request.email());
        String phone = request.phoneNumber().trim();
        String emailHash = pii.lookup(email);
        String phoneHash = pii.lookup(phone);
        Integer duplicate = jdbc.queryForObject("SELECT COUNT(*) FROM customer_profiles p JOIN users u ON u.id=p.user_id WHERE (? IS NOT NULL AND p.email_lookup_hash=?) OR p.phone_lookup_hash=? OR (? IS NOT NULL AND LOWER(u.email)=?) OR u.phone_e164=?", Integer.class, emailHash, emailHash, phoneHash, email, email, phone);
        if (duplicate != null && duplicate > 0) throw new ResponseStatusException(CONFLICT,"A player account with these contact details already exists");
        String identityMatchHash=pii.lookup(request.firstName().trim().toLowerCase(java.util.Locale.ROOT)+"|"+request.lastName().trim().toLowerCase(java.util.Locale.ROOT)+"|"+request.dateOfBirth());
        String legacyIdentityHash=pii.lookup(request.firstName().trim()+"|"+request.lastName().trim()+"|"+request.dateOfBirth());
        Integer excludedIdentity=jdbc.queryForObject("SELECT COUNT(*) FROM customer_profiles p WHERE p.identity_match_hash IN (?,?) AND (p.player_status='SELF_EXCLUDED' OR EXISTS(SELECT 1 FROM self_exclusions x WHERE x.user_id=p.user_id AND x.status='ACTIVE'))",Integer.class,identityMatchHash,legacyIdentityHash);
        if(excludedIdentity!=null&&excludedIdentity>0)throw new ResponseStatusException(CONFLICT,"Unable to create an account with the submitted identity details");
        String username = "player-" + UUID.randomUUID();
        jdbc.update("INSERT INTO users(username,password_hash,status,created_at_utc,updated_at_utc) VALUES(?,?,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", username, passwords.encode(request.password()));
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        String registrationIpHash=pii.lookup(remoteAddress);
        jdbc.update("INSERT INTO customer_profiles(user_id,country_code,preferred_language,time_zone,currency_code,birth_date,first_name_ciphertext,last_name_ciphertext,birth_date_ciphertext,address_ciphertext,email_ciphertext,phone_ciphertext,email_lookup_hash,phone_lookup_hash,identity_match_hash,registration_ip_hash,player_status,created_at_utc,updated_at_utc) VALUES(?,?,?,?,?,NULL,?,?,?,?,?,?,?,?,?,?,'PENDING_VERIFICATION',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",
                id,country,request.preferredLanguage(),policy.get("time_zone"),policy.get("currency_code"),pii.encrypt(request.firstName().trim()),pii.encrypt(request.lastName().trim()),pii.encrypt(request.dateOfBirth().toString()),pii.encrypt(request.address().trim()),pii.encrypt(email),pii.encrypt(phone),emailHash,phoneHash,identityMatchHash,registrationIpHash);
        jdbc.update("INSERT INTO user_roles(user_id,role_id,granted_at_utc) SELECT ?,id,UTC_TIMESTAMP(6) FROM roles WHERE role_key='PLAYER'",id);
        jdbc.update("INSERT INTO customer_consents(user_id,consent_type,policy_version,decision,decided_at_utc) VALUES(?, 'TERMS',?,'GRANTED',UTC_TIMESTAMP(6)),(?, 'PRIVACY',?,'GRANTED',UTC_TIMESTAMP(6))",id,request.termsVersion(),id,request.privacyVersion());
        jdbc.update("INSERT INTO identity_verification_cases(user_id,workflow_key,status,created_at_utc,updated_at_utc) VALUES(?,?, 'PENDING',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",id,policy.get("identity_workflow"));
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,'PLAYER_REGISTRATION','PLAYER',?,'SUCCESS',JSON_OBJECT('countryCode',?,'policyVersion',?),UTC_TIMESTAMP(6))",id,Long.toString(id),country,policy.get("policy_version"));
        assess(id);
        return new RegistrationResponse(id,"PENDING_VERIFICATION","PENDING","Registration received. Identity verification is required before betting.");
    }

    @Transactional
    public EligibilityResponse assess(long userId) {
        Map<String,Object> profile = jdbc.queryForMap("SELECT p.country_code,p.player_status,p.birth_date_ciphertext,p.phone_verified_at_utc,p.phone_lookup_hash,p.user_id FROM customer_profiles p WHERE p.user_id=?",userId);
        Map<String,Object> policy = policy((String)profile.get("country_code"));
        if (policy.isEmpty()) throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"No eligibility policy configured for jurisdiction");
        Map<String,Object> verification = jdbc.queryForMap("SELECT status FROM identity_verification_cases WHERE user_id=?",userId);
        ArrayList<String> reasons = new ArrayList<>();
        String status=(String)profile.get("player_status"), identity=(String)verification.get("status");
        if (!"ACTIVE".equals(status)) reasons.add("PLAYER_STATUS_"+status);
        if (!"VERIFIED".equals(identity)) reasons.add("IDENTITY_"+identity);
        boolean ageEligible=false;
        byte[] dobCipher=(byte[])profile.get("birth_date_ciphertext");
        if (dobCipher == null) reasons.add("DATE_OF_BIRTH_UNAVAILABLE");
        else {
            LocalDate dob=LocalDate.parse(pii.decrypt(dobCipher));
            ageEligible=Period.between(dob,LocalDate.now(java.time.ZoneId.of(displayZone))).getYears() >= ((Number)policy.get("minimum_age")).intValue();
            if(!ageEligible) reasons.add("UNDERAGE");
        }
        if (Boolean.TRUE.equals(policy.get("require_phone_verification")) && profile.get("phone_verified_at_utc")==null) reasons.add("PHONE_NOT_VERIFIED");
        if (!Boolean.TRUE.equals(policy.get("enabled"))) reasons.add("JURISDICTION_DISABLED");
        Integer excluded=jdbc.queryForObject("SELECT COUNT(*) FROM self_exclusions WHERE user_id=? AND status='ACTIVE' AND starts_at_utc<=UTC_TIMESTAMP(6) AND (ends_at_utc IS NULL OR ends_at_utc>UTC_TIMESTAMP(6))",Integer.class,userId);
        if (excluded != null && excluded>0) reasons.add("SELF_EXCLUDED");
        boolean eligible=ageEligible && reasons.isEmpty();
        boolean realMoney=eligible && realMoneyEnabled && Boolean.TRUE.equals(policy.get("real_money_approved"));
        jdbc.update("INSERT INTO customer_eligibility_assessments(user_id,policy_version,eligible,real_money_eligible,reason_codes,assessed_at_utc) VALUES(?,?,?,?,CAST(? AS JSON),UTC_TIMESTAMP(6))",userId,policy.get("policy_version"),eligible,realMoney,"[\""+String.join("\",\"",reasons)+"\"]");
        return new EligibilityResponse(eligible,realMoney,status,identity,List.copyOf(reasons), (String)policy.get("policy_version"),Instant.now());
    }

    /** Betting and wallet reservation APIs must call this server-side before accepting an action. */
    public void assertEligibleToBet(long userId) {
        EligibilityResponse result=assess(userId);
        if(!result.eligibleToBet()) {if(fraud!=null)fraud.recordSignal("RESTRICTION_BYPASS_ATTEMPT",userId,java.util.UUID.randomUUID().toString(),Map.of("reasonCodes",String.join(",",result.reasons())));throw new ResponseStatusException(FORBIDDEN,"Player is not eligible to bet");}
    }

    @Transactional(readOnly=true)
    public List<VerificationCase> queue() {
        return jdbc.query("SELECT c.id case_id,c.user_id,p.country_code,p.preferred_language,p.player_status,c.status identity_status,c.created_at_utc,p.birth_date_ciphertext,p.first_name_ciphertext,p.last_name_ciphertext,p.phone_ciphertext,p.email_ciphertext,j.minimum_age FROM identity_verification_cases c JOIN customer_profiles p ON p.user_id=c.user_id JOIN jurisdiction_eligibility_policies j ON j.country_code=p.country_code WHERE c.status IN ('PENDING','IN_REVIEW') ORDER BY c.created_at_utc LIMIT 200",(rs,n)->{
            byte[] dob=rs.getBytes("birth_date_ciphertext");
            boolean ageEligible=dob!=null && Period.between(LocalDate.parse(pii.decrypt(dob)),LocalDate.now(java.time.ZoneId.of(displayZone))).getYears() >= rs.getInt("minimum_age");
            return new VerificationCase(rs.getLong("case_id"),rs.getLong("user_id"),pii.decrypt(rs.getBytes("first_name_ciphertext")),pii.decrypt(rs.getBytes("last_name_ciphertext")),mask(pii.decrypt(rs.getBytes("phone_ciphertext"))),mask(pii.decrypt(rs.getBytes("email_ciphertext"))),rs.getString("country_code"),rs.getString("preferred_language"),rs.getString("player_status"),rs.getString("identity_status"),ageEligible,rs.getTimestamp("created_at_utc").toInstant());
        });
    }

    @Transactional
    public void decide(long caseId,long reviewerId,VerificationDecisionRequest request) {
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT c.user_id,c.status,p.player_status FROM identity_verification_cases c JOIN customer_profiles p ON p.user_id=c.user_id WHERE c.id=? FOR UPDATE",caseId);
        if(rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"Verification case not found");
        Map<String,Object> row=rows.getFirst();
        if(!List.of("PENDING","IN_REVIEW").contains(row.get("status"))) throw new ResponseStatusException(CONFLICT,"Verification case is already decided");
        if("CLOSED".equals(row.get("player_status"))) throw new ResponseStatusException(CONFLICT,"Closed player records cannot be activated");
        long userId=((Number)row.get("user_id")).longValue();
        jdbc.update("INSERT INTO identity_verification_decisions(case_id,reviewer_user_id,decision,reason_code,safe_note,decided_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",caseId,reviewerId,request.decision(),request.reasonCode(),sanitizeNote(request.note()));
        jdbc.update("UPDATE identity_verification_cases SET status=?,updated_at_utc=UTC_TIMESTAMP(6),version=version+1 WHERE id=?",request.decision(),caseId);
        if("REJECTED".equals(request.decision())) jdbc.update("UPDATE customer_profiles SET player_status='BLOCKED',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND player_status='PENDING_VERIFICATION'",userId);
        else {
            Map<String,Object> gate=jdbc.queryForMap("SELECT p.country_code,p.phone_verified_at_utc,p.birth_date_ciphertext,j.minimum_age,j.require_phone_verification,j.enabled FROM customer_profiles p JOIN jurisdiction_eligibility_policies j ON j.country_code=p.country_code WHERE p.user_id=?",userId);
            LocalDate dob=LocalDate.parse(pii.decrypt((byte[])gate.get("birth_date_ciphertext")));
            boolean adult=Period.between(dob,LocalDate.now(java.time.ZoneId.of(displayZone))).getYears() >= ((Number)gate.get("minimum_age")).intValue();
            boolean phoneOk=!Boolean.TRUE.equals(gate.get("require_phone_verification")) || gate.get("phone_verified_at_utc")!=null;
            if(adult && phoneOk && Boolean.TRUE.equals(gate.get("enabled"))) jdbc.update("UPDATE customer_profiles SET player_status='ACTIVE',version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND player_status='PENDING_VERIFICATION'",userId);
        }
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,occurred_at_utc) VALUES(?,?,'IDENTITY_VERIFICATION_CASE',?,'SUCCESS',UTC_TIMESTAMP(6))",reviewerId,"IDENTITY_"+request.decision(),Long.toString(caseId));
        if(notifications!=null)notifications.essential(userId,NotificationEvent.IDENTITY_VERIFICATION_DECISION,"IDENTITY_VERIFICATION",Long.toString(caseId),"IDENTITY_DECISION:"+caseId+":"+request.decision());
    }

    @Transactional
    public void changeStatus(long playerId,String next,long actorId) {
        if(!List.of("SUSPENDED","BLOCKED","SELF_EXCLUDED","CLOSED").contains(next)) throw new ResponseStatusException(BAD_REQUEST,"Status transition is not allowed");
        int changed=jdbc.update("UPDATE customer_profiles SET player_status=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE user_id=? AND player_status NOT IN ('CLOSED','SELF_EXCLUDED')",next,playerId);
        if(changed==0) throw new ResponseStatusException(CONFLICT,"Player status cannot be changed from its current state");
        if("SELF_EXCLUDED".equals(next)) jdbc.update("INSERT INTO self_exclusions(user_id,status,starts_at_utc,ends_at_utc,requested_at_utc) VALUES(?,'ACTIVE',UTC_TIMESTAMP(6),NULL,UTC_TIMESTAMP(6))",playerId);
        jdbc.update("UPDATE notification_outbox SET status='CANCELLED',version=version+1 WHERE user_id=? AND status='PENDING' AND category='MARKETING'",playerId);
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,occurred_at_utc) VALUES(?,?,'PLAYER',?,'SUCCESS',UTC_TIMESTAMP(6))",actorId,"PLAYER_STATUS_"+next,Long.toString(playerId));
        jdbc.update("INSERT INTO security_audit_events(user_id,action_key,outcome,occurred_at_utc) VALUES(?,?,'SUCCESS',UTC_TIMESTAMP(6))",actorId,"PLAYER_STATUS_"+next);
        if(notifications!=null)notifications.essential(playerId,NotificationEvent.ACCOUNT_RESTRICTION,"PLAYER",Long.toString(playerId),"ACCOUNT_RESTRICTION:"+playerId+":"+next+":"+Instant.now().getEpochSecond());
    }

    private Map<String,Object> policy(String country) {
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT * FROM jurisdiction_eligibility_policies WHERE country_code=?",country);
        return rows.isEmpty()?Map.of():rows.getFirst();
    }
    private static String normalize(String value) { return value==null||value.isBlank()?null:value.trim().toLowerCase(); }
    private static String sanitizeNote(String note) { if(note==null)return null; return note.replaceAll("[\\r\\n\\t]"," ").trim(); }
    private static String mask(String value) { if(value==null)return null; int keep=Math.min(4,value.length()); return "*".repeat(Math.max(0,value.length()-keep))+value.substring(value.length()-keep); }
}
