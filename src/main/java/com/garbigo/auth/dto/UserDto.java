package com.garbigo.auth.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.garbigo.auth.enums.Role;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@JsonPropertyOrder({
        "id", "username", "firstName", "middleName", "lastName",
        "email", "phoneNumber", "homeAddress", "profilePictureUrl", "coverPhotoUrl",
        "role", "wastePreferences", "collectionSchedule",
        "verified", "active", "archived", "createdAt", "updatedAt"
})
public class UserDto {
    private String id;
    private String username;
    private String firstName;
    private String middleName;
    private String lastName;
    private String email;
    private String phoneNumber;
    private String homeAddress;
    private String profilePictureUrl;
    private String coverPhotoUrl;
    private Role role;
    private String wastePreferences;
    private String collectionSchedule;
    private boolean verified;
    private boolean active;
    private boolean archived;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}