package com.sunsetbet.modules.markets;

import com.sunsetbet.modules.markets.FootballMarketRules.Status;
import com.sunsetbet.modules.markets.MarketDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/markets")
public class FootballMarketController {
    private final FootballMarketService service;
    public FootballMarketController(FootballMarketService service){this.service=service;}

    @GetMapping("/types")
    @PreAuthorize("hasAuthority('PERM_MARKETS_MANAGE') or hasAuthority('PERM_MARKET_RULES_MANAGE')")
    public List<TypeView> types(){return service.types();}

    @GetMapping
    @PreAuthorize("hasAuthority('PERM_MARKETS_MANAGE') or hasAuthority('PERM_MARKET_RULES_MANAGE')")
    public MarketPage search(@RequestParam(required=false) Long eventId,@RequestParam(required=false) Status status,
            @RequestParam(required=false) FootballMarketRules.Type marketType,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size){return service.search(eventId,status,marketType,page,size);}

    @GetMapping("/{marketId}")
    @PreAuthorize("hasAuthority('PERM_MARKETS_MANAGE') or hasAuthority('PERM_MARKET_RULES_MANAGE')")
    public MarketView get(@PathVariable long marketId){return service.get(marketId);}

    @PostMapping
    @PreAuthorize("hasAuthority('PERM_MARKET_RULES_MANAGE')")
    public MarketView create(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody MarketCreateRequest request){return service.create(request,actor(jwt));}

    @PutMapping("/{marketId}/settlement-rules")
    @PreAuthorize("hasAuthority('PERM_MARKET_RULES_MANAGE')")
    public MarketView changeRules(@PathVariable long marketId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody RuleChangeRequest request){return service.changeRules(marketId,actor(jwt),request);}

    @PostMapping("/{marketId}/transitions")
    @PreAuthorize("hasAuthority('PERM_MARKETS_MANAGE')")
    public MarketView transition(@PathVariable long marketId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody TransitionRequest request){return service.transition(marketId,actor(jwt),request,false);}

    @PostMapping("/{marketId}/settle")
    @PreAuthorize("hasAuthority('PERM_BETTING_SETTLE')")
    public MarketView settle(@PathVariable long marketId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody TransitionRequest request){
        if(request.targetStatus()!=Status.SETTLED)throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Settlement endpoint requires SETTLED target status");
        return service.transition(marketId,actor(jwt),request,true);
    }

    private static long actor(Jwt jwt){return Long.parseLong(jwt.getSubject());}
}
