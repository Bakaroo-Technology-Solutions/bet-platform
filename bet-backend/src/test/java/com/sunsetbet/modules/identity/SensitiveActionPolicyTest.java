package com.sunsetbet.modules.identity;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SensitiveActionPolicyTest {
    private final SensitiveActionPolicy policy = new SensitiveActionPolicy();

    @Test
    void permitsIndependentCheckerAndSeparateAdministrator() {
        assertThatCode(() -> policy.requireIndependentApproval(10, 11, true, false)).doesNotThrowAnyException();
        assertThatCode(() -> policy.requireIndependentAdministration(10, 11)).doesNotThrowAnyException();
    }

    @Test
    void rejectsSelfApprovalAndMakerCheckerRoleOverlap() {
        assertThatThrownBy(() -> policy.requireIndependentApproval(10, 10, true, false)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> policy.requireIndependentApproval(10, 11, true, true)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> policy.requireIndependentApproval(10, 11, false, false)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejectsSelfAdministration() {
        assertThatThrownBy(() -> policy.requireIndependentAdministration(10, 10)).isInstanceOf(ResponseStatusException.class);
    }
}
