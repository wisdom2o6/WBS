package com.wisdom.wbs.service;

import com.wisdom.wbs.dto.ChangePasswordRequest;
import com.wisdom.wbs.dto.UpdateProfileRequest;
import com.wisdom.wbs.entity.User;
import com.wisdom.wbs.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserProfileServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final AvatarStorageService avatarStorage = mock(AvatarStorageService.class);
    private final UserProfileService service = new UserProfileService(userRepository, passwordEncoder, avatarStorage);
    private final User user = User.builder()
            .username("member")
            .email("member@example.com")
            .fullName("Before")
            .passwordHash("old-hash")
            .authProvider("LOCAL")
            .build();

    @BeforeEach
    void setUp() {
        when(userRepository.findByUsername("member")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void updatesAndReturnsPersistedDisplayNameWithoutPasswordData() {
        var response = service.update("member", new UpdateProfileRequest("  Updated Name  "));

        assertEquals("Updated Name", response.fullName());
        assertEquals("member@example.com", response.email());
        assertTrue(response.hasPassword());
        assertFalse(response.toString().contains("old-hash"));
        verify(userRepository).save(user);
    }

    @Test
    void verifiesCurrentPasswordAndStoresOnlyEncodedNewPassword() {
        when(passwordEncoder.matches("current", "old-hash")).thenReturn(true);
        when(passwordEncoder.matches("new-password", "old-hash")).thenReturn(false);
        when(passwordEncoder.encode("new-password")).thenReturn("new-hash");

        service.changePassword("member", new ChangePasswordRequest("current", "new-password"));

        assertEquals("new-hash", user.getPasswordHash());
        verify(userRepository).save(user);
    }

    @Test
    void rejectsPasswordChangeForGoogleOnlyAccount() {
        user.setAuthProvider("GOOGLE");
        user.setPasswordHash(null);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.changePassword("member", new ChangePasswordRequest("current", "new-password")));

        assertEquals(409, error.getStatusCode().value());
        verify(passwordEncoder, never()).matches(anyString(), anyString());
        verify(userRepository, never()).save(any(User.class));
    }
}
