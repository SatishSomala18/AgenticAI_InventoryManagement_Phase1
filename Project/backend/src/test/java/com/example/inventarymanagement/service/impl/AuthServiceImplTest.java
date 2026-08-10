package com.example.inventarymanagement.service.impl;

import com.example.inventarymanagement.dto.AuthLoginRequest;
import com.example.inventarymanagement.dto.AuthRegisterRequest;
import com.example.inventarymanagement.dto.AuthTokenResponse;
import com.example.inventarymanagement.dto.AuthUserResponse;
import com.example.inventarymanagement.entity.User;
import com.example.inventarymanagement.exception.BusinessValidationException;
import com.example.inventarymanagement.exception.DuplicateResourceException;
import com.example.inventarymanagement.repository.UserRepository;
import com.example.inventarymanagement.security.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AuthServiceImpl authService;

    @Test
    void login_validCredentials_returnsTokenResponse() {
        UserDetails mockUserDetails = org.springframework.security.core.userdetails.User
                .withUsername("alice@example.com")
                .password("encoded")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_STORE_MANAGER")))
                .build();
        Authentication mockAuth = mock(Authentication.class);
        when(mockAuth.getPrincipal()).thenReturn(mockUserDetails);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(mockAuth);
        when(jwtTokenProvider.generateToken(any(UserDetails.class), anyString())).thenReturn("jwt-token");
        when(jwtTokenProvider.getExpirationMs()).thenReturn(3_600_000L);
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.empty());

        AuthLoginRequest request = new AuthLoginRequest();
        request.setUsername("alice@example.com");
        request.setPassword("password");

        AuthTokenResponse response = authService.login(request);

        assertThat(response.getAccessToken()).isEqualTo("jwt-token");
        assertThat(response.getRole()).isEqualTo("STORE_MANAGER");
        assertThat(response.getUsername()).isEqualTo("alice@example.com");
        assertThat(response.getExpiresInMs()).isEqualTo(3_600_000L);
    }

    @Test
    void login_setsFullNameWhenUserFound() {
        UserDetails mockUserDetails = org.springframework.security.core.userdetails.User
                .withUsername("bob@example.com")
                .password("encoded")
                .authorities(List.of(new SimpleGrantedAuthority("ROLE_WAREHOUSE_STAFF")))
                .build();
        Authentication mockAuth = mock(Authentication.class);
        when(mockAuth.getPrincipal()).thenReturn(mockUserDetails);
        when(authenticationManager.authenticate(any())).thenReturn(mockAuth);
        when(jwtTokenProvider.generateToken(any(), anyString())).thenReturn("token");
        when(jwtTokenProvider.getExpirationMs()).thenReturn(1_800_000L);

        User dbUser = new User();
        dbUser.setId(1L);
        dbUser.setEmail("bob@example.com");
        dbUser.setFullName("Bob Smith");
        when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.of(dbUser));

        AuthLoginRequest request = new AuthLoginRequest();
        request.setUsername("bob@example.com");
        request.setPassword("pw");

        AuthTokenResponse response = authService.login(request);

        assertThat(response.getFullName()).isEqualTo("Bob Smith");
    }

    @Test
    void register_newUser_createsAndReturnsUserResponse() {
        when(userRepository.findByEmail("carol@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("pass123")).thenReturn("encoded-pass");

        User saved = new User();
        saved.setId(10L);
        saved.setEmail("carol@example.com");
        saved.setFullName("Carol");
        saved.setRole("INVENTORY_ANALYST");
        saved.setActive(true);
        when(userRepository.save(any(User.class))).thenReturn(saved);

        AuthRegisterRequest request = new AuthRegisterRequest();
        request.setEmail("Carol@Example.COM");
        request.setPassword("pass123");
        request.setFullName("Carol");
        request.setRole("INVENTORY_ANALYST");

        AuthUserResponse response = authService.register(request);

        assertThat(response.getId()).isEqualTo(10L);
        assertThat(response.getEmail()).isEqualTo("carol@example.com");
        assertThat(response.getRole()).isEqualTo("INVENTORY_ANALYST");
        assertThat(response.getActive()).isTrue();
    }

    @Test
    void register_duplicateEmail_throwsDuplicateResourceException() {
        User existing = new User();
        existing.setEmail("dup@example.com");
        when(userRepository.findByEmail("dup@example.com")).thenReturn(Optional.of(existing));

        AuthRegisterRequest request = new AuthRegisterRequest();
        request.setEmail("dup@example.com");
        request.setPassword("pass");
        request.setFullName("Dup");

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("dup@example.com");
    }

    @Test
    void register_invalidRole_throwsBusinessValidationException() {
        when(userRepository.findByEmail("x@example.com")).thenReturn(Optional.empty());

        AuthRegisterRequest request = new AuthRegisterRequest();
        request.setEmail("x@example.com");
        request.setPassword("pass");
        request.setFullName("X");
        request.setRole("ADMIN");

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(BusinessValidationException.class);
    }

    @Test
    void register_nullRole_defaultsToWarehouseStaff() {
        when(userRepository.findByEmail("norole@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode(anyString())).thenReturn("enc");

        User saved = new User();
        saved.setId(2L);
        saved.setEmail("norole@example.com");
        saved.setFullName("NoRole");
        saved.setRole("WAREHOUSE_STAFF");
        saved.setActive(true);
        when(userRepository.save(any(User.class))).thenReturn(saved);

        AuthRegisterRequest request = new AuthRegisterRequest();
        request.setEmail("noRole@example.com");
        request.setPassword("pass");
        request.setFullName("NoRole");
        request.setRole(null);

        AuthUserResponse response = authService.register(request);

        assertThat(response.getRole()).isEqualTo("WAREHOUSE_STAFF");
    }

    @Test
    void register_emailNormalisedToLowercase() {
        when(userRepository.findByEmail("upper@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode(anyString())).thenReturn("enc");

        User saved = new User();
        saved.setId(3L);
        saved.setEmail("upper@example.com");
        saved.setFullName("Upper");
        saved.setRole("WAREHOUSE_STAFF");
        saved.setActive(true);
        when(userRepository.save(any(User.class))).thenReturn(saved);

        AuthRegisterRequest request = new AuthRegisterRequest();
        request.setEmail("UPPER@EXAMPLE.COM");
        request.setPassword("pass");
        request.setFullName("Upper");

        AuthUserResponse response = authService.register(request);

        assertThat(response.getEmail()).isEqualTo("upper@example.com");
    }
}
