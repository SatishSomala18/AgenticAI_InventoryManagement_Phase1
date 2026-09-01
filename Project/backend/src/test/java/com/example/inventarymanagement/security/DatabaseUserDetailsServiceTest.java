package com.example.inventarymanagement.security;

import com.example.inventarymanagement.entity.User;
import com.example.inventarymanagement.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DatabaseUserDetailsServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private DatabaseUserDetailsService userDetailsService;

    @Test
    void loadUserByUsername_activeUser_returnsCorrectUserDetails() {
        User user = buildUser("alice@example.com", "STORE_MANAGER", true);
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

        UserDetails result = userDetailsService.loadUserByUsername("alice@example.com");

        assertThat(result.getUsername()).isEqualTo("alice@example.com");
        assertThat(result.getAuthorities()).anyMatch(a -> a.getAuthority().equals("ROLE_STORE_MANAGER"));
        assertThat(result.isEnabled()).isTrue();
    }

    @Test
    void loadUserByUsername_roleWithoutPrefix_addsRolePrefix() {
        User user = buildUser("bob@example.com", "INVENTORY_ANALYST", true);
        when(userRepository.findByEmail("bob@example.com")).thenReturn(Optional.of(user));

        UserDetails result = userDetailsService.loadUserByUsername("bob@example.com");

        assertThat(result.getAuthorities()).anyMatch(a -> a.getAuthority().equals("ROLE_INVENTORY_ANALYST"));
    }

    @Test
    void loadUserByUsername_roleAlreadyHasPrefix_doesNotDoublePrefix() {
        User user = buildUser("carol@example.com", "ROLE_STORE_MANAGER", true);
        when(userRepository.findByEmail("carol@example.com")).thenReturn(Optional.of(user));

        UserDetails result = userDetailsService.loadUserByUsername("carol@example.com");

        long prefixCount = result.getAuthorities().stream()
                .filter(a -> a.getAuthority().startsWith("ROLE_ROLE_"))
                .count();
        assertThat(prefixCount).isZero();
        assertThat(result.getAuthorities()).anyMatch(a -> a.getAuthority().equals("ROLE_STORE_MANAGER"));
    }

    @Test
    void loadUserByUsername_nullRole_defaultsToWarehouseStaff() {
        User user = buildUser("dave@example.com", null, true);
        when(userRepository.findByEmail("dave@example.com")).thenReturn(Optional.of(user));

        UserDetails result = userDetailsService.loadUserByUsername("dave@example.com");

        assertThat(result.getAuthorities()).anyMatch(a -> a.getAuthority().equals("ROLE_WAREHOUSE_STAFF"));
    }

    @Test
    void loadUserByUsername_inactiveUser_throwsUsernameNotFoundException() {
        User user = buildUser("inactive@example.com", "WAREHOUSE_STAFF", false);
        when(userRepository.findByEmail("inactive@example.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("inactive@example.com"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void loadUserByUsername_userNotFound_throwsUsernameNotFoundException() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userDetailsService.loadUserByUsername("nobody@example.com"))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessageContaining("nobody@example.com");
    }

    private User buildUser(String email, String role, boolean active) {
        User user = new User();
        user.setId(1L);
        user.setEmail(email);
        user.setRole(role);
        user.setHashedPassword("encoded-password");
        user.setActive(active);
        return user;
    }
}
