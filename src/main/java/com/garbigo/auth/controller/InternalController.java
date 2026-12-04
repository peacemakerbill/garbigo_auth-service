package com.garbigo.auth.controller;

import com.garbigo.auth.dto.InternalUserDto;
import com.garbigo.auth.dto.LiveLocationPointDto;
import com.garbigo.auth.service.LiveLocationRedisService;
import com.garbigo.auth.service.UserService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/internal")
public class InternalController {

    private final UserService userService;
    private final LiveLocationRedisService liveLocationRedisService;

    public InternalController(UserService userService, LiveLocationRedisService liveLocationRedisService) {
        this.userService = userService;
        this.liveLocationRedisService = liveLocationRedisService;
    }

    @GetMapping("/users")
    public ResponseEntity<List<InternalUserDto>> getAllUsers() {
        return ResponseEntity.ok(userService.getAllUsersInternal());
    }

    /** Every live position, for the admin live map in collection-service. Internal key only. */
    @GetMapping("/live-locations")
    public ResponseEntity<List<LiveLocationPointDto>> getAllLiveLocations() {
        return ResponseEntity.ok(liveLocationRedisService.allLive());
    }
}
