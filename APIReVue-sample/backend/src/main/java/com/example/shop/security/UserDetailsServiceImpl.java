package com.example.shop.security;

import com.example.shop.user.UserStore;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Users come from {@link UserStore} (roles, active flag); the passwords are kept here so they never end up in
 * {@code UserDto}. Sample logins: admin / admin, manager / manager, alice / alice.
 */
@Service
public class UserDetailsServiceImpl implements UserDetailsService {

    private final UserStore users;
    private final Map<String, String> passwordHashes;

    public UserDetailsServiceImpl(UserStore users, PasswordEncoder encoder) {
        this.users = users;
        this.passwordHashes = Map.of(
                "admin", encoder.encode("admin"),
                "manager", encoder.encode("manager"),
                "alice", encoder.encode("alice"));
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        var user = users.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException(username));
        var hash = passwordHashes.get(username);
        if (hash == null) throw new UsernameNotFoundException(username + " has no password");
        return User.withUsername(user.username())
                .password(hash)
                .roles(user.roles().toArray(String[]::new))
                .disabled(!user.active())
                .build();
    }
}
