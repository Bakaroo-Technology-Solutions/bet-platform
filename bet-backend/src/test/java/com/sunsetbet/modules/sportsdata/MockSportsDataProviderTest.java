package com.sunsetbet.modules.sportsdata;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sunsetbet.modules.sportsdata.SportsDataContracts.FeedType;
import org.junit.jupiter.api.Test;

class MockSportsDataProviderTest {
    private final MockSportsDataProvider provider=new MockSportsDataProvider();

    @Test
    void exposesSyntheticMessagesForEveryFeedCapability() {
        for(FeedType type:FeedType.values()) {
            var poll=provider.poll(type,key->null);
            assertThat(poll.messages()).hasSize(1);
            assertThat(poll.messages().getFirst().providerKey()).isEqualTo("sunset-mock");
            assertThat(poll.messages().getFirst().feedType()).isEqualTo(type);
            assertThat(poll.messages().getFirst().messageId()).isNotBlank();
            assertThat(poll.messages().getFirst().rawPayload()).contains("synthetic");
            assertThatCodeIsJson(poll.messages().getFirst().rawPayload());
        }
    }

    @Test
    void feedPollingIsRateLimitedByConfiguredInterval() {
        ProviderPollRateLimiter limiter=new ProviderPollRateLimiter();
        var now=java.time.Instant.now();
        assertThat(limiter.tryAcquire("provider","ODDS",now,30)).isTrue();
        assertThat(limiter.tryAcquire("provider","ODDS",now,30)).isFalse();
        assertThat(limiter.tryAcquire("provider","LIVE_SCORES",now,30)).isTrue();
    }

    private static void assertThatCodeIsJson(String payload) {
        try { new ObjectMapper().readTree(payload); }
        catch(Exception error) { throw new AssertionError("Mock payload must be JSON",error); }
    }
}
