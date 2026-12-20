package com.sunsetbet.modules.sports;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EventLifecycleTest {
    @Test
    void allowsOnlyDocumentedForwardLifecycleTransitions() {
        assertThat(EventLifecycle.allows(EventLifecycle.Status.SCHEDULED,EventLifecycle.Status.LIVE)).isTrue();
        assertThat(EventLifecycle.allows(EventLifecycle.Status.SCHEDULED,EventLifecycle.Status.POSTPONED)).isTrue();
        assertThat(EventLifecycle.allows(EventLifecycle.Status.LIVE,EventLifecycle.Status.SUSPENDED)).isTrue();
        assertThat(EventLifecycle.allows(EventLifecycle.Status.SUSPENDED,EventLifecycle.Status.LIVE)).isTrue();
        assertThat(EventLifecycle.allows(EventLifecycle.Status.POSTPONED,EventLifecycle.Status.SCHEDULED)).isTrue();
        assertThat(EventLifecycle.allows(EventLifecycle.Status.LIVE,EventLifecycle.Status.FINISHED)).isTrue();
    }

    @Test
    void terminalStatesCannotReopenAndScheduledEventsCannotFinishDirectly() {
        for(EventLifecycle.Status terminal: new EventLifecycle.Status[]{EventLifecycle.Status.CANCELLED,EventLifecycle.Status.ABANDONED,EventLifecycle.Status.FINISHED}) {
            for(EventLifecycle.Status target:EventLifecycle.Status.values()) assertThat(EventLifecycle.allows(terminal,target)).isFalse();
        }
        assertThat(EventLifecycle.allows(EventLifecycle.Status.SCHEDULED,EventLifecycle.Status.FINISHED)).isFalse();
        assertThat(EventLifecycle.allows(EventLifecycle.Status.POSTPONED,EventLifecycle.Status.LIVE)).isFalse();
    }
}
