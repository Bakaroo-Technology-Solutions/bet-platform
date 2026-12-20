package com.sunsetbet.modules.sports;

import static org.assertj.core.api.Assertions.assertThat;

import com.sunsetbet.modules.sports.SportsCatalogDtos.EventRequest;
import com.sunsetbet.modules.sports.SportsCatalogDtos.SportRequest;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;

class SportsCatalogAuthorizationTest {
    @Test
    void catalogMutationsDoNotGrantEventOnlyOperatorsCatalogWriteAccess() throws Exception {
        assertThat(policy("createSport", Jwt.class, SportRequest.class))
                .isEqualTo("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')");
        assertThat(policy("createCountry", Jwt.class, SportsCatalogDtos.CountryRequest.class))
                .isEqualTo("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')");
        assertThat(policy("createCompetition", Jwt.class, SportsCatalogDtos.CompetitionRequest.class))
                .isEqualTo("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')");
        assertThat(policy("createTeam", Jwt.class, SportsCatalogDtos.TeamRequest.class))
                .isEqualTo("hasAuthority('PERM_SPORT_CATALOG_MANAGE') or hasAuthority('PERM_SPORTS_MANAGE')");
    }

    @Test
    void eventMutationsRequireEventManagementPermission() throws Exception {
        assertThat(policy("createEvent", Jwt.class, SportsCatalogDtos.EventRequest.class))
                .isEqualTo("hasAuthority('PERM_EVENTS_MANAGE')");
        assertThat(policy("reschedule", long.class, Jwt.class, SportsCatalogDtos.ScheduleChangeRequest.class))
                .isEqualTo("hasAuthority('PERM_EVENTS_MANAGE')");
        assertThat(policy("transition", long.class, Jwt.class, SportsCatalogDtos.EventTransitionRequest.class))
                .isEqualTo("hasAuthority('PERM_EVENTS_MANAGE')");
    }

    private static String policy(String name, Class<?>... parameterTypes) throws Exception {
        Method method = SportsCatalogController.class.getDeclaredMethod(name, parameterTypes);
        PreAuthorize authorization = method.getAnnotation(PreAuthorize.class);
        assertThat(authorization).as("method-level authorization for %s", name).isNotNull();
        return authorization.value();
    }
}
