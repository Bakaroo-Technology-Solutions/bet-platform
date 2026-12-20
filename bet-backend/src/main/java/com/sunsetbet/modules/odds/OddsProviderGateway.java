package com.sunsetbet.modules.odds;

import com.sunsetbet.modules.odds.OddsDtos.ProviderMarketOddsRequest;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/** Provider adapter boundary; rejected, stale, or inconsistent data suspends the affected market. */
@Service
public class OddsProviderGateway implements OddsProviderPort {
    private final OddsManagementService odds;
    private final OddsFeedSafetyService safety;
    public OddsProviderGateway(OddsManagementService odds,OddsFeedSafetyService safety){this.odds=odds;this.safety=safety;}
    @Override public void accept(ProviderMarketOddsRequest request){
        try{odds.updateProviderMarket(request);}
        catch(ResponseStatusException rejected){
            if(request!=null&&request.marketId()>0)safety.suspendForRejectedFeed(request.marketId(),request.providerKey(),rejected.getStatusCode().value()==409?"STALE_OR_CONFLICTING_ODDS":"INVALID_ODDS_MESSAGE");
            throw rejected;
        }
    }
}
