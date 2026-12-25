package com.suitech.qhbackend.controller;

import com.suitech.qhbackend.auth.UserResponse;
import com.suitech.qhbackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserRepository repository;

    /**
     * Lista todos los usuarios del sistema (solo ADMIN, ver SecurityConfiguration).
     * No expone contraseñas ni hashes.
     */
    @GetMapping
    public List<UserResponse> getAll() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing(u -> u.getUsername() == null ? "" : u.getUsername().toLowerCase()))
                .map(UserResponse::from)
                .toList();
    }
}
