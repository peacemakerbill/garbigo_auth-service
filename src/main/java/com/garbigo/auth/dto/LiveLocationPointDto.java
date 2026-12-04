package com.garbigo.auth.dto;

/** One shared position. ageSeconds is how long ago it was shared. */
public record LiveLocationPointDto(String userId, double latitude, double longitude, long ageSeconds) {
}
