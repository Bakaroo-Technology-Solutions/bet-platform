package com.sunsetbet.modules.sportsdata;

import java.time.Instant;
import java.util.List;

/** Provider-neutral wire boundary. Payloads are opaque here and translated by feed handlers. */
public final class SportsDataContracts {
    private SportsDataContracts() {}

    public enum FeedType {
        SPORTS_CATALOG, COMPETITIONS, UPCOMING_FIXTURES, LIVE_SCORES, ODDS,
        MATCH_STATISTICS, FINAL_RESULTS, RESULT_CORRECTIONS
    }

    public record FeedMessage(String providerKey, FeedType feedType, String messageId,
                              String externalEntityId, Instant providerTimestamp,
                              Long sourceSequence, String rawPayload) {}

    public record ProviderPoll(List<FeedMessage> messages, Instant polledAt) {
        public ProviderPoll { messages = List.copyOf(messages); }
    }

    public interface SportsDataAdapter {
        String providerKey();
        ProviderPoll poll(FeedType feedType, ProviderAuthentication authentication);
    }

    /** Separate capability interfaces make it explicit which licensed feed types an adapter supports. */
    public interface SportsCatalogFeed extends SportsDataAdapter {}
    public interface CompetitionFeed extends SportsDataAdapter {}
    public interface UpcomingFixturesFeed extends SportsDataAdapter {}
    public interface LiveScoresFeed extends SportsDataAdapter {}
    public interface OddsFeed extends SportsDataAdapter {}
    public interface MatchStatisticsFeed extends SportsDataAdapter {}
    public interface FinalResultsFeed extends SportsDataAdapter {}
    public interface ResultCorrectionsFeed extends SportsDataAdapter {}

    public interface ProviderAuthentication {
        String authorizationHeader(String providerKey);
    }
}
