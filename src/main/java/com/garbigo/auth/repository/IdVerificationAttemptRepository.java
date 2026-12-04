package com.garbigo.auth.repository;

import com.garbigo.auth.model.IdVerificationAttempt;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;

public interface IdVerificationAttemptRepository extends MongoRepository<IdVerificationAttempt, String> {

    long countByUserIdAndAtAfter(String userId, Instant since);
}
