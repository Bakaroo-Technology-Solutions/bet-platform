package com.sunsetbet.modules.customer;

import com.sunsetbet.modules.customer.PlayerOnboardingDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PlayerOnboardingController {
    private final PlayerOnboardingService service;
    private final RegistrationRateLimiter rateLimiter;
    public PlayerOnboardingController(PlayerOnboardingService service,RegistrationRateLimiter rateLimiter) { this.service=service; this.rateLimiter=rateLimiter; }

    @PostMapping("/players/registration")
    public RegistrationResponse register(@Valid @RequestBody RegistrationRequest request,jakarta.servlet.http.HttpServletRequest servletRequest) {
        rateLimiter.check(servletRequest.getRemoteAddr());
        return service.register(request,servletRequest.getRemoteAddr());
    }

    @GetMapping("/player/eligibility")
    @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE')")
    public EligibilityResponse eligibility(@AuthenticationPrincipal Jwt jwt) { return service.assess(Long.parseLong(jwt.getSubject())); }

    @GetMapping("/admin/players/verification-queue")
    @PreAuthorize("hasAuthority('PERM_PLAYER_REGISTRATION_READ')")
    public List<VerificationCase> queue() { return service.queue(); }

    @PostMapping("/admin/players/verification-cases/{caseId}/decision")
    @PreAuthorize("hasAuthority('PERM_COMPLIANCE_REVIEW')")
    public void decide(@PathVariable long caseId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody VerificationDecisionRequest request) {
        service.decide(caseId,Long.parseLong(jwt.getSubject()),request);
    }

    @PostMapping("/admin/players/{playerId}/status/{status}")
    @PreAuthorize("hasAuthority('PERM_PLAYER_STATUS_MANAGE')")
    public void status(@PathVariable long playerId,@PathVariable String status,@AuthenticationPrincipal Jwt jwt) {
        service.changeStatus(playerId,status,Long.parseLong(jwt.getSubject()));
    }
}
