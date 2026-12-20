package com.sunsetbet.modules.wallet;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class DepositSeparationPolicyTest {
    @Test void allowsIndependentReviewAndApproval(){assertDoesNotThrow(()->DepositSeparationPolicy.requireIndependentReviewer(10,20L,30));assertDoesNotThrow(()->DepositSeparationPolicy.requireIndependentApprover(10,20L,30L,30L,40));}
    @Test void preventsMakerPlayerReviewerOrVerifierApproving(){assertThrows(ResponseStatusException.class,()->DepositSeparationPolicy.requireIndependentApprover(10,20L,30L,30L,10));assertThrows(ResponseStatusException.class,()->DepositSeparationPolicy.requireIndependentApprover(10,20L,30L,30L,20));assertThrows(ResponseStatusException.class,()->DepositSeparationPolicy.requireIndependentApprover(10,20L,30L,30L,30));}
    @Test void preventsCreatorOrPlayerFromReviewing(){assertThrows(ResponseStatusException.class,()->DepositSeparationPolicy.requireIndependentReviewer(10,20L,10));assertThrows(ResponseStatusException.class,()->DepositSeparationPolicy.requireIndependentReviewer(10,20L,20));}
}
