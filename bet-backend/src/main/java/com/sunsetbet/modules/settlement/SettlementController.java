package com.sunsetbet.modules.settlement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/settlements")
public class SettlementController {
    private final SettlementEngine engine;
    public SettlementController(SettlementEngine engine){this.engine=engine;}
    @PostMapping("/bets/{placementId}/requests")
    @PreAuthorize("hasAuthority('PERM_BET_SETTLEMENT_REVIEW')")
    public void request(@PathVariable long placementId,@Valid @RequestBody ManualRequest request,@AuthenticationPrincipal Jwt jwt){engine.requestManual(placementId,request.result(),request.payout(),request.reasonCode(),request.idempotencyKey(),Long.parseLong(jwt.getSubject()));}
    @PostMapping("/bets/{placementId}/reversal-requests")
    @PreAuthorize("hasAuthority('PERM_BET_SETTLEMENT_REVIEW')")
    public void requestReversal(@PathVariable long placementId,@Valid @RequestBody ReversalRequest request,@AuthenticationPrincipal Jwt jwt){engine.requestReversal(placementId,request.reasonCode(),request.idempotencyKey(),Long.parseLong(jwt.getSubject()));}
    @PostMapping("/requests/{requestId}/approve")
    @PreAuthorize("hasAuthority('PERM_BET_SETTLEMENT_APPROVE')")
    public void approve(@PathVariable String requestId,@AuthenticationPrincipal Jwt jwt){engine.approveManual(requestId,Long.parseLong(jwt.getSubject()));}
    @PostMapping("/requests/{requestId}/reject")
    @PreAuthorize("hasAuthority('PERM_BET_SETTLEMENT_APPROVE')")
    public void reject(@PathVariable String requestId,@AuthenticationPrincipal Jwt jwt){engine.rejectManual(requestId,Long.parseLong(jwt.getSubject()));}
    @GetMapping("/exceptions")
    @PreAuthorize("hasAuthority('PERM_BET_SETTLEMENT_APPROVE') or hasAuthority('PERM_BET_SETTLEMENT_REVIEW')")
    public List<Map<String,Object>> exceptions(){return engine.exceptions();}
    @PostMapping("/events/{eventId}/corrections")
    @PreAuthorize("hasAuthority('PERM_SPORT_RESULT_CORRECT')")
    public void correct(@PathVariable long eventId,@Valid @RequestBody ResultCorrection request,@AuthenticationPrincipal Jwt jwt){engine.correctResult(eventId,request,Long.parseLong(jwt.getSubject()));}
    public record ManualRequest(@NotBlank String result,@NotNull @DecimalMin("0.00") BigDecimal payout,@NotBlank @Size(max=120) String reasonCode,@NotBlank @Size(max=100) String idempotencyKey){}
    public record ReversalRequest(@NotBlank @Size(max=100) String reasonCode,@NotBlank @Size(max=100) String idempotencyKey){}
    public record ResultCorrection(@NotNull @DecimalMin("0") BigDecimal homeScore,@NotNull @DecimalMin("0") BigDecimal awayScore,@DecimalMin("0") BigDecimal halfTimeHomeScore,@DecimalMin("0") BigDecimal halfTimeAwayScore,@NotBlank @Size(max=120) String reasonCode,@Size(max=80) String providerKey,@Size(max=180) String providerResultId){}
}
