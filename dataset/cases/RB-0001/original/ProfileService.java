package com.acme.accounts;

import java.util.Optional;

public class ProfileService {
    private final ProfileRepository repository;

    public ProfileService(ProfileRepository repository) {
        this.repository = repository;
    }

    public String displayName(long userId) {
        Optional<Profile> profile = repository.findById(userId);
        if (profile.isEmpty()) {
            return "Guest";
        }
        Profile p = profile.get();
        String nick = p.getNickname();
        if (nick != null && !nick.isBlank()) {
            return nick.trim();
        }
        return p.getFirstName() + " " + p.getLastName();
    }
}
