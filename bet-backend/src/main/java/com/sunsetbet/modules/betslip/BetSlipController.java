package com.sunsetbet.modules.betslip;

import static com.sunsetbet.modules.betslip.BetSlipDtos.*;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.sunsetbet.modules.notifications.NotificationService;
import com.sunsetbet.modules.notifications.NotificationEvent;

@RestController
@RequestMapping("/api/v1/player/bet-slip")
@PreAuthorize("hasAuthority('PERM_BET_SLIP_MANAGE')")
public class BetSlipController {
    private final BetSlipService service;
    private final NotificationService notifications;
    public BetSlipController(BetSlipService service,NotificationService notifications){this.service=service;this.notifications=notifications;}
    @GetMapping public BetSlipView current(@AuthenticationPrincipal Jwt jwt){return service.current(user(jwt));}
    @PostMapping("/selections") public BetSlipView add(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody AddSelectionRequest request){return service.add(user(jwt),request.outcomeId());}
    @DeleteMapping("/selections/{outcomeId}") public BetSlipView remove(@AuthenticationPrincipal Jwt jwt,@PathVariable long outcomeId){return service.remove(user(jwt),outcomeId);}
    @PostMapping("/quote") public BetSlipView quote(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody QuoteRequest request){return service.quote(user(jwt),request.stake());}
    @PostMapping("/submit") @PreAuthorize("hasAuthority('PERM_BET_PLACE')") public BetAcceptedView submit(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody SubmitBetRequest request){try{return service.submit(user(jwt),request,jwt.getClaimAsString("sid"));}catch(ResponseStatusException e){if(e.getStatusCode().is4xxClientError()&&request.idempotencyKey()!=null&&!request.idempotencyKey().isBlank()){String key=hash(request.idempotencyKey());notifications.essential(user(jwt),NotificationEvent.BET_REJECTED,"BET_SLIP",key,"BET_REJECTED:"+user(jwt)+":"+key);}throw e;}}
    private static long user(Jwt jwt){return Long.parseLong(jwt.getSubject());}
    private static String hash(String value){try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(java.security.GeneralSecurityException e){throw new IllegalStateException(e);}}
    public record QuoteRequest(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.DecimalMin("0.01") @jakarta.validation.constraints.Digits(integer=15,fraction=2) BigDecimal stake){}
}
