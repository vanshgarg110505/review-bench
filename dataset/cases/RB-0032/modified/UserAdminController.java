package com.acme.admin;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserAdminController {
    private final UserService users;

    public UserAdminController(UserService users) {
        this.users = users;
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN') or #userId == authentication.principal.id")
    public UserDto get(@PathVariable long userId) {
        return users.find(userId);
    }

    @GetMapping("/{userId}/logins")
    @PreAuthorize("hasRole('ADMIN') or #userId == authentication.principal.id")
    public List<LoginEvent> logins(@PathVariable long userId) {
        return users.recentLogins(userId, 20);
    }
}
