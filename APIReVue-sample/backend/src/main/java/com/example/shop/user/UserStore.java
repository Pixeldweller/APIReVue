package com.example.shop.user;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory data, enough for the sample. */
@Component
public class UserStore {

    private final Map<Long, UserDto> users = new ConcurrentHashMap<>();

    public UserStore() {
        save(new UserDto(1L, "admin", "admin@example.com", List.of("ADMIN", "USER"), true));
        save(new UserDto(2L, "manager", "manager@example.com", List.of("MANAGER", "USER"), true));
        save(new UserDto(3L, "alice", "alice@example.com", List.of("USER"), true));
    }

    public List<UserDto> findAll() {
        return users.values().stream().sorted(Comparator.comparing(UserDto::id)).toList();
    }

    public Optional<UserDto> findById(Long id) {
        return Optional.ofNullable(users.get(id));
    }

    public Optional<UserDto> findByUsername(String username) {
        return users.values().stream().filter(u -> u.username().equals(username)).findFirst();
    }

    public UserDto save(UserDto user) {
        users.put(user.id(), user);
        return user;
    }

    public void delete(Long id) {
        users.remove(id);
    }
}
