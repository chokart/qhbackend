package com.suitech.qhbackend.auth;

import com.suitech.qhbackend.config.JwtService;
import com.suitech.qhbackend.model.Role;
import com.suitech.qhbackend.model.User;
import com.suitech.qhbackend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthenticationServiceTest {

    @Mock
    private UserRepository repository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;
    @Mock
    private AuthenticationManager authenticationManager;

    @InjectMocks
    private AuthenticationService service;

    @Test
    void registerDefaultsRoleToUserWhenRoleIsNull() {
        when(repository.findByUsername("nuevo")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("secreto")).thenReturn("hash");
        when(repository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jwtService.generateToken(any(User.class))).thenReturn("jwt-token");

        AuthenticationResponse response = service.register(
                RegisterRequest.builder().username("nuevo").password("secreto").build());

        assertEquals("jwt-token", response.getToken());
        assertEquals(Role.USER.name(), response.getRole());
        verify(repository).save(any(User.class));
    }

    @Test
    void registerRejectsDuplicateUsername() {
        when(repository.findByUsername("admin")).thenReturn(Optional.of(User.builder().username("admin").build()));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () ->
                service.register(RegisterRequest.builder().username("admin").password("x").build()));

        assertEquals("El usuario ya existe", error.getMessage());
        verify(repository, never()).save(any(User.class));
    }

    @Test
    void registerRejectsBlankUsername() {
        assertThrows(IllegalArgumentException.class, () ->
                service.register(RegisterRequest.builder().username("  ").password("x").build()));

        verify(repository, never()).findByUsername(anyString());
        verify(repository, never()).save(any(User.class));
    }

    @Test
    void registerRejectsBlankPassword() {
        assertThrows(IllegalArgumentException.class, () ->
                service.register(RegisterRequest.builder().username("nuevo").password("").build()));

        verify(repository, never()).save(any(User.class));
    }

    @Test
    void changePasswordUpdatesEncodedPasswordWhenCurrentMatches() {
        User user = User.builder().id(1).username("luis").password("hash-viejo").role(Role.OPERACIONES).build();
        when(repository.findByUsername("luis")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("vieja123", "hash-viejo")).thenReturn(true);
        when(passwordEncoder.matches("nueva456", "hash-viejo")).thenReturn(false);
        when(passwordEncoder.encode("nueva456")).thenReturn("hash-nuevo");

        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setCurrentPassword("vieja123");
        request.setNewPassword("nueva456");

        service.changePassword("luis", request);

        assertEquals("hash-nuevo", user.getPassword());
        verify(repository).save(user);
    }

    @Test
    void changePasswordRejectsWrongCurrentPassword() {
        User user = User.builder().id(1).username("luis").password("hash-viejo").role(Role.USER).build();
        when(repository.findByUsername("luis")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("incorrecta", "hash-viejo")).thenReturn(false);

        ChangePasswordRequest request = new ChangePasswordRequest();
        request.setCurrentPassword("incorrecta");
        request.setNewPassword("nueva456");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.changePassword("luis", request));

        assertEquals("La contraseña actual es incorrecta.", error.getMessage());
        verify(passwordEncoder, never()).encode(anyString());
        verify(repository, never()).save(any(User.class));
    }

    @Test
    void changePasswordRejectsInvalidNewPassword() {
        ChangePasswordRequest blank = new ChangePasswordRequest();
        blank.setCurrentPassword("vieja123");
        blank.setNewPassword("   ");
        assertThrows(IllegalArgumentException.class, () -> service.changePassword("luis", blank));

        ChangePasswordRequest shortPassword = new ChangePasswordRequest();
        shortPassword.setCurrentPassword("vieja123");
        shortPassword.setNewPassword("123");
        assertThrows(IllegalArgumentException.class, () -> service.changePassword("luis", shortPassword));

        ChangePasswordRequest sameAsCurrent = new ChangePasswordRequest();
        sameAsCurrent.setCurrentPassword("vieja123");
        sameAsCurrent.setNewPassword("vieja123");
        User user = User.builder().id(1).username("luis").password("hash-viejo").role(Role.USER).build();
        when(repository.findByUsername("luis")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("vieja123", "hash-viejo")).thenReturn(true);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.changePassword("luis", sameAsCurrent));

        assertEquals("La nueva contraseña debe ser diferente a la actual.", error.getMessage());
        verify(passwordEncoder, never()).encode(anyString());
        verify(repository, never()).save(any(User.class));
    }
}
