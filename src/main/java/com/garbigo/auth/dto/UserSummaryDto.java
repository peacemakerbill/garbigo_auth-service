package com.garbigo.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class UserSummaryDto {
	private String id;
    private String username;
    private String firstName;
    private String middleName;
    private String lastName;
    private String fullName;
    private String profilePictureUrl;
    private String email;
    private String phoneNumber;
    private String role;
    private boolean active;

    private CurrentLocationDto currentLocation;

    private String coverPhotoUrl;

    /** The shape this class had before the cover photo was added, so older callers keep working. */
    public UserSummaryDto(String id, String username, String firstName, String middleName, String lastName,
                          String fullName, String profilePictureUrl, String email, String phoneNumber, String role,
                          boolean active, CurrentLocationDto currentLocation) {
        this(id, username, firstName, middleName, lastName, fullName, profilePictureUrl, email, phoneNumber, role,
                active, currentLocation, null);
    }
}