package com.sunsetbet.modules.sportsdata;

/** Resolves a secret reference through deployment configuration or an approved secret manager. */
public interface ProviderCredentialResolver {
    String resolve(String credentialReference);
}
