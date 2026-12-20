package com.sunsetbet.modules.sportsdata;

import com.sunsetbet.modules.sportsdata.SportsDataContracts.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Deterministic synthetic feed for local work only. It never contacts an external source. */
@Component
@Profile("local")
public class MockSportsDataProvider implements SportsCatalogFeed, CompetitionFeed, UpcomingFixturesFeed,
        LiveScoresFeed, OddsFeed, MatchStatisticsFeed, FinalResultsFeed, ResultCorrectionsFeed {
    @Override public String providerKey() { return "sunset-mock"; }

    @Override
    public ProviderPoll poll(FeedType feedType, ProviderAuthentication authentication) {
        Instant now=Instant.now();
        String payload=switch(feedType) {
            case SPORTS_CATALOG -> "{\"sport\":\"FOOTBALL\",\"name\":\"Football\",\"synthetic\":true}";
            case COMPETITIONS -> "{\"competition\":\"ET-PREMIER\",\"country\":\"ET\",\"synthetic\":true}";
            case UPCOMING_FIXTURES -> "{\"event\":\"mock-addis-awash\",\"home\":\"Addis FC\",\"away\":\"Awash United\",\"scheduledAt\":\""+now.plusSeconds(7200)+"\",\"synthetic\":true}";
            case LIVE_SCORES -> "{\"event\":\"mock-addis-awash\",\"homeScore\":0,\"awayScore\":0,\"synthetic\":true}";
            case ODDS -> "{\"event\":\"mock-addis-awash\",\"market\":\"MATCH_RESULT\",\"home\":\"2.10\",\"draw\":\"3.00\",\"away\":\"3.40\",\"synthetic\":true}";
            case MATCH_STATISTICS -> "{\"event\":\"mock-addis-awash\",\"possession\":[50,50],\"synthetic\":true}";
            case FINAL_RESULTS -> "{\"event\":\"mock-addis-awash\",\"homeScore\":1,\"awayScore\":0,\"synthetic\":true}";
            case RESULT_CORRECTIONS -> "{\"event\":\"mock-addis-awash\",\"homeScore\":1,\"awayScore\":1,\"correction\":true,\"synthetic\":true}";
        };
        String id=UUID.nameUUIDFromBytes((feedType+":"+payload).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return new ProviderPoll(List.of(new FeedMessage(providerKey(),feedType,id,"mock-addis-awash",now,1L,payload)),now);
    }
}
