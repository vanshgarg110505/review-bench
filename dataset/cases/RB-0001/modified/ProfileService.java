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
        String nick = p.getNickname().trim();
        if (!nick.isEmpty()) {
            return nick;
        }
        return p.getFirstName() + " " + p.getLastName();
    }
}
