package com.sunsetbet.modules.notifications;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalTime;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class NotificationController {
    private final NotificationService service;
    public NotificationController(NotificationService service){this.service=service;}
    @GetMapping("/api/v1/player/notifications") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')") public Map<String,Object> inbox(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){return service.inbox(user(jwt),page,size);}
    @PostMapping("/api/v1/player/notifications/{id}/read") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')") public Map<String,Boolean> read(@AuthenticationPrincipal Jwt jwt,@PathVariable long id){return Map.of("updated",service.markRead(user(jwt),id));}
    @GetMapping("/api/v1/player/notification-preferences") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')") public Map<String,Object> preferences(@AuthenticationPrincipal Jwt jwt){return service.preferences(user(jwt));}
    @PutMapping("/api/v1/player/notification-preferences") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')") public Map<String,Object> preferences(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody PreferencesBody body){return service.updatePreferences(user(jwt),body.inputs());}
    @PutMapping("/api/v1/player/notification-preferences/quiet-hours") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')") public Map<String,Object> quietHours(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody QuietHoursBody body){return service.updateQuietHours(user(jwt),body.timeZone(),body.start(),body.end());}
    @PostMapping("/api/v1/player/notification-devices") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')") public Map<String,Object> register(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody DeviceBody body){return service.registerDevice(user(jwt),body.platform(),body.token());}
    @DeleteMapping("/api/v1/player/notification-devices") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')") public Map<String,Integer> revoke(@AuthenticationPrincipal Jwt jwt,@RequestParam String token){return Map.of("revoked",service.revokeDevice(user(jwt),token));}
    @GetMapping("/api/v1/admin/notifications/deliveries") @PreAuthorize("hasAuthority('PERM_NOTIFICATION_HISTORY_READ')") public Map<String,Object> deliveries(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){return service.deliveries(page,size);}
    private static long user(Jwt jwt){return Long.parseLong(jwt.getSubject());}
    public record Preference(String channel,String category,boolean enabled){}
    public record PreferencesBody(@NotNull List<@Valid Preference> channels){List<NotificationService.PreferenceInput> inputs(){return channels.stream().map(p->new NotificationService.PreferenceInput(p.channel(),p.category(),p.enabled())).toList();}}
    public record QuietHoursBody(@NotBlank String timeZone,LocalTime start,LocalTime end){}
    public record DeviceBody(@NotBlank String platform,@NotBlank String token){}
}
