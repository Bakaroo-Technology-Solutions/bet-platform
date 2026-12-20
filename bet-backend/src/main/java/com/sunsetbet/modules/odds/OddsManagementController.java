package com.sunsetbet.modules.odds;

import static com.sunsetbet.modules.odds.OddsDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class OddsManagementController {
    private final OddsManagementService service;
    public OddsManagementController(OddsManagementService service){this.service=service;}

    @GetMapping("/api/v1/player/events/{eventId}/odds")
    public List<PublicMarketOdds> eventOdds(@PathVariable long eventId){return service.publicOdds(eventId);}

    @GetMapping("/api/v1/player/outcomes/{outcomeId}/odds/history")
    @PreAuthorize("hasAuthority('PERM_PLAYER_SELF_SERVICE') or hasAuthority('PERM_BETTING_READ')")
    public List<PublicOutcomeOdds> history(@PathVariable long outcomeId){return service.history(outcomeId);}

    @PostMapping("/api/v1/admin/odds/outcomes/{outcomeId}/adjustments")
    @PreAuthorize("hasAuthority('PERM_ODDS_MANAGE')")
    public PublicMarketOdds adjust(@PathVariable long outcomeId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody ManualOddsRequest request){
        return service.manualAdjustment(outcomeId,request,Long.parseLong(jwt.getSubject()));
    }

    @PutMapping("/api/v1/admin/odds/markets/{marketId}/settings")
    @PreAuthorize("hasAuthority('PERM_ODDS_MANAGE')")
    public void settings(@PathVariable long marketId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody MarginRequest request){
        service.configureMargin(marketId,request,Long.parseLong(jwt.getSubject()));
    }

    @GetMapping("/api/v1/admin/odds/markets/{marketId}/settings")
    @PreAuthorize("hasAuthority('PERM_ODDS_MANAGE')")
    public OddsSettingsView settings(@PathVariable long marketId){return service.oddsSettings(marketId);}
}
