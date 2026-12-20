package com.sunsetbet.modules.sportsdata;

import java.util.Map;
import org.springframework.stereotype.Component;

/** Generic bearer authentication; adapters must not persist credential values. */
@Component
public class EnvironmentProviderAuthentication implements SportsDataContracts.ProviderAuthentication {
    private final Map<String, String> credentials;

    public EnvironmentProviderAuthentication() {
        this.credentials = System.getenv();
    }

    @Override
    public String authorizationHeader(String providerKey) {
        String variable = "SPORTS_PROVIDER_" + providerKey.toUpperCase().replaceAll("[^A-Z0-9]", "_") + "_TOKEN";
        String token = credentials.get(variable);
        return token == null || token.isBlank() ? null : "Bearer " + token;
    }
}
