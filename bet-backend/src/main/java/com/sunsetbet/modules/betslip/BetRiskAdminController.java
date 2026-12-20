package com.sunsetbet.modules.betslip;

import static com.sunsetbet.modules.betslip.BetSlipDtos.*;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/betting-risk-controls")
@PreAuthorize("hasAuthority('PERM_BET_RISK_LIMITS_MANAGE')")
public class BetRiskAdminController {
    private final BetSlipService service;
    public BetRiskAdminController(BetSlipService service){this.service=service;}
    @GetMapping public RiskControlsView get(){return service.riskControls();}
    @PutMapping public RiskControlsView update(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody RiskControlsRequest request){return service.updateRiskControls(Long.parseLong(jwt.getSubject()),request);}
}
