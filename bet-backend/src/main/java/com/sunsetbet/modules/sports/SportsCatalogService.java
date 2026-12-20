package com.sunsetbet.modules.sports;

import static org.springframework.http.HttpStatus.*;
import com.sunsetbet.modules.sports.EventLifecycle.Status;
import com.sunsetbet.modules.sports.SportsCatalogDtos.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SportsCatalogService {
    private static final Pattern PROVIDER=Pattern.compile("[A-Za-z0-9._-]{1,80}");
    private final JdbcTemplate jdbc;
    public SportsCatalogService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @Transactional(readOnly=true)
    public List<CountryView> countries(String q) {
        String term=like(q);
        return jdbc.query("SELECT country_code,name,active,version FROM countries WHERE (? IS NULL OR LOWER(name) LIKE LOWER(?) OR LOWER(country_code) LIKE LOWER(?)) ORDER BY name LIMIT 250",(rs,n)->new CountryView(rs.getString("country_code"),rs.getString("name"),rs.getBoolean("active"),rs.getLong("version")),term,term,term);
    }
    @Transactional
    public CountryView createCountry(CountryRequest r,long actorId) {
        jdbc.update("INSERT INTO countries(country_code,name,active,created_at_utc) VALUES(?,?,?,UTC_TIMESTAMP(6))",r.countryCode(),r.name().trim(),r.active());
        audit(actorId,"COUNTRY_CREATED","COUNTRY",r.countryCode(),"{}" );
        return new CountryView(r.countryCode(),r.name().trim(),r.active(),0);
    }
    @Transactional public CountryView updateCountry(String code,CountryUpdateRequest r,long actorId) {
        updateVersioned("UPDATE countries SET name=?,active=?,version=version+1 WHERE country_code=? AND version=?",r.name().trim(),r.active(),code,r.expectedVersion());
        audit(actorId,"COUNTRY_UPDATED","COUNTRY",code,"{}"); return countries(null).stream().filter(x->x.countryCode().equals(code)).findFirst().orElseThrow();
    }

    @Transactional(readOnly=true)
    public List<SportView> sports(String q) {
        String term=like(q);
        return jdbc.query("SELECT id,sport_key,display_name,active,version FROM sports WHERE (? IS NULL OR LOWER(display_name) LIKE LOWER(?) OR LOWER(sport_key) LIKE LOWER(?)) ORDER BY display_name LIMIT 250",(rs,n)->new SportView(rs.getLong("id"),rs.getString("sport_key"),rs.getString("display_name"),rs.getBoolean("active"),rs.getLong("version")),term,term,term);
    }
    @Transactional
    public SportView createSport(SportRequest r,long actorId) {
        jdbc.update("INSERT INTO sports(sport_key,display_name,active) VALUES(?,?,?)",r.sportKey(),r.displayName().trim(),r.active());
        long id=lastId(); audit(actorId,"SPORT_CREATED","SPORT",Long.toString(id),"{}"); return jdbc.queryForObject("SELECT id,sport_key,display_name,active,version FROM sports WHERE id=?",(rs,n)->new SportView(rs.getLong("id"),rs.getString("sport_key"),rs.getString("display_name"),rs.getBoolean("active"),rs.getLong("version")),id);
    }
    @Transactional public SportView updateSport(long id,SportUpdateRequest r,long actorId) {
        updateVersioned("UPDATE sports SET display_name=?,active=?,version=version+1 WHERE id=? AND version=?",r.displayName().trim(),r.active(),id,r.expectedVersion());
        audit(actorId,"SPORT_UPDATED","SPORT",Long.toString(id),"{}"); return jdbc.queryForObject("SELECT id,sport_key,display_name,active,version FROM sports WHERE id=?",(rs,n)->new SportView(rs.getLong("id"),rs.getString("sport_key"),rs.getString("display_name"),rs.getBoolean("active"),rs.getLong("version")),id);
    }

    @Transactional(readOnly=true)
    public List<LeagueView> leagues(Long sportId,String country,String q) {
        String term=like(q);
        return jdbc.query("SELECT l.id,l.sport_id,s.sport_key,l.country_code,l.league_key,l.name,l.active,l.version FROM leagues l JOIN sports s ON s.id=l.sport_id WHERE (? IS NULL OR l.sport_id=?) AND (? IS NULL OR l.country_code=?) AND (? IS NULL OR LOWER(l.name) LIKE LOWER(?) OR LOWER(l.league_key) LIKE LOWER(?)) ORDER BY l.name LIMIT 250",(rs,n)->new LeagueView(rs.getLong("id"),rs.getLong("sport_id"),rs.getString("sport_key"),rs.getString("country_code"),rs.getString("league_key"),rs.getString("name"),rs.getBoolean("active"),rs.getLong("version")),sportId,sportId,country,country,term,term,term);
    }
    @Transactional
    public LeagueView createLeague(LeagueRequest r,long actorId) {
        requireExists("SELECT COUNT(*) FROM sports WHERE id=? AND active=TRUE","Active sport not found",r.sportId());
        requireExists("SELECT COUNT(*) FROM countries WHERE country_code=? AND active=TRUE","Active country not found",r.countryCode());
        jdbc.update("INSERT INTO leagues(sport_id,country_code,league_key,name,active,created_at_utc,updated_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",r.sportId(),r.countryCode(),r.leagueKey(),r.name().trim(),r.active());
        long id=lastId(); audit(actorId,"LEAGUE_CREATED","LEAGUE",Long.toString(id),"{}"); return leagues(null,null,null).stream().filter(x->x.id()==id).findFirst().orElseThrow();
    }
    @Transactional public LeagueView updateLeague(long id,LeagueUpdateRequest r,long actorId) {
        updateVersioned("UPDATE leagues SET name=?,active=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",r.name().trim(),r.active(),id,r.expectedVersion());
        audit(actorId,"LEAGUE_UPDATED","LEAGUE",Long.toString(id),"{}"); return jdbc.queryForObject("SELECT l.id,l.sport_id,s.sport_key,l.country_code,l.league_key,l.name,l.active,l.version FROM leagues l JOIN sports s ON s.id=l.sport_id WHERE l.id=?",(rs,n)->new LeagueView(rs.getLong("id"),rs.getLong("sport_id"),rs.getString("sport_key"),rs.getString("country_code"),rs.getString("league_key"),rs.getString("name"),rs.getBoolean("active"),rs.getLong("version")),id);
    }

    @Transactional(readOnly=true)
    public List<SeasonView> seasons(Long leagueId,String status) {
        return jdbc.query("SELECT se.id,se.league_id,l.league_key,se.season_key,se.name,se.starts_on,se.ends_on,se.status,se.version FROM seasons se JOIN leagues l ON l.id=se.league_id WHERE (? IS NULL OR se.league_id=?) AND (? IS NULL OR se.status=?) ORDER BY se.starts_on DESC LIMIT 250",(rs,n)->new SeasonView(rs.getLong("id"),rs.getLong("league_id"),rs.getString("league_key"),rs.getString("season_key"),rs.getString("name"),rs.getDate("starts_on").toLocalDate(),rs.getDate("ends_on").toLocalDate(),rs.getString("status"),rs.getLong("version")),leagueId,leagueId,status,status);
    }
    @Transactional
    public SeasonView createSeason(SeasonRequest r,long actorId) {
        if(r.endsOn().isBefore(r.startsOn())) throw new ResponseStatusException(BAD_REQUEST,"Season end date must not precede its start date");
        requireExists("SELECT COUNT(*) FROM leagues WHERE id=? AND active=TRUE","Active league not found",r.leagueId());
        jdbc.update("INSERT INTO seasons(league_id,season_key,name,starts_on,ends_on,status,created_at_utc,updated_at_utc) VALUES(?,?,?,?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",r.leagueId(),r.seasonKey(),r.name().trim(),r.startsOn(),r.endsOn(),r.status());
        long id=lastId(); audit(actorId,"SEASON_CREATED","SEASON",Long.toString(id),"{}"); return seasons(r.leagueId(),null).stream().filter(x->x.id()==id).findFirst().orElseThrow();
    }
    @Transactional public SeasonView updateSeason(long id,SeasonUpdateRequest r,long actorId) {
        if(r.endsOn().isBefore(r.startsOn())) throw new ResponseStatusException(BAD_REQUEST,"Season end date must not precede its start date");
        updateVersioned("UPDATE seasons SET name=?,starts_on=?,ends_on=?,status=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",r.name().trim(),r.startsOn(),r.endsOn(),r.status(),id,r.expectedVersion());
        audit(actorId,"SEASON_UPDATED","SEASON",Long.toString(id),"{}"); return jdbc.queryForObject("SELECT se.id,se.league_id,l.league_key,se.season_key,se.name,se.starts_on,se.ends_on,se.status,se.version FROM seasons se JOIN leagues l ON l.id=se.league_id WHERE se.id=?",(rs,n)->new SeasonView(rs.getLong("id"),rs.getLong("league_id"),rs.getString("league_key"),rs.getString("season_key"),rs.getString("name"),rs.getDate("starts_on").toLocalDate(),rs.getDate("ends_on").toLocalDate(),rs.getString("status"),rs.getLong("version")),id);
    }

    @Transactional(readOnly=true)
    public PageResponse<CompetitionView> competitions(Long sportId,Long leagueId,Long seasonId,String status,String q,int page,int size) {
        Page pageSpec=page(page,size); String term=like(q);
        String where="WHERE (? IS NULL OR c.sport_id=?) AND (? IS NULL OR c.league_id=?) AND (? IS NULL OR c.season_id=?) AND (? IS NULL OR c.status=?) AND (? IS NULL OR LOWER(c.name) LIKE LOWER(?) OR LOWER(c.competition_key) LIKE LOWER(?))";
        Object[] args={sportId,sportId,leagueId,leagueId,seasonId,seasonId,status,status,term,term,term};
        long total=jdbc.queryForObject("SELECT COUNT(*) FROM competitions c "+where,Long.class,args);
        List<CompetitionView> content=jdbc.query("SELECT c.id,c.sport_id,s.sport_key,c.competition_key,c.name,c.country_code,c.league_id,c.season_id,c.status,c.version FROM competitions c JOIN sports s ON s.id=c.sport_id "+where+" ORDER BY c.name LIMIT ? OFFSET ?",(rs,n)->new CompetitionView(rs.getLong("id"),rs.getLong("sport_id"),rs.getString("sport_key"),rs.getString("competition_key"),rs.getString("name"),rs.getString("country_code"),nullableLong(rs,"league_id"),nullableLong(rs,"season_id"),rs.getString("status"),rs.getLong("version")),append(args,pageSpec.size,pageSpec.offset));
        return response(content,pageSpec,total);
    }
    @Transactional
    public CompetitionView createCompetition(CompetitionRequest r,long actorId) {
        requireExists("SELECT COUNT(*) FROM sports WHERE id=?","Sport not found",r.sportId());
        if(r.countryCode()!=null) requireExists("SELECT COUNT(*) FROM countries WHERE country_code=?","Country not found",r.countryCode());
        if((r.leagueId()==null)!=(r.seasonId()==null)) throw new ResponseStatusException(BAD_REQUEST,"League and season must be supplied together");
        if(r.leagueId()!=null) {
            Map<String,Object> league=jdbc.queryForMap("SELECT sport_id,country_code FROM leagues WHERE id=?",r.leagueId());
            if(!r.sportId().equals(((Number)league.get("sport_id")).longValue())) throw new ResponseStatusException(BAD_REQUEST,"League belongs to another sport");
            if(r.countryCode()!=null && !r.countryCode().equals(league.get("country_code"))) throw new ResponseStatusException(BAD_REQUEST,"Competition country must match its league country");
            requireExists("SELECT COUNT(*) FROM seasons WHERE id=? AND league_id=?","Season must belong to the selected league",r.seasonId(),r.leagueId());
        }
        jdbc.update("INSERT INTO competitions(sport_id,competition_key,name,country_code,status,league_id,season_id) VALUES(?,?,?,?,?,?,?)",r.sportId(),r.competitionKey(),r.name().trim(),r.countryCode(),r.status(),r.leagueId(),r.seasonId());
        long id=lastId(); addIdentifier("competition_external_identifiers","competition_id",id,r.providerKey(),r.externalId()); audit(actorId,"COMPETITION_CREATED","COMPETITION",Long.toString(id),"{}");
        return jdbc.queryForObject("SELECT c.id,c.sport_id,s.sport_key,c.competition_key,c.name,c.country_code,c.league_id,c.season_id,c.status,c.version FROM competitions c JOIN sports s ON s.id=c.sport_id WHERE c.id=?",(rs,n)->new CompetitionView(rs.getLong("id"),rs.getLong("sport_id"),rs.getString("sport_key"),rs.getString("competition_key"),rs.getString("name"),rs.getString("country_code"),nullableLong(rs,"league_id"),nullableLong(rs,"season_id"),rs.getString("status"),rs.getLong("version")),id);
    }
    @Transactional public CompetitionView updateCompetition(long id,CompetitionUpdateRequest r,long actorId) {
        updateVersioned("UPDATE competitions SET name=?,status=?,version=version+1 WHERE id=? AND version=?",r.name().trim(),r.status(),id,r.expectedVersion());
        audit(actorId,"COMPETITION_UPDATED","COMPETITION",Long.toString(id),"{}");
        return jdbc.queryForObject("SELECT c.id,c.sport_id,s.sport_key,c.competition_key,c.name,c.country_code,c.league_id,c.season_id,c.status,c.version FROM competitions c JOIN sports s ON s.id=c.sport_id WHERE c.id=?",(rs,n)->new CompetitionView(rs.getLong("id"),rs.getLong("sport_id"),rs.getString("sport_key"),rs.getString("competition_key"),rs.getString("name"),rs.getString("country_code"),nullableLong(rs,"league_id"),nullableLong(rs,"season_id"),rs.getString("status"),rs.getLong("version")),id);
    }

    @Transactional(readOnly=true)
    public List<ParticipantView> participants(Long sportId,String q) {
        String term=like(q);
        return jdbc.query("SELECT p.id,p.sport_id,s.sport_key,p.participant_key,p.name,p.active,p.version FROM participants p JOIN sports s ON s.id=p.sport_id WHERE (? IS NULL OR p.sport_id=?) AND (? IS NULL OR LOWER(p.name) LIKE LOWER(?) OR LOWER(p.participant_key) LIKE LOWER(?)) ORDER BY p.name LIMIT 250",(rs,n)->new ParticipantView(rs.getLong("id"),rs.getLong("sport_id"),rs.getString("sport_key"),rs.getString("participant_key"),rs.getString("name"),rs.getBoolean("active"),rs.getLong("version")),sportId,sportId,term,term,term);
    }
    @Transactional
    public ParticipantView createParticipant(ParticipantRequest r,long actorId) {
        requireExists("SELECT COUNT(*) FROM sports WHERE id=?","Sport not found",r.sportId());
        jdbc.update("INSERT INTO participants(sport_id,participant_key,name,active) VALUES(?,?,?,?)",r.sportId(),r.participantKey(),r.name().trim(),r.active());
        long id=lastId(); addIdentifier("participant_external_identifiers","participant_id",id,r.providerKey(),r.externalId()); audit(actorId,"PARTICIPANT_CREATED","PARTICIPANT",Long.toString(id),"{}");
        return participants(r.sportId(),null).stream().filter(x->x.id()==id).findFirst().orElseThrow();
    }
    @Transactional public ParticipantView updateParticipant(long id,ParticipantUpdateRequest r,long actorId) {
        updateVersioned("UPDATE participants SET name=?,active=?,version=version+1 WHERE id=? AND version=?",r.name().trim(),r.active(),id,r.expectedVersion());
        audit(actorId,"PARTICIPANT_UPDATED","PARTICIPANT",Long.toString(id),"{}"); return participants(null,null).stream().filter(x->x.id()==id).findFirst().orElseThrow();
    }

    @Transactional(readOnly=true)
    public List<TeamView> teams(Long sportId,String country,String q) {
        String term=like(q);
        return jdbc.query("SELECT p.id,p.sport_id,s.sport_key,p.participant_key,p.name,t.country_code,t.short_name,t.founded_year,p.active,t.version FROM teams t JOIN participants p ON p.id=t.participant_id JOIN sports s ON s.id=p.sport_id WHERE (? IS NULL OR p.sport_id=?) AND (? IS NULL OR t.country_code=?) AND (? IS NULL OR LOWER(p.name) LIKE LOWER(?) OR LOWER(p.participant_key) LIKE LOWER(?)) ORDER BY p.name LIMIT 250",(rs,n)->new TeamView(rs.getLong("id"),rs.getLong("sport_id"),rs.getString("sport_key"),rs.getString("participant_key"),rs.getString("name"),rs.getString("country_code"),rs.getString("short_name"),rs.getObject("founded_year")==null?null:((Number)rs.getObject("founded_year")).intValue(),rs.getBoolean("active"),rs.getLong("version")),sportId,sportId,country,country,term,term,term);
    }
    @Transactional
    public TeamView createTeam(TeamRequest r,long actorId) {
        requireExists("SELECT COUNT(*) FROM participants WHERE id=?","Participant not found",r.participantId());
        requireExists("SELECT COUNT(*) FROM countries WHERE country_code=?","Country not found",r.countryCode());
        jdbc.update("INSERT INTO teams(participant_id,country_code,short_name,founded_year,created_at_utc) VALUES(?,?,?,?,UTC_TIMESTAMP(6))",r.participantId(),r.countryCode(),r.shortName(),r.foundedYear());
        audit(actorId,"TEAM_CREATED","TEAM",Long.toString(r.participantId()),"{}"); return teams(null,null,null).stream().filter(x->x.participantId()==r.participantId()).findFirst().orElseThrow();
    }
    @Transactional public TeamView updateTeam(long participantId,TeamUpdateRequest r,long actorId) {
        requireExists("SELECT COUNT(*) FROM countries WHERE country_code=? AND active=TRUE","Active country not found",r.countryCode());
        if(r.foundedYear()!=null && (r.foundedYear()<1800 || r.foundedYear()>2200)) throw new ResponseStatusException(BAD_REQUEST,"Founded year is outside the supported range");
        updateVersioned("UPDATE teams SET country_code=?,short_name=?,founded_year=?,version=version+1 WHERE participant_id=? AND version=?",r.countryCode(),r.shortName(),r.foundedYear(),participantId,r.expectedVersion());
        audit(actorId,"TEAM_UPDATED","TEAM",Long.toString(participantId),"{}"); return teams(null,null,null).stream().filter(x->x.participantId()==participantId).findFirst().orElseThrow();
    }

    @Transactional
    public EventView createEvent(EventRequest r,long actorId) {
        Map<String,Object> comp=jdbc.queryForMap("SELECT c.sport_id,s.sport_key,c.status FROM competitions c JOIN sports s ON s.id=c.sport_id WHERE c.id=?",r.competitionId());
        if(!"ACTIVE".equals(comp.get("status"))) throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"Competition is not active");
        if(r.homeParticipantId().equals(r.awayParticipantId())) throw new ResponseStatusException(BAD_REQUEST,"Home and away participants must differ");
        requireExists("SELECT COUNT(*) FROM participants WHERE id=? AND sport_id=? AND active=TRUE","Home participant is inactive or belongs to another sport",r.homeParticipantId(),comp.get("sport_id"));
        requireExists("SELECT COUNT(*) FROM participants WHERE id=? AND sport_id=? AND active=TRUE","Away participant is inactive or belongs to another sport",r.awayParticipantId(),comp.get("sport_id"));
        if("football".equals(comp.get("sport_key"))) {
            requireExists("SELECT COUNT(*) FROM teams WHERE participant_id=?","Football home participant must be registered as a team",r.homeParticipantId());
            requireExists("SELECT COUNT(*) FROM teams WHERE participant_id=?","Football away participant must be registered as a team",r.awayParticipantId());
        }
        Instant now=Instant.now();
        jdbc.update("INSERT INTO sports_events(competition_id,home_participant_id,away_participant_id,event_key,scheduled_at_utc,status,created_at_utc,updated_at_utc) VALUES(?,?,?,?,?,'SCHEDULED',?,?)",r.competitionId(),r.homeParticipantId(),r.awayParticipantId(),r.eventKey(),Timestamp.from(r.scheduledAtUtc()),Timestamp.from(now),Timestamp.from(now));
        long id=lastId(); addIdentifier("event_external_identifiers","event_id",id,r.providerKey(),r.externalId()); audit(actorId,"SPORTS_EVENT_CREATED","SPORTS_EVENT",Long.toString(id),"{}");
        return event(id);
    }

    @Transactional(readOnly=true)
    public PageResponse<EventView> events(Long sportId,Long competitionId,String status,Instant from,Instant to,String q,int page,int size) {
        if(from!=null && to!=null && to.isBefore(from)) throw new ResponseStatusException(BAD_REQUEST,"Event time range is invalid");
        Page spec=page(page,size); String term=like(q);
        String where="WHERE (? IS NULL OR c.sport_id=?) AND (? IS NULL OR e.competition_id=?) AND (? IS NULL OR e.status=?) AND (? IS NULL OR e.scheduled_at_utc>=?) AND (? IS NULL OR e.scheduled_at_utc<=?) AND (? IS NULL OR LOWER(e.event_key) LIKE LOWER(?) OR LOWER(c.name) LIKE LOWER(?) OR LOWER(home.name) LIKE LOWER(?) OR LOWER(away.name) LIKE LOWER(?))";
        Timestamp fromTimestamp=from==null?null:Timestamp.from(from), toTimestamp=to==null?null:Timestamp.from(to);
        Object[] args={sportId,sportId,competitionId,competitionId,status,status,fromTimestamp,fromTimestamp,toTimestamp,toTimestamp,term,term,term,term,term};
        String joins=" FROM sports_events e JOIN competitions c ON c.id=e.competition_id JOIN sports s ON s.id=c.sport_id JOIN participants home ON home.id=e.home_participant_id JOIN participants away ON away.id=e.away_participant_id LEFT JOIN sports_event_results res ON res.event_id=e.id ";
        long total=jdbc.queryForObject("SELECT COUNT(*)"+joins+where,Long.class,args);
        List<EventView> content=jdbc.query("SELECT e.id,e.competition_id,c.name competition_name,s.sport_key,e.event_key,e.home_participant_id,home.name home_name,e.away_participant_id,away.name away_name,e.scheduled_at_utc,e.status,res.home_score,res.away_score,e.version"+joins+where+" ORDER BY e.scheduled_at_utc DESC,e.id DESC LIMIT ? OFFSET ?",(rs,n)->toEvent(rs),append(args,spec.size,spec.offset));
        return response(content,spec,total);
    }

    @Transactional
    public EventView reschedule(long eventId,long actorId,ScheduleChangeRequest r) {
        Map<String,Object> row=lockEvent(eventId); String status=(String)row.get("status");
        if(!"SCHEDULED".equals(status)) throw new ResponseStatusException(CONFLICT,"Only scheduled events may be rescheduled; transition postponed events back to SCHEDULED first");
        long version=((Number)row.get("version")).longValue(); if(version!=r.expectedVersion()) throw new ResponseStatusException(CONFLICT,"Event version is stale");
        Instant previous=((Timestamp)row.get("scheduled_at_utc")).toInstant();
        if(previous.equals(r.scheduledAtUtc())) throw new ResponseStatusException(BAD_REQUEST,"New schedule must differ from the existing schedule");
        int changed=jdbc.update("UPDATE sports_events SET scheduled_at_utc=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",Timestamp.from(r.scheduledAtUtc()),eventId,version);
        if(changed!=1) throw new ResponseStatusException(CONFLICT,"Event changed concurrently");
        jdbc.update("INSERT INTO sports_event_schedule_history(event_id,previous_scheduled_at_utc,new_scheduled_at_utc,reason_code,actor_user_id,changed_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",eventId,Timestamp.from(previous),Timestamp.from(r.scheduledAtUtc()),r.reasonCode(),actorId);
        audit(actorId,"SPORTS_EVENT_RESCHEDULED","SPORTS_EVENT",Long.toString(eventId),"{}");
        return event(eventId);
    }

    @Transactional
    public EventView transition(long eventId,long actorId,EventTransitionRequest r) {
        Map<String,Object> row=lockEvent(eventId); Status before=Status.valueOf((String)row.get("status")); Status after=Status.valueOf(r.toStatus());
        if(!EventLifecycle.allows(before,after)) throw new ResponseStatusException(CONFLICT,"Invalid event status transition");
        if(((Number)row.get("version")).longValue()!=r.expectedVersion()) throw new ResponseStatusException(CONFLICT,"Event version is stale");
        if(after==Status.FINISHED && (r.homeScore()==null || r.awayScore()==null)) throw new ResponseStatusException(BAD_REQUEST,"A final result is required when an event finishes");
        if(after!=Status.FINISHED && (r.homeScore()!=null || r.awayScore()!=null)) throw new ResponseStatusException(BAD_REQUEST,"Scores can only be recorded when an event finishes");
        int changed=jdbc.update("UPDATE sports_events SET status=?,version=version+1,updated_at_utc=UTC_TIMESTAMP(6) WHERE id=? AND version=?",after.name(),eventId,r.expectedVersion());
        if(changed!=1) throw new ResponseStatusException(CONFLICT,"Event changed concurrently");
        jdbc.update("INSERT INTO sports_event_status_history(event_id,from_status,to_status,reason_code,actor_user_id,occurred_at_utc) VALUES(?,?,?,?,?,UTC_TIMESTAMP(6))",eventId,before.name(),after.name(),r.reasonCode(),actorId);
        audit(actorId,"SPORTS_EVENT_STATUS_CHANGED","SPORTS_EVENT",Long.toString(eventId),"{}");
        if(after==Status.FINISHED) jdbc.update("INSERT INTO sports_event_results(event_id,home_score,away_score,result_status,recorded_by,recorded_at_utc,verified_at_utc) VALUES(?,?,?,'OFFICIAL',?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",eventId,r.homeScore(),r.awayScore(),actorId);
        return event(eventId);
    }

    @Transactional(readOnly=true)
    public EventView event(long id) {
        try { return jdbc.queryForObject("SELECT e.id,e.competition_id,c.name competition_name,s.sport_key,e.event_key,e.home_participant_id,home.name home_name,e.away_participant_id,away.name away_name,e.scheduled_at_utc,e.status,res.home_score,res.away_score,e.version FROM sports_events e JOIN competitions c ON c.id=e.competition_id JOIN sports s ON s.id=c.sport_id JOIN participants home ON home.id=e.home_participant_id JOIN participants away ON away.id=e.away_participant_id LEFT JOIN sports_event_results res ON res.event_id=e.id WHERE e.id=?",(rs,n)->toEvent(rs),id); }
        catch(org.springframework.dao.EmptyResultDataAccessException e) { throw new ResponseStatusException(NOT_FOUND,"Sports event not found"); }
    }

    private Map<String,Object> lockEvent(long id) {
        try { return jdbc.queryForMap("SELECT status,version,scheduled_at_utc FROM sports_events WHERE id=? FOR UPDATE",id); }
        catch(org.springframework.dao.EmptyResultDataAccessException e) { throw new ResponseStatusException(NOT_FOUND,"Sports event not found"); }
    }
    private void addIdentifier(String table,String fk,long id,String provider,String external) {
        if(provider==null && external==null) return;
        if(provider==null || external==null || !PROVIDER.matcher(provider).matches() || external.isBlank() || external.length()>180) throw new ResponseStatusException(BAD_REQUEST,"Provider and external identifier must both be valid");
        jdbc.update("INSERT INTO "+table+"("+fk+",provider_key,external_id,created_at_utc) VALUES(?,?,?,UTC_TIMESTAMP(6))",id,provider,external);
    }
    private long lastId() { return jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class); }
    private void audit(long actorId,String action,String targetType,String targetId,String metadataExpression) {
        jdbc.update("INSERT INTO audit_events(actor_user_id,action_key,target_type,target_id,outcome,safe_metadata,occurred_at_utc) VALUES(?,?,?,?,'SUCCESS',"+metadataExpression+",UTC_TIMESTAMP(6))",actorId,action,targetType,targetId);
    }
    private void updateVersioned(String sql,Object... args) {
        if(jdbc.update(sql,args)!=1) throw new ResponseStatusException(CONFLICT,"Record not found or version is stale");
    }
    private void requireExists(String sql,String message,Object... args) {
        Integer count=jdbc.queryForObject(sql,Integer.class,args);
        if(count==null || count==0) throw new ResponseStatusException(NOT_FOUND,message);
    }
    private static String like(String value) { return value==null||value.isBlank()?null:"%"+value.trim()+"%"; }
    private static Long nullableLong(java.sql.ResultSet rs,String column) throws java.sql.SQLException { long value=rs.getLong(column); return rs.wasNull()?null:value; }
    private static EventView toEvent(java.sql.ResultSet rs) throws java.sql.SQLException { return new EventView(rs.getLong("id"),rs.getLong("competition_id"),rs.getString("competition_name"),rs.getString("sport_key"),rs.getString("event_key"),rs.getLong("home_participant_id"),rs.getString("home_name"),rs.getLong("away_participant_id"),rs.getString("away_name"),rs.getTimestamp("scheduled_at_utc").toInstant(),rs.getString("status"),rs.getBigDecimal("home_score"),rs.getBigDecimal("away_score"),rs.getLong("version")); }
    private static Page page(int page,int size) { if(page<0 || size<1) throw new ResponseStatusException(BAD_REQUEST,"Page must be non-negative and size must be positive"); int bounded=Math.min(size,100); return new Page(page,bounded,(long)page*bounded); }
    private static <T> PageResponse<T> response(List<T> content,Page page,long total) { return new PageResponse<>(content,page.number,page.size,total,(int)Math.ceil((double)total/page.size)); }
    private static Object[] append(Object[] args,Object... extra) { Object[] out=java.util.Arrays.copyOf(args,args.length+extra.length); System.arraycopy(extra,0,out,args.length,extra.length); return out; }
    private record Page(int number,int size,long offset) { }
}
