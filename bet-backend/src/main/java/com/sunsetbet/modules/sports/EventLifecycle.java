package com.sunsetbet.modules.sports;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public final class EventLifecycle {
    private EventLifecycle() { }
    public enum Status { SCHEDULED, LIVE, SUSPENDED, POSTPONED, CANCELLED, ABANDONED, FINISHED }
    private static final Map<Status,Set<Status>> TRANSITIONS;
    static {
        EnumMap<Status,Set<Status>> rules=new EnumMap<>(Status.class);
        rules.put(Status.SCHEDULED,EnumSet.of(Status.LIVE,Status.POSTPONED,Status.CANCELLED,Status.ABANDONED));
        rules.put(Status.LIVE,EnumSet.of(Status.SUSPENDED,Status.FINISHED,Status.ABANDONED));
        rules.put(Status.SUSPENDED,EnumSet.of(Status.LIVE,Status.POSTPONED,Status.CANCELLED,Status.ABANDONED,Status.FINISHED));
        rules.put(Status.POSTPONED,EnumSet.of(Status.SCHEDULED,Status.CANCELLED,Status.ABANDONED));
        rules.put(Status.CANCELLED,EnumSet.noneOf(Status.class));
        rules.put(Status.ABANDONED,EnumSet.noneOf(Status.class));
        rules.put(Status.FINISHED,EnumSet.noneOf(Status.class));
        TRANSITIONS=Map.copyOf(rules);
    }
    public static boolean allows(Status from,Status to) { return TRANSITIONS.get(from).contains(to); }
    public static Set<Status> allowedNext(Status from) { return TRANSITIONS.get(from); }
}
