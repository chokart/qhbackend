package com.suitech.qhbackend.config;

import com.suitech.qhbackend.model.Role;
import com.suitech.qhbackend.model.User;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.MalformedJwtException;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock
    private JwtService jwtService;

    @Mock
    private UserDetailsService userDetailsService;

    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        filter = new JwtAuthenticationFilter(jwtService, userDetailsService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private MockHttpServletRequest requestWithToken(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (token != null) request.addHeader("Authorization", "Bearer " + token);
        return request;
    }

    @Test
    void expiredTokenReturns401WithExpiredCodeAndDoesNotContinue() throws Exception {
        when(jwtService.extractUsername("viejo")).thenThrow(new ExpiredJwtException(null, null, "expired"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        FilterChain chain = (req, res) -> chainCalled.set(true);

        filter.doFilter(requestWithToken("viejo"), response, chain);

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("TOKEN_EXPIRED"));
        assertFalse(chainCalled.get());
    }

    @Test
    void invalidTokenReturns401AndDoesNotContinue() throws Exception {
        when(jwtService.extractUsername("roto")).thenThrow(new MalformedJwtException("bad"));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(requestWithToken("roto"), response, (req, res) -> chainCalled.set(true));

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("INVALID_TOKEN"));
        assertFalse(chainCalled.get());
    }

    @Test
    void deletedUserReturns401() throws Exception {
        when(jwtService.extractUsername("fantasma")).thenReturn("fantasma");
        when(userDetailsService.loadUserByUsername("fantasma"))
                .thenThrow(new UsernameNotFoundException("User not found"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(requestWithToken("fantasma"), response, (req, res) -> fail("No debe continuar"));

        assertEquals(401, response.getStatus());
    }

    @Test
    void controllerExceptionIsNotTurnedInto401() throws Exception {
        User admin = User.builder().username("admin").password("x").role(Role.ADMIN).build();
        when(jwtService.extractUsername("ok")).thenReturn("admin");
        when(userDetailsService.loadUserByUsername("admin")).thenReturn(admin);
        when(jwtService.isTokenValid("ok", admin)).thenReturn(true);

        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            throw new IllegalStateException("fallo de base de datos");
        };

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> filter.doFilter(requestWithToken("ok"), response, chain));

        assertEquals("fallo de base de datos", error.getMessage());
        assertNotEquals(401, response.getStatus());
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void validTokenAuthenticatesUser() throws Exception {
        User admin = User.builder().username("admin").password("x").role(Role.ADMIN).build();
        when(jwtService.extractUsername("ok")).thenReturn("admin");
        when(userDetailsService.loadUserByUsername("admin")).thenReturn(admin);
        when(jwtService.isTokenValid("ok", admin)).thenReturn(true);
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(requestWithToken("ok"), new MockHttpServletResponse(), (req, res) -> chainCalled.set(true));

        assertTrue(chainCalled.get());
        assertEquals("admin", SecurityContextHolder.getContext().getAuthentication().getName());
        assertEquals("ADMIN", SecurityContextHolder.getContext().getAuthentication().getAuthorities().iterator().next().getAuthority());
    }

    @Test
    void requestWithoutHeaderContinuesWithoutAuthentication() throws Exception {
        AtomicBoolean chainCalled = new AtomicBoolean(false);
        filter.doFilter(requestWithToken(null), new MockHttpServletResponse(), (req, res) -> chainCalled.set(true));
        assertTrue(chainCalled.get());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
