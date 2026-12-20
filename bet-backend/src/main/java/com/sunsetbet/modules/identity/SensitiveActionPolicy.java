package com.sunsetbet.modules.identity;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Shared maker-checker and self-approval rules for sensitive finance and administration workflows. */
@Component
public class SensitiveActionPolicy {
    public void requireIndependentApproval(long initiatingUserId, long approvingUserId,
                                           boolean hasCheckerPermission, boolean hasMakerPermission) {
        if (initiatingUserId == approvingUserId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The initiator cannot approve their own action");
        }
        if (!hasCheckerPermission || hasMakerPermission) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "An independent finance checker is required");
        }
    }

    public void requireIndependentAdministration(long actingUserId, long subjectUserId) {
        if (actingUserId == subjectUserId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrative actions cannot be self-approved");
        }
    }
}
