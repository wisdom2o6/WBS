package com.wisdom.wbs.service;

import com.wisdom.wbs.dto.ChangePasswordRequest;
import com.wisdom.wbs.dto.UpdateProfileRequest;
import com.wisdom.wbs.dto.UserProfileResponse;
import com.wisdom.wbs.entity.User;
import com.wisdom.wbs.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class UserProfileService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AvatarStorageService avatarStorage;

    @Transactional(readOnly = true)
    public UserProfileResponse get(String username) {
        return toResponse(findUser(username));
    }

    public UserProfileResponse update(String username, UpdateProfileRequest request) {
        User user = findUser(username);
        user.setFullName(request.fullName().trim());
        return toResponse(userRepository.save(user));
    }

    public void changePassword(String username, ChangePasswordRequest request) {
        User user = findUser(username);
        if ("GOOGLE".equals(user.getAuthProvider()) || user.getPasswordHash() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This account does not have a local password. Continue signing in with Google.");
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect.");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New password must be different from the current password.");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
    }

    public UserProfileResponse uploadAvatar(String username, MultipartFile file) {
        User user = findUser(username);
        AvatarStorageService.StoredAvatar newAvatar = avatarStorage.store(file);
        String oldPublicId = user.getAvatarPublicId();
        user.setAvatarUrl(newAvatar.url());
        user.setAvatarPublicId(newAvatar.publicId());
        UserProfileResponse response = toResponse(userRepository.save(user));
        if (oldPublicId != null && !oldPublicId.equals(newAvatar.publicId())) {
            try {
                avatarStorage.delete(oldPublicId);
            } catch (RuntimeException e) {
                log.warn("Could not remove replaced avatar asset for user {}", user.getId(), e);
            }
        }
        return response;
    }

    public UserProfileResponse deleteAvatar(String username) {
        User user = findUser(username);
        String oldPublicId = user.getAvatarPublicId();
        if (oldPublicId != null) avatarStorage.delete(oldPublicId);
        user.setAvatarPublicId(null);
        user.setAvatarUrl(null);
        return toResponse(userRepository.save(user));
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account not found."));
    }

    private UserProfileResponse toResponse(User user) {
        return UserProfileResponse.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .avatarUrl(user.getAvatarUrl())
                .authProvider(user.getAuthProvider())
                .hasPassword(user.getPasswordHash() != null && !user.getPasswordHash().isBlank())
                .build();
    }
}
