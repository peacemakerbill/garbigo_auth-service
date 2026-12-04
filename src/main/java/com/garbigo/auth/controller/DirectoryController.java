package com.garbigo.auth.controller;

import com.garbigo.auth.dto.DirectoryUserDto;
import com.garbigo.auth.dto.UserSummaryDto;
import com.garbigo.auth.model.User;
import com.garbigo.auth.repository.UserRepository;
import com.garbigo.auth.service.SocialService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * The people directory for sibling services. The messenger uses it to find out who is calling, to search for people to
 * chat with, and to read the follow graph that statuses are shared along.
 *
 * Every call needs the caller's own bearer token, so a person only ever sees what any signed-in person can see.
 * Only active, verified, unarchived accounts are listed.
 */
@RestController
@RequestMapping("/directory")
public class DirectoryController {

    private static final int SEARCH_LIMIT = 30;
    private static final int LIST_LIMIT = 500;

    private final UserRepository userRepository;
    private final SocialService socialService;

    public DirectoryController(UserRepository userRepository, SocialService socialService) {
        this.userRepository = userRepository;
        this.socialService = socialService;
    }

    @GetMapping("/me")
    public ResponseEntity<DirectoryUserDto> me(@AuthenticationPrincipal User current) {
        if (current == null) {
            return ResponseEntity.status(401).build();
        }
        return ResponseEntity.ok(toDto(current));
    }

    @GetMapping("/users/{id}")
    public ResponseEntity<DirectoryUserDto> user(@PathVariable String id) {
        return userRepository.findById(id)
                .filter(DirectoryController::listable)
                .map(u -> ResponseEntity.ok(toDto(u)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/users")
    public List<DirectoryUserDto> users(@AuthenticationPrincipal User current) {
        return userRepository.findAll().stream()
                .filter(DirectoryController::listable)
                .filter(u -> current == null || !u.getId().equals(current.getId()))
                .limit(LIST_LIMIT)
                .map(DirectoryController::toDto)
                .toList();
    }

    @GetMapping("/search")
    public List<DirectoryUserDto> search(@RequestParam("query") String query, @AuthenticationPrincipal User current) {
        String keyword = query == null ? "" : query.trim();
        if (keyword.length() < 2) {
            return List.of();
        }
        return userRepository.searchUsers(escape(keyword)).stream()
                .filter(DirectoryController::listable)
                .filter(u -> current == null || !u.getId().equals(current.getId()))
                .limit(SEARCH_LIMIT)
                .map(DirectoryController::toDto)
                .toList();
    }

    /** The people the caller follows. */
    @GetMapping("/me/following")
    public List<DirectoryUserDto> following(@AuthenticationPrincipal User current) {
        return socialService.getFollowing(current.getId()).stream().map(DirectoryController::toDto).toList();
    }

    /** The people who follow the caller. */
    @GetMapping("/me/followers")
    public List<DirectoryUserDto> followers(@AuthenticationPrincipal User current) {
        return socialService.getFollowers(current.getId()).stream().map(DirectoryController::toDto).toList();
    }

    /** Whether the caller follows the target person. Answers {"following": true|false}. */
    @GetMapping("/follows/{targetId}")
    public Map<String, Boolean> follows(@PathVariable String targetId) {
        return Map.of("following", socialService.isFollowing(targetId).isFollowing());
    }

    private static boolean listable(User u) {
        return u != null && u.isActive() && u.isVerified() && !u.isArchived();
    }

    private static DirectoryUserDto toDto(User u) {
        String first = u.getFirstName();
        String last = u.getLastName();
        return new DirectoryUserDto(u.getId(), u.getDisplayUsername(), u.getEmail(), first, last,
                u.getProfilePictureUrl(), displayName(first, last, u.getDisplayUsername(), u.getEmail()),
                u.getRole() == null ? null : u.getRole().name());
    }

    private static DirectoryUserDto toDto(UserSummaryDto s) {
        return new DirectoryUserDto(s.getId(), s.getUsername(), s.getEmail(), s.getFirstName(), s.getLastName(),
                s.getProfilePictureUrl(), displayName(s.getFirstName(), s.getLastName(), s.getUsername(), s.getEmail()),
                s.getRole());
    }

    private static String displayName(String first, String last, String username, String email) {
        StringBuilder sb = new StringBuilder();
        if (first != null && !first.isBlank()) {
            sb.append(first.trim());
        }
        if (last != null && !last.isBlank()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(last.trim());
        }
        if (sb.length() > 0) {
            return sb.toString();
        }
        if (username != null && !username.isBlank()) {
            return username;
        }
        if (email != null && email.indexOf('@') > 0) {
            return email.substring(0, email.indexOf('@'));
        }
        return "Garbigo user";
    }

    /** Keeps the search text literal inside the regular expression the repository builds. */
    private static String escape(String s) {
        return s.replaceAll("([\\\\.\\[\\]{}()*+?^$|])", "\\\\$1");
    }
}
