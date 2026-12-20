package com.sunsetbet.modules.wallet;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Enforces human actor separation across deposit creation, evidence review and approval. */
public final class DepositSeparationPolicy {
    private DepositSeparationPolicy(){}
    public static void requireIndependentReviewer(long player,Long creator,long reviewer){
        if(player==reviewer||(creator!=null&&creator==reviewer))throw forbidden("Deposit creator and player cannot independently review this deposit");
    }
    public static void requireIndependentApprover(long player,Long creator,Long reviewer,Long verifier,long approver){
        if(player==approver||same(creator,approver)||same(reviewer,approver)||same(verifier,approver))throw forbidden("Deposit approval requires an independent finance checker");
    }
    private static boolean same(Long actor,long candidate){return actor!=null&&actor==candidate;}
    private static ResponseStatusException forbidden(String message){return new ResponseStatusException(HttpStatus.FORBIDDEN,message);}
}
