package com.sunsetbet.modules.fraud;

import jakarta.validation.constraints.*;
import java.util.Map;

public final class FraudDtos {
    private FraudDtos(){}
    public record RuleView(String ruleKey,String description,boolean enabled,int thresholdCount,int windowMinutes,String priority,long version){}
    public record RuleUpdate(@NotNull Boolean enabled,@Min(1) @Max(10000) int thresholdCount,@Min(1) @Max(525600) int windowMinutes,@Pattern(regexp="LOW|MEDIUM|HIGH|URGENT") String priority,@NotNull @PositiveOrZero Long expectedVersion){}
    public record CaseTransition(@Pattern(regexp="ASSIGNED|INVESTIGATING|ESCALATED|RESOLVED|DISMISSED") String status,@NotBlank @Size(max=64) String reasonCode,@Size(max=500) String note,@NotNull @PositiveOrZero Long expectedVersion){}
    public record Assignment(@NotNull @Positive Long assigneeUserId,@NotNull @PositiveOrZero Long expectedVersion){}
    public record Evidence(@NotBlank @Pattern(regexp="NOTE|DOCUMENT_REFERENCE|PROVIDER_RECORD|CUSTOMER_CONTACT|SYSTEM_SIGNAL") String evidenceType,@Size(max=140) String reference,@NotBlank @Size(max=500) String description,Map<String,Object> safeMetadata){}
}
