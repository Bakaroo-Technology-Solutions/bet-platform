package com.sunsetbet.modules.betslip;

import static com.sunsetbet.modules.betslip.BetSlipDtos.*;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/betting-controls")
@PreAuthorize("hasAuthority('PERM_BETTING_LIMITS_MANAGE')")
public class BetSlipAdminController {
    private final BetSlipService service;
    public BetSlipAdminController(BetSlipService service){this.service=service;}
    @GetMapping public BettingControlsView get(){return service.bettingControls();}
    @PutMapping public BettingControlsView update(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody BettingControlsRequest request){return service.updateBettingControls(Long.parseLong(jwt.getSubject()),request);}
}
