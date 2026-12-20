package com.sunsetbet.modules.markets;

import static com.sunsetbet.modules.markets.FootballMarketRules.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class MarketDtos {
    private MarketDtos(){}
    public record MarketCreateRequest(@Positive long eventId,@NotBlank @Size(max=100) String marketKey,
            @NotNull Type marketType,@DecimalMin("-30") @DecimalMax("30") BigDecimal line,
            @NotNull Period matchPeriod,@NotNull ScoringScope scoringScope,@NotNull CancellationRule cancellationRule,
            @NotEmpty List<@NotBlank @Size(max=100) String> outcomeKeys){}
    public record RuleChangeRequest(@Positive long expectedMarketVersion,@NotNull ScoringScope scoringScope,
            @NotNull Period matchPeriod,@NotNull CancellationRule cancellationRule){}
    public record TransitionRequest(@PositiveOrZero long expectedVersion,@NotNull Status targetStatus,@NotBlank @Size(max=100) String reasonCode){}
    public record OutcomeView(long id,String key,String label,String status){}
    public record RuleView(long id,int version,ScoringScope scoringScope,Period matchPeriod,CancellationRule cancellationRule,String conditions,Long createdBy,Instant createdAt){}
    public record MarketView(long id,long eventId,String marketKey,Type marketType,Status status,BigDecimal line,
            Period matchPeriod,ScoringScope scoringScope,long version,RuleView currentRule,List<OutcomeView> outcomes){}
    public record TypeView(Type marketType,String displayName,String description,String outcomeSchema,boolean supportsLine,boolean supportsMatchPeriod){}
    public record MarketPage(List<MarketView> items,int page,int size,long totalElements){}
}
