package com.sunsetbet.modules.administration;

import java.time.ZoneId;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Stores display preferences separately from UTC timestamp storage and reporting zones. */
@RestController
@RequestMapping("/api/v1/preferences")
@PreAuthorize("isAuthenticated()")
public class LocalizationPreferencesController {
    private final JdbcTemplate jdbc;
    public LocalizationPreferencesController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record PreferenceUpdate(String language, String calendar, String timeZone) {}

    @GetMapping("/player")
    public Map<String, String> getPlayer(@AuthenticationPrincipal Jwt jwt) {
        long id=userId(jwt); requirePlayer(id);
        return jdbc.queryForMap("SELECT preferred_language language, calendar_preference calendar, time_zone timeZone FROM customer_profiles WHERE user_id=?", id).entrySet().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, e -> String.valueOf(e.getValue())));
    }

    @GetMapping("/admin")
    public Map<String, String> getAdmin(@AuthenticationPrincipal Jwt jwt) {
        long id=userId(jwt); requireAdmin(id);
        return jdbc.query("SELECT preferred_language language, calendar_preference calendar, time_zone timeZone FROM admin_user_preferences WHERE user_id=?", rs -> rs.next() ? Map.of("language",rs.getString("language"),"calendar",rs.getString("calendar"),"timeZone",rs.getString("timeZone")) : Map.of("language","en","calendar","GREGORIAN","timeZone","Africa/Addis_Ababa"), id);
    }

    @PutMapping("/player")
    public Map<String, String> updatePlayer(@AuthenticationPrincipal Jwt jwt, @RequestBody PreferenceUpdate request) {
        long id=userId(jwt); requirePlayer(id);
        return update(id, request, true);
    }

    @PutMapping("/admin")
    public Map<String, String> updateAdmin(@AuthenticationPrincipal Jwt jwt, @RequestBody PreferenceUpdate request) {
        long id=userId(jwt); requireAdmin(id);
        return update(id, request, false);
    }

    private Map<String, String> update(long id, PreferenceUpdate request, boolean player) {
        String language = request.language() == null ? "en" : request.language();
        String calendar = request.calendar() == null ? "GREGORIAN" : request.calendar();
        String zone = request.timeZone() == null ? "Africa/Addis_Ababa" : request.timeZone();
        if (!java.util.Set.of("en","am").contains(language)) throw new IllegalArgumentException("Unsupported language. Tigrinya is unavailable until reviewed translations are complete.");
        if (!java.util.Set.of("GREGORIAN","ETHIOPIAN").contains(calendar)) throw new IllegalArgumentException("Unsupported calendar preference.");
        try { ZoneId.of(zone); } catch (RuntimeException ex) { throw new IllegalArgumentException("Invalid IANA timezone."); }
        if (player) jdbc.update("UPDATE customer_profiles SET preferred_language=?,calendar_preference=?,time_zone=?,updated_at_utc=UTC_TIMESTAMP(6),version=version+1 WHERE user_id=?",language,calendar,zone,id);
        else {
            jdbc.update("INSERT INTO admin_user_preferences(user_id,preferred_language,calendar_preference,time_zone,updated_at_utc) VALUES(?,?,?,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE preferred_language=VALUES(preferred_language),calendar_preference=VALUES(calendar_preference),time_zone=VALUES(time_zone),updated_at_utc=UTC_TIMESTAMP(6),version=version+1",id,language,calendar,zone);
        }
        return Map.of("language",language,"calendar",calendar,"timeZone",zone);
    }

    private boolean isPlayer(long id) { Integer count=jdbc.queryForObject("SELECT COUNT(*) FROM customer_profiles WHERE user_id=?",Integer.class,id); return count != null && count > 0; }
    private void requirePlayer(long id) { if (!isPlayer(id)) throw new org.springframework.security.access.AccessDeniedException("Player account required."); }
    private void requireAdmin(long id) { Integer count=jdbc.queryForObject("SELECT COUNT(*) FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key<>'PLAYER'",Integer.class,id); if (count == null || count == 0) throw new org.springframework.security.access.AccessDeniedException("Administrative account required."); }
    private long userId(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
