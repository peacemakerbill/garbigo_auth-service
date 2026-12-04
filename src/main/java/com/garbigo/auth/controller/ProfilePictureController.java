package com.garbigo.auth.controller;

import com.garbigo.auth.service.ProfilePictureService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * Serves profile pictures from the configured storage. Public, because pictures appear next to names in chats and lists
 * of other services. The address ends in a random token that changes with every new picture, so it cannot be guessed and
 * an old address stops working when the picture is replaced.
 */
@RestController
public class ProfilePictureController {

    private final ProfilePictureService pictures;

    public ProfilePictureController(ProfilePictureService pictures) {
        this.pictures = pictures;
    }

    @GetMapping("/media/profile/{userId}/{fileName}")
    public ResponseEntity<byte[]> picture(@PathVariable String userId, @PathVariable String fileName) {
        byte[] bytes = pictures.open(userId, fileName);
        if (bytes == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .body(bytes);
    }
}
