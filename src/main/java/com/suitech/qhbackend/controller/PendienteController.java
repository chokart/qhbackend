package com.suitech.qhbackend.controller;

import com.suitech.qhbackend.dto.PendienteRequest;
import com.suitech.qhbackend.dto.PendienteResponse;
import com.suitech.qhbackend.dto.PendienteUpdateRequest;
import com.suitech.qhbackend.service.PendienteService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api/v1/pendientes")
@RequiredArgsConstructor
public class PendienteController {

    private final PendienteService service;

    @GetMapping
    public List<PendienteResponse> getAll() {
        return service.list();
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody PendienteRequest request, Authentication auth) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(service.create(request, username(auth)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @RequestBody PendienteRequest request,
                                    Authentication auth) {
        try {
            return ResponseEntity.ok(service.update(id, request, username(auth)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/{id}/updates")
    public ResponseEntity<?> addUpdate(@PathVariable Long id,
                                       @RequestBody PendienteUpdateRequest request,
                                       Authentication auth) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(service.addUpdate(id, request, username(auth)));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id, Authentication auth) {
        try {
            service.delete(id, username(auth), isAdmin(auth));
            return ResponseEntity.noContent().build();
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", e.getMessage()));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", e.getMessage()));
        }
    }

    private static String username(Authentication auth) {
        return auth != null ? auth.getName() : "SISTEMA";
    }

    private static boolean isAdmin(Authentication auth) {
        if (auth == null || auth.getAuthorities() == null) return false;
        return auth.getAuthorities().stream()
                .anyMatch(a -> "ADMIN".equals(a.getAuthority()) || "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
