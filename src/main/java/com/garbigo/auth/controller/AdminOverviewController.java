package com.garbigo.auth.controller;

import com.garbigo.auth.dto.AdminOverviewDtos.SecuritySummary;
import com.garbigo.auth.dto.AdminOverviewDtos.UsersOverview;
import com.garbigo.auth.service.AdminOverviewService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read only numbers for the admin command centre in the app. Both paths sit under routes that SecurityConfig already
 * limits to the ADMIN role (/users/** and /security/admin/**).
 */
@RestController
public class AdminOverviewController {

    private final AdminOverviewService overview;

    public AdminOverviewController(AdminOverviewService overview) {
        this.overview = overview;
    }

    @GetMapping("/users/admin/overview")
    public ResponseEntity<UsersOverview> users() {
        return ResponseEntity.ok(overview.users());
    }

    @GetMapping("/security/admin/summary")
    public ResponseEntity<SecuritySummary> security() {
        return ResponseEntity.ok(overview.security());
    }
}
