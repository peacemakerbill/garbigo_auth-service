package com.garbigo.auth.model;

import lombok.Data;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Data
@Document(collection = "likes")
@CompoundIndex(name = "like_idx", def = "{'userId': 1, 'targetId': 1, 'targetType': 1}", unique = true)
public class Like {
    private String id;
    private String userId;
    private String targetId;
    private String targetType;   // "USER", "COLLECTOR", etc.

    @CreatedDate
    private LocalDateTime createdAt;
}