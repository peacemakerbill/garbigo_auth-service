package com.garbigo.auth.dto;

/**
 * The small, stable shape of a person that sibling services (the messenger today) read from /directory.
 * It carries no phone number, address or location.
 */
public record DirectoryUserDto(
        String id,
        String username,
        String email,
        String firstName,
        String lastName,
        String profilePictureUrl,
        String displayName,
        String role) {
}
