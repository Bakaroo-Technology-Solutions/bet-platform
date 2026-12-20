package com.sunsetbet.modules.sportsdata;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/** Enforces each configured feed polling interval without one feed starving its siblings. */
@Component
public class ProviderPollRateLimiter {
    private final ConcurrentHashMap<String, AtomicLong> nextAllowedNanos=new ConcurrentHashMap<>();

    public boolean tryAcquire(String providerKey,String feedType,Instant now,int minimumIntervalSeconds) {
        if(minimumIntervalSeconds<1) throw new IllegalArgumentException("Provider poll interval must be positive");
        long current=System.nanoTime();
        String key=providerKey+":"+feedType;
        long next=nextAllowedNanos.computeIfAbsent(key,ignored->new AtomicLong()).get();
        if(current<next)return false;
        return nextAllowedNanos.get(key).compareAndSet(next,current+minimumIntervalSeconds*1_000_000_000L);
    }
}
