package com.sunsetbet.modules.sports;

import com.sunsetbet.modules.sports.SportsCatalogDtos.*;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/sports")
@PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE') or hasAuthority('PERM_EVENTS_MANAGE')")
public class SportsCatalogController {
    private final SportsCatalogService service;
    public SportsCatalogController(SportsCatalogService service) { this.service=service; }

    @GetMapping("/countries") public List<CountryView> countries(@RequestParam(required=false) String q) { return service.countries(q); }
    @PostMapping("/countries") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public CountryView createCountry(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody CountryRequest request) { return service.createCountry(request,actor(jwt)); }
    @PutMapping("/countries/{countryCode}") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public CountryView updateCountry(@PathVariable String countryCode,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody CountryUpdateRequest request) { return service.updateCountry(countryCode,request,actor(jwt)); }

    @GetMapping public List<SportView> sports(@RequestParam(required=false) String q) { return service.sports(q); }
    @PostMapping @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public SportView createSport(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody SportRequest request) { return service.createSport(request,actor(jwt)); }
    @PutMapping("/{sportId}") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public SportView updateSport(@PathVariable long sportId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody SportUpdateRequest request) { return service.updateSport(sportId,request,actor(jwt)); }

    @GetMapping("/leagues") public List<LeagueView> leagues(@RequestParam(required=false) Long sportId,@RequestParam(required=false) String country,@RequestParam(required=false) String q) { return service.leagues(sportId,country,q); }
    @PostMapping("/leagues") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public LeagueView createLeague(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody LeagueRequest request) { return service.createLeague(request,actor(jwt)); }
    @PutMapping("/leagues/{leagueId}") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public LeagueView updateLeague(@PathVariable long leagueId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody LeagueUpdateRequest request) { return service.updateLeague(leagueId,request,actor(jwt)); }

    @GetMapping("/seasons") public List<SeasonView> seasons(@RequestParam(required=false) Long leagueId,@RequestParam(required=false) String status) { return service.seasons(leagueId,status); }
    @PostMapping("/seasons") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public SeasonView createSeason(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody SeasonRequest request) { return service.createSeason(request,actor(jwt)); }
    @PutMapping("/seasons/{seasonId}") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public SeasonView updateSeason(@PathVariable long seasonId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody SeasonUpdateRequest request) { return service.updateSeason(seasonId,request,actor(jwt)); }

    @GetMapping("/competitions") public PageResponse<CompetitionView> competitions(@RequestParam(required=false) Long sportId,@RequestParam(required=false) Long leagueId,@RequestParam(required=false) Long seasonId,@RequestParam(required=false) String status,@RequestParam(required=false) String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) {
        return service.competitions(sportId,leagueId,seasonId,status,q,page,size);
    }
    @PostMapping("/competitions") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public CompetitionView createCompetition(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody CompetitionRequest request) { return service.createCompetition(request,actor(jwt)); }
    @PutMapping("/competitions/{competitionId}") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public CompetitionView updateCompetition(@PathVariable long competitionId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody CompetitionUpdateRequest request) { return service.updateCompetition(competitionId,request,actor(jwt)); }

    @GetMapping("/participants") public List<ParticipantView> participants(@RequestParam(required=false) Long sportId,@RequestParam(required=false) String q) { return service.participants(sportId,q); }
    @PostMapping("/participants") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public ParticipantView createParticipant(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody ParticipantRequest request) { return service.createParticipant(request,actor(jwt)); }
    @PutMapping("/participants/{participantId}") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public ParticipantView updateParticipant(@PathVariable long participantId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody ParticipantUpdateRequest request) { return service.updateParticipant(participantId,request,actor(jwt)); }

    @GetMapping("/teams") public List<TeamView> teams(@RequestParam(required=false) Long sportId,@RequestParam(required=false) String country,@RequestParam(required=false) String q) { return service.teams(sportId,country,q); }
    @PostMapping("/teams") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public TeamView createTeam(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody TeamRequest request) { return service.createTeam(request,actor(jwt)); }
    @PutMapping("/teams/{participantId}") @PreAuthorize("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')")
    public TeamView updateTeam(@PathVariable long participantId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody TeamUpdateRequest request) { return service.updateTeam(participantId,request,actor(jwt)); }

    @GetMapping("/events") public PageResponse<EventView> events(@RequestParam(required=false) Long sportId,@RequestParam(required=false) Long competitionId,@RequestParam(required=false) String status,@RequestParam(required=false) Instant from,@RequestParam(required=false) Instant to,@RequestParam(required=false) String q,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="25") int size) {
        return service.events(sportId,competitionId,status,from,to,q,page,size);
    }
    @PostMapping("/events") @PreAuthorize("hasAuthority('PERM_EVENTS_MANAGE')")
    public EventView createEvent(@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody EventRequest request) { return service.createEvent(request,actor(jwt)); }
    @GetMapping("/events/{eventId}") public EventView event(@PathVariable long eventId) { return service.event(eventId); }
    @PutMapping("/events/{eventId}/schedule") @PreAuthorize("hasAuthority('PERM_EVENTS_MANAGE')")
    public EventView reschedule(@PathVariable long eventId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody ScheduleChangeRequest request) { return service.reschedule(eventId,actor(jwt),request); }
    @PostMapping("/events/{eventId}/transitions") @PreAuthorize("hasAuthority('PERM_EVENTS_MANAGE')")
    public EventView transition(@PathVariable long eventId,@AuthenticationPrincipal Jwt jwt,@Valid @RequestBody EventTransitionRequest request) { return service.transition(eventId,actor(jwt),request); }

    private static long actor(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
