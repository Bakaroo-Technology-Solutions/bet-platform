package com.sunsetbet.modules.sports;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class SportsCatalogDtos {
    private SportsCatalogDtos() { }
    public record CountryRequest(@NotBlank @Pattern(regexp="[A-Z]{2}") String countryCode,@NotBlank @Size(max=120) String name,boolean active) { }
    public record CountryView(String countryCode,String name,boolean active,long version) { }
    public record CountryUpdateRequest(@NotBlank @Size(max=120) String name,boolean active,@NotNull Long expectedVersion) { }
    public record SportRequest(@NotBlank @Pattern(regexp="[a-z0-9][a-z0-9-]{1,59}") String sportKey,@NotBlank @Size(max=120) String displayName,boolean active) { }
    public record SportView(long id,String sportKey,String displayName,boolean active,long version) { }
    public record SportUpdateRequest(@NotBlank @Size(max=120) String displayName,boolean active,@NotNull Long expectedVersion) { }
    public record LeagueRequest(@NotNull Long sportId,@NotBlank @Pattern(regexp="[a-z0-9][a-z0-9-]{1,99}") String leagueKey,@NotBlank @Pattern(regexp="[A-Z]{2}") String countryCode,@NotBlank @Size(max=180) String name,boolean active) { }
    public record LeagueView(long id,long sportId,String sportKey,String countryCode,String leagueKey,String name,boolean active,long version) { }
    public record LeagueUpdateRequest(@NotBlank @Size(max=180) String name,boolean active,@NotNull Long expectedVersion) { }
    public record SeasonRequest(@NotNull Long leagueId,@NotBlank @Size(max=100) String seasonKey,@NotBlank @Size(max=120) String name,@NotNull LocalDate startsOn,@NotNull LocalDate endsOn,@NotBlank @Pattern(regexp="PLANNED|ACTIVE|COMPLETED|CANCELLED") String status) { }
    public record SeasonView(long id,long leagueId,String leagueKey,String seasonKey,String name,LocalDate startsOn,LocalDate endsOn,String status,long version) { }
    public record SeasonUpdateRequest(@NotBlank @Size(max=120) String name,@NotNull LocalDate startsOn,@NotNull LocalDate endsOn,@NotBlank @Pattern(regexp="PLANNED|ACTIVE|COMPLETED|CANCELLED") String status,@NotNull Long expectedVersion) { }
    public record CompetitionRequest(@NotNull Long sportId,@NotBlank @Pattern(regexp="[a-z0-9][a-z0-9:._-]{1,139}") String competitionKey,@NotBlank @Size(max=180) String name,@Pattern(regexp="[A-Z]{2}") String countryCode,Long leagueId,Long seasonId,@NotBlank @Pattern(regexp="ACTIVE|INACTIVE|ARCHIVED") String status,String providerKey,String externalId) { }
    public record CompetitionView(long id,long sportId,String sportKey,String competitionKey,String name,String countryCode,Long leagueId,Long seasonId,String status,long version) { }
    public record CompetitionUpdateRequest(@NotBlank @Size(max=180) String name,@NotBlank @Pattern(regexp="ACTIVE|INACTIVE|ARCHIVED") String status,@NotNull Long expectedVersion) { }
    public record ParticipantRequest(@NotNull Long sportId,@NotBlank @Pattern(regexp="[a-z0-9][a-z0-9:._-]{1,119}") String participantKey,@NotBlank @Size(max=180) String name,boolean active,String providerKey,String externalId) { }
    public record ParticipantView(long id,long sportId,String sportKey,String participantKey,String name,boolean active,long version) { }
    public record ParticipantUpdateRequest(@NotBlank @Size(max=180) String name,boolean active,@NotNull Long expectedVersion) { }
    public record TeamRequest(@NotNull Long participantId,@NotBlank @Pattern(regexp="[A-Z]{2}") String countryCode,@Size(max=40) String shortName,Integer foundedYear) { }
    public record TeamView(long participantId,long sportId,String sportKey,String teamKey,String name,String countryCode,String shortName,Integer foundedYear,boolean active,long version) { }
    public record TeamUpdateRequest(@NotBlank @Pattern(regexp="[A-Z]{2}") String countryCode,@Size(max=40) String shortName,Integer foundedYear,@NotNull Long expectedVersion) { }
    public record EventRequest(@NotNull Long competitionId,@NotNull Long homeParticipantId,@NotNull Long awayParticipantId,@NotBlank @Pattern(regexp="[a-zA-Z0-9:._-]{3,140}") String eventKey,@NotNull Instant scheduledAtUtc,String providerKey,String externalId) { }
    public record ScheduleChangeRequest(@NotNull Long expectedVersion,@NotNull Instant scheduledAtUtc,@NotBlank @Size(max=64) String reasonCode) { }
    public record EventTransitionRequest(@NotNull Long expectedVersion,@NotBlank @Pattern(regexp="SCHEDULED|LIVE|SUSPENDED|POSTPONED|CANCELLED|ABANDONED|FINISHED") String toStatus,@NotBlank @Size(max=64) String reasonCode,@DecimalMin("0.00") BigDecimal homeScore,@DecimalMin("0.00") BigDecimal awayScore) { }
    public record EventView(long id,long competitionId,String competitionName,String sportKey,String eventKey,long homeParticipantId,String homeName,long awayParticipantId,String awayName,Instant scheduledAtUtc,String status,BigDecimal homeScore,BigDecimal awayScore,long version) { }
    public record PageResponse<T>(List<T> content,int page,int size,long totalElements,int totalPages) { }
}
