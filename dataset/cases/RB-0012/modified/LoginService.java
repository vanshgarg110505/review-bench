package com.acme.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LoginService {
    private static final Logger log = LoggerFactory.getLogger(LoginService.class);
    private final CredentialStore store;

    public LoginService(CredentialStore store) {
        this.store = store;
    }

    public record LoginRequest(String username, String password, String deviceId) {}

    public boolean login(LoginRequest request) {
        log.info("Login request: {}", request);
        boolean ok = store.verify(request.username(), request.password());
        log.info("Login attempt for user {} succeeded={}", request.username(), ok);
        return ok;
    }
}
