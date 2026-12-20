package com.sunsetbet.modules.odds;

import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Called inside bet placement's transaction immediately before persisting accepted selections. */
@Component
public class OddsAcceptancePolicy {
    public BigDecimal acceptedPrice(BigDecimal quotedPrice,BigDecimal currentPrice,boolean acceptChangedOdds){
        if(quotedPrice==null||currentPrice==null)throw new ResponseStatusException(HttpStatus.CONFLICT,"Odds are unavailable; refresh the bet slip");
        BigDecimal quoted=OddsCalculation.canonical(quotedPrice),current=OddsCalculation.canonical(currentPrice);
        if(quoted.compareTo(current)!=0&&!acceptChangedOdds)throw new ResponseStatusException(HttpStatus.CONFLICT,"Odds changed; explicit confirmation is required");
        return current;
    }
}
