package com.garbigo.auth.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.garbigo.auth.enums.Role;
import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Data
@Document(collection = "users")
public class User implements UserDetails {

    private static final long serialVersionUID = 1L;

    @Id
    private String id;

    @Field("username")
    @JsonProperty("username")
    @Indexed(unique = true, partialFilter = "{ 'username': { '$type': 'string' } }")
    private String displayUsername;

    private String firstName;
    private String middleName;
    private String lastName;

    @Indexed(unique = true)
    private String email;

    @Indexed(unique = true, partialFilter = "{ 'phoneNumber': { '$type': 'string' } }")
    private String phoneNumber;

    private String homeAddress;
    private String password;
    private String profilePictureUrl;

    /** A wide picture across the top of the person's profile. Optional. */
    private String coverPhotoUrl;

    /** Where our own copy of the cover photo sits on the configured storage. */
    private String coverPhotoKey;

    /** Where our own copy of the picture sits on the configured storage. Blank for pictures kept elsewhere. */
    private String profilePictureKey;

    private Role role = Role.CLIENT;

    private String wastePreferences;
    private String collectionSchedule;

    private boolean verified = false;
    private boolean active = true;
    private boolean archived = false;

    @JsonIgnore
    private Long tokensValidAfter;

    private List<String> followers;
    private List<String> likes;
    private List<String> reviews;
    private List<String> liveLocations;

    @CreatedDate
    private LocalDateTime createdAt;

    @LastModifiedDate
    private LocalDateTime updatedAt;

    public void setPhoneNumber(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.trim().isEmpty()) {
            this.phoneNumber = null;
        } else {
            this.phoneNumber = phoneNumber.trim();
        }
    }

    public void setDisplayUsername(String displayUsername) {
        if (displayUsername == null || displayUsername.trim().isEmpty()) {
            this.displayUsername = null;
        } else {
            this.displayUsername = displayUsername.trim();
        }
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    @JsonIgnore
    public String getUsername() {
        return email;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return active;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return verified && active && !archived;
    }
}