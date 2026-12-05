package com.garbigo.auth.service;

import com.garbigo.auth.dto.LiveLocationPointDto;
import com.garbigo.auth.model.LiveLocation;
import com.garbigo.auth.util.LogSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Service
public class LiveLocationRedisService {

    private static final Logger log = LoggerFactory.getLogger(LiveLocationRedisService.class);

    private final RedisTemplate<String, Object> redisTemplate;
    private static final String LIVE_LOCATION_PREFIX = "live:location:";
    private static final Duration TTL = Duration.ofHours(2);

    public LiveLocationRedisService(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void updateLiveLocation(String userId, double latitude, double longitude) {
        LiveLocation location = new LiveLocation();
        location.setUserId(userId);
        location.setLatitude(latitude);
        location.setLongitude(longitude);
        // We intentionally don't set id and timestamp here for Redis

        String key = LIVE_LOCATION_PREFIX + userId;
        log.trace("Saving live location, key {}", key);

        redisTemplate.opsForValue().set(key, location, TTL);
    }

    public LiveLocation getCurrentLocation(String userId) {
        String key = LIVE_LOCATION_PREFIX + userId;
        log.trace("Reading live location, key {}", key);

        Object obj = redisTemplate.opsForValue().get(key);

        if (obj == null) {
            log.trace("No live location stored for key {}", key);
            return null;
        }

        if (obj instanceof Map) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> map = (Map<String, Object>) obj;

                LiveLocation location = new LiveLocation();
                location.setUserId((String) map.get("userId"));
                
                Object lat = map.get("latitude");
                Object lng = map.get("longitude");

                if (lat != null) location.setLatitude(Double.parseDouble(lat.toString()));
                if (lng != null) location.setLongitude(Double.parseDouble(lng.toString()));

                // Set current timestamp for display
                location.setTimestamp(java.time.Instant.now());

                log.trace("Live location restored for key {}", key);
                return location;

            } catch (Exception e) {
                LogSupport.problem(log, "Live location for key " + key + " could not be read and is ignored", e);
                return null;
            }
        }

        if (obj instanceof LiveLocation) {
            return (LiveLocation) obj;
        }

        return null;
    }

    /**
     * Every live position at once, for the admin live map (GET /internal/live-locations). The age is the two hour
     * lifetime minus what is left of the key, because the stored timestamp cannot be trusted. Reads quietly, since
     * the map asks every few seconds.
     */
    public List<LiveLocationPointDto> allLive() {
        List<LiveLocationPointDto> points = new ArrayList<>();
        Set<String> keys = redisTemplate.keys(LIVE_LOCATION_PREFIX + "*");
        if (keys == null) {
            return points;
        }
        for (String key : keys) {
            Object obj = redisTemplate.opsForValue().get(key);
            Double[] position = positionOf(obj);
            if (position == null) {
                continue;
            }
            Long left = redisTemplate.getExpire(key, TimeUnit.SECONDS);
            long age = left == null || left < 0 ? 0 : Math.max(0, TTL.toSeconds() - left);
            points.add(new LiveLocationPointDto(key.substring(LIVE_LOCATION_PREFIX.length()), position[0], position[1], age));
        }
        return points;
    }

    private static Double[] positionOf(Object obj) {
        try {
            if (obj instanceof LiveLocation location) {
                return new Double[] {location.getLatitude(), location.getLongitude()};
            }
            if (obj instanceof Map<?, ?> map && map.get("latitude") != null && map.get("longitude") != null) {
                return new Double[] {
                        Double.parseDouble(map.get("latitude").toString()),
                        Double.parseDouble(map.get("longitude").toString())};
            }
        } catch (NumberFormatException ignored) {
            // A damaged entry is skipped rather than failing the whole map.
        }
        return null;
    }
}
