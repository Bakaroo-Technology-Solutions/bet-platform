package com.sunsetbet.modules.fraud;

import java.util.Set;

/** Pure rule and lifecycle decisions, kept independent of identity and payment data. */
public final class FraudRulePolicy {
    private static final Set<String> TERMINAL=Set.of("RESOLVED","DISMISSED");
    private FraudRulePolicy(){}

    public static boolean thresholdReached(long observations,int threshold){
        if(observations<0||threshold<1)throw new IllegalArgumentException("Invalid fraud rule count or threshold");
        return observations>=threshold;
    }

    public static boolean isNonConclusiveReason(String reasonCode){
        return Set.of("SHARED_DEVICE_ACCOUNTS","SHARED_NETWORK_ACCOUNTS","ACCOUNT_CREATION_NETWORK_CLUSTER",
                "DUPLICATE_IDENTITY_CANDIDATE","COORDINATED_BETTING_PATTERN").contains(reasonCode);
    }

    public static boolean allowsTransition(String from,String to){
        if(from==null||to==null||TERMINAL.contains(from)||from.equals(to))return false;
        return switch(from){
            case "OPEN" -> Set.of("ASSIGNED","INVESTIGATING","ESCALATED","RESOLVED","DISMISSED").contains(to);
            case "ASSIGNED" -> Set.of("INVESTIGATING","ESCALATED","RESOLVED","DISMISSED").contains(to);
            case "INVESTIGATING" -> Set.of("ESCALATED","RESOLVED","DISMISSED").contains(to);
            case "ESCALATED" -> Set.of("INVESTIGATING","RESOLVED","DISMISSED").contains(to);
            default -> false;
        };
    }
}
