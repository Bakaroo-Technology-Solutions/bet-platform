package com.sunsetbet.modules.fraud;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class FraudRulePolicyTest {
    @Test void rulesRequireConfiguredThreshold(){
        assertThat(FraudRulePolicy.thresholdReached(3,4)).isFalse();
        assertThat(FraudRulePolicy.thresholdReached(4,4)).isTrue();
        assertThatThrownBy(()->FraudRulePolicy.thresholdReached(1,0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void sharedDeviceAndNetworkAreLowConfidenceReviewSignals(){
        assertThat(FraudRulePolicy.isNonConclusiveReason("SHARED_DEVICE_ACCOUNTS")).isTrue();
        assertThat(FraudRulePolicy.isNonConclusiveReason("SHARED_NETWORK_ACCOUNTS")).isTrue();
        assertThat(FraudRulePolicy.isNonConclusiveReason("ACCOUNT_CREATION_NETWORK_CLUSTER")).isTrue();
        assertThat(FraudRulePolicy.isNonConclusiveReason("DUPLICATE_IDENTITY_CANDIDATE")).isTrue();
        assertThat(FraudRulePolicy.isNonConclusiveReason("COORDINATED_BETTING_PATTERN")).isTrue();
        assertThat(FraudRulePolicy.isNonConclusiveReason("ACCOUNT_TAKEOVER_INDICATOR")).isFalse();
    }

    @Test void lifecycleAllowsReviewEscalationAndResolutionButNoTerminalReopen(){
        assertThat(FraudRulePolicy.allowsTransition("OPEN","ASSIGNED")).isTrue();
        assertThat(FraudRulePolicy.allowsTransition("INVESTIGATING","ESCALATED")).isTrue();
        assertThat(FraudRulePolicy.allowsTransition("ESCALATED","RESOLVED")).isTrue();
        assertThat(FraudRulePolicy.allowsTransition("RESOLVED","INVESTIGATING")).isFalse();
        assertThat(FraudRulePolicy.allowsTransition("OPEN","OPEN")).isFalse();
    }
}
