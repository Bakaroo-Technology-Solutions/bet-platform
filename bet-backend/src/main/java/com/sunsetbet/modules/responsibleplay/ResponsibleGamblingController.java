package com.sunsetbet.modules.responsibleplay;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class ResponsibleGamblingController {
    private final ResponsibleGamblingService service;
    public ResponsibleGamblingController(ResponsibleGamblingService service){this.service=service;}

    @GetMapping("/api/v1/player/responsible-gambling/limits") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public List<ResponsibleGamblingService.LimitView> limits(@AuthenticationPrincipal Jwt jwt){return service.limits(user(jwt));}
    @PostMapping("/api/v1/player/responsible-gambling/limits") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public ResponsibleGamblingService.LimitChangeView limit(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody LimitBody body){return service.requestLimit(user(jwt),new ResponsibleGamblingService.LimitRequest(body.limitType(),body.periodType(),body.amount()));}
    @PostMapping("/api/v1/player/responsible-gambling/cooling-off") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public ResponsibleGamblingService.RestrictionView coolingOff(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody CoolingOffBody body){return service.coolingOff(user(jwt),body.hours());}
    @PostMapping("/api/v1/player/responsible-gambling/self-exclusion") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public ResponsibleGamblingService.RestrictionView selfExclude(@AuthenticationPrincipal Jwt jwt,@RequestBody(required=false) SelfExclusionBody body){return service.selfExclude(user(jwt),body==null?null:body.days());}
    @PostMapping("/api/v1/player/responsible-gambling/close-account") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public Map<String,String> closeAccount(@AuthenticationPrincipal Jwt jwt){service.closeAccount(user(jwt));return Map.of("status","CLOSED");}
    @GetMapping("/api/v1/player/responsible-gambling/resources") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public List<ResponsibleGamblingService.SupportResource> resources(@AuthenticationPrincipal Jwt jwt){return service.resources(user(jwt));}
    @GetMapping("/api/v1/player/responsible-gambling/activity") @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public Map<String,Object> activity(@AuthenticationPrincipal Jwt jwt,@RequestParam Instant from,@RequestParam Instant to,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){return service.activity(user(jwt),from,to,page,size);}

    @GetMapping("/api/v1/admin/responsible-gambling/dashboard") @PreAuthorize("hasAuthority('PERM_RESPONSIBLE_GAMBLING_READ')")
    public Map<String,Object> dashboard(){return service.adminDashboard();}
    @PostMapping("/api/v1/admin/responsible-gambling/players/{playerId}/temporary-restrictions") @PreAuthorize("hasAuthority('PERM_RESPONSIBLE_GAMBLING_MANAGE')")
    public ResponsibleGamblingService.RestrictionView temporary(@PathVariable long playerId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody TemporaryRestrictionBody body){return service.temporaryRestriction(playerId,user(jwt),body.hours(),body.reasonCode());}

    private static long user(Jwt jwt){return Long.parseLong(jwt.getSubject());}
    public record LimitBody(@NotBlank String limitType,@NotBlank String periodType,@NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) java.math.BigDecimal amount){}
    public record CoolingOffBody(@Min(24) @Max(8760) long hours){}
    public record SelfExclusionBody(@Min(30) Integer days){}
    public record TemporaryRestrictionBody(@Min(1) @Max(8760) long hours,@NotBlank @Pattern(regexp="[A-Z0-9_]{3,64}") String reasonCode){}
}
