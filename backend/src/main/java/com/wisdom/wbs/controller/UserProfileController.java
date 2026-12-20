package com.wisdom.wbs.controller;

import com.wisdom.wbs.dto.ChangePasswordRequest;
import com.wisdom.wbs.dto.UpdateProfileRequest;
import com.wisdom.wbs.dto.UserProfileResponse;
import com.wisdom.wbs.service.UserProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class UserProfileController {

    private final UserProfileService profileService;

    @GetMapping
    public UserProfileResponse getProfile(Authentication authentication) {
        return profileService.get(authentication.getName());
    }

    @PatchMapping
    public UserProfileResponse updateProfile(
            @Valid @RequestBody UpdateProfileRequest request,
            Authentication authentication) {
        return profileService.update(authentication.getName(), request);
    }

    @PostMapping("/avatar")
    public UserProfileResponse uploadAvatar(
            @RequestParam("file") MultipartFile file,
            Authentication authentication) {
        return profileService.uploadAvatar(authentication.getName(), file);
    }

    @DeleteMapping("/avatar")
    public UserProfileResponse deleteAvatar(Authentication authentication) {
        return profileService.deleteAvatar(authentication.getName());
    }

    @PutMapping("/password")
    public ResponseEntity<Void> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            Authentication authentication) {
        profileService.changePassword(authentication.getName(), request);
        return ResponseEntity.noContent().build();
    }
}
