package com.example.inventarymanagement.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenProviderTest {

    private static final String SECRET = "TestSecretKeyForJUnitTestsMinimum32CharsLong!!";
    private JwtTokenProvider jwtTokenProvider;

    @BeforeEach
    void setUp() {
        jwtTokenProvider = new JwtTokenProvider(SECRET, 3_600_000L);
    }

    @Test
    void generateToken_returnsNonBlankToken() {
        UserDetails user = buildUser("alice@example.com", "ROLE_STORE_MANAGER");
        String token = jwtTokenProvider.generateToken(user, "STORE_MANAGER");
        assertThat(token).isNotBlank();
    }

    @Test
    void getUsername_extractsSubjectFromToken() {
        UserDetails user = buildUser("bob@example.com", "ROLE_WAREHOUSE_STAFF");
        String token = jwtTokenProvider.generateToken(user, "WAREHOUSE_STAFF");
        assertThat(jwtTokenProvider.getUsername(token)).isEqualTo("bob@example.com");
    }

    @Test
    void getRole_extractsRoleClaimFromToken() {
        UserDetails user = buildUser("carol@example.com", "ROLE_INVENTORY_ANALYST");
        String token = jwtTokenProvider.generateToken(user, "INVENTORY_ANALYST");
        assertThat(jwtTokenProvider.getRole(token)).isEqualTo("INVENTORY_ANALYST");
    }

    @Test
    void isTokenValid_withMatchingUser_returnsTrue() {
        UserDetails user = buildUser("dave@example.com", "ROLE_STORE_MANAGER");
        String token = jwtTokenProvider.generateToken(user, "STORE_MANAGER");
        assertThat(jwtTokenProvider.isTokenValid(token, user)).isTrue();
    }

    @Test
    void isTokenValid_withDifferentUsername_returnsFalse() {
        UserDetails owner = buildUser("owner@example.com", "ROLE_STORE_MANAGER");
        UserDetails other = buildUser("other@example.com", "ROLE_STORE_MANAGER");
        String token = jwtTokenProvider.generateToken(owner, "STORE_MANAGER");
        assertThat(jwtTokenProvider.isTokenValid(token, other)).isFalse();
    }

    @Test
    void isTokenValid_withExpiredToken_returnsFalse() {
        JwtTokenProvider expiredProvider = new JwtTokenProvider(SECRET, -1L);
        UserDetails user = buildUser("eve@example.com", "ROLE_STORE_MANAGER");
        String token = expiredProvider.generateToken(user, "STORE_MANAGER");
        assertThat(jwtTokenProvider.isTokenValid(token, user)).isFalse();
    }

    @Test
    void getExpirationMs_returnsConfiguredValue() {
        assertThat(jwtTokenProvider.getExpirationMs()).isEqualTo(3_600_000L);
    }

    @Test
    void parseClaims_withInvalidToken_throwsException() {
        assertThatThrownBy(() -> jwtTokenProvider.getUsername("not.a.valid.token"))
                .isInstanceOf(Exception.class);
    }

    private UserDetails buildUser(String username, String role) {
        return User.withUsername(username)
                .password("irrelevant")
                .authorities(List.of(new SimpleGrantedAuthority(role)))
                .build();
    }
}
