package com.wisdom.wbs.dto;

import lombok.Builder;

import java.util.UUID;

@Builder
public record UserProfileResponse(
        UUID userId,
        String username,
        String email,
        String fullName,
        String avatarUrl,
        String authProvider,
        boolean hasPassword) {
}
