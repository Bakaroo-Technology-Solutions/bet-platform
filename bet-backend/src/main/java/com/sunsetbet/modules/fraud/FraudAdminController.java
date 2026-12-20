package com.sunsetbet.modules.fraud;

import static com.sunsetbet.modules.fraud.FraudDtos.*;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/fraud")
@PreAuthorize("hasAuthority('PERM_FRAUD_ALERT_READ')")
public class FraudAdminController {
    private final FraudCaseService service;
    public FraudAdminController(FraudCaseService service){this.service=service;}

    @GetMapping("/alerts") public Map<String,Object> alerts(@RequestParam(required=false) String priority,@RequestParam(required=false) String rule,@RequestParam(required=false) String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@AuthenticationPrincipal Jwt jwt){return service.alerts(priority,rule,search,page,size,actor(jwt));}
    @GetMapping("/cases") public Map<String,Object> cases(@RequestParam(required=false) String status,@RequestParam(required=false) String priority,@RequestParam(required=false) String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return service.list(status,priority,search,page,size);}
    @GetMapping("/cases/{id}") @PreAuthorize("hasAuthority('PERM_FRAUD_ALERT_READ') and hasAuthority('PERM_FRAUD_CASE_MANAGE')") public Map<String,Object> detail(@PathVariable long id,@AuthenticationPrincipal Jwt jwt){return service.detail(id,actor(jwt));}
    @PostMapping("/cases/{id}/assignment") @PreAuthorize("hasAuthority('PERM_FRAUD_CASE_MANAGE') and hasAuthority('PERM_FRAUD_ALERT_READ')") public Map<String,Object> assign(@PathVariable long id,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Assignment request){return service.assign(id,actor(jwt),request.assigneeUserId(),request.expectedVersion());}
    @PostMapping("/cases/{id}/transition") @PreAuthorize("hasAuthority('PERM_FRAUD_CASE_MANAGE') and hasAuthority('PERM_FRAUD_ALERT_READ')") public Map<String,Object> transition(@PathVariable long id,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody CaseTransition request){return service.transition(id,actor(jwt),request);}
    @PostMapping("/cases/{id}/evidence") @PreAuthorize("hasAuthority('PERM_FRAUD_CASE_MANAGE') and hasAuthority('PERM_FRAUD_ALERT_READ')") public Map<String,Object> evidence(@PathVariable long id,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody Evidence request){return service.addEvidence(id,actor(jwt),request);}
    @GetMapping("/rules") @PreAuthorize("hasAuthority('PERM_FRAUD_RULES_MANAGE')") public java.util.List<RuleView> rules(){return service.rules();}
    @PutMapping("/rules/{key}") @PreAuthorize("hasAuthority('PERM_FRAUD_RULES_MANAGE')") public RuleView updateRule(@PathVariable String key,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody RuleUpdate request){return service.updateRule(key,actor(jwt),request);}
    private static long actor(Jwt jwt){return Long.parseLong(jwt.getSubject());}
}
