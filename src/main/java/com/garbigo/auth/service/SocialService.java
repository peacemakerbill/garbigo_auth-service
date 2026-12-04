package com.garbigo.auth.service;

import com.garbigo.auth.dto.*;
import com.garbigo.auth.exception.CustomException;
import com.garbigo.auth.model.Follow;
import com.garbigo.auth.model.Like;
import com.garbigo.auth.model.LiveLocation;
import com.garbigo.auth.model.Review;
import com.garbigo.auth.model.User;
import com.garbigo.auth.repository.FollowRepository;
import com.garbigo.auth.repository.LikeRepository;
import com.garbigo.auth.repository.ReviewRepository;
import com.garbigo.auth.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SocialService {

    private final FollowRepository followRepository;
    private final LikeRepository likeRepository;
    private final ReviewRepository reviewRepository;
    private final UserRepository userRepository;
    private final LiveLocationRedisService liveLocationRedisService;

    public SocialService(FollowRepository followRepository,
                         LikeRepository likeRepository,
                         ReviewRepository reviewRepository,
                         UserRepository userRepository,
                         LiveLocationRedisService liveLocationRedisService) {
        this.followRepository = followRepository;
        this.likeRepository = likeRepository;
        this.reviewRepository = reviewRepository;
        this.userRepository = userRepository;
        this.liveLocationRedisService = liveLocationRedisService;
    }

    private User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new CustomException("No authenticated user");
        }
        return (User) authentication.getPrincipal();
    }

    private static final int MAX_COMMENT_LENGTH = 1000;
    private static final int MAX_TYPE_LENGTH = 30;

    private String normalizeType(String targetType) {
        if (targetType == null || targetType.isBlank()) {
            return "USER";
        }
        String type = targetType.trim().toUpperCase();
        if (type.length() > MAX_TYPE_LENGTH || !type.matches("[A-Z_]+")) {
            throw new CustomException("That target type is not valid.");
        }
        return type;
    }

    private String requireTargetId(String targetId) {
        if (targetId == null || targetId.isBlank()) {
            throw new CustomException("Please tell us who or what you want to do this with.");
        }
        return targetId.trim();
    }

    private void requireAvailableUser(String userId) {
        User target = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException("User not found"));
        if (target.isArchived() || !target.isActive()) {
            throw new CustomException("This user is not available right now.");
        }
    }

    private String cleanComment(String comment) {
        if (comment == null) {
            return null;
        }
        String trimmed = comment.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_COMMENT_LENGTH) {
            throw new CustomException("Your comment is too long. Please keep it under " + MAX_COMMENT_LENGTH
                    + " characters.");
        }
        return trimmed;
    }

    private void requireValidRating(int rating) {
        if (rating < 1 || rating > 5) {
            throw new CustomException("Rating must be between 1 and 5");
        }
    }

    // ====================== PROFILE SUMMARY (Custom Format) ======================
    public UserSummaryDto getUserProfileSummary(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException("User not found"));

        String fullName = buildFullName(user);

        // Fetch live location from Redis
        LiveLocation liveLocation = liveLocationRedisService.getCurrentLocation(userId);
        CurrentLocationDto currentLocationDto = null;

        if (liveLocation != null) {
            currentLocationDto = new CurrentLocationDto(
                    user.getId(),
                    liveLocation.getLatitude(),
                    liveLocation.getLongitude(),
                    liveLocation.getTimestamp() != null ? liveLocation.getTimestamp() : Instant.now()
            );
        }

        return new UserSummaryDto(
                user.getId(),
                user.getDisplayUsername(),
                user.getFirstName(),
                user.getMiddleName(),
                user.getLastName(),
                fullName,
                user.getProfilePictureUrl(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getRole() != null ? user.getRole().name() : "CLIENT",
                user.isActive(),
                currentLocationDto,
                user.getCoverPhotoUrl()
        );
    }

    private String buildFullName(User user) {
        StringBuilder sb = new StringBuilder();
        if (user.getFirstName() != null) sb.append(user.getFirstName().trim());
        if (user.getMiddleName() != null) sb.append(" ").append(user.getMiddleName().trim());
        if (user.getLastName() != null) sb.append(" ").append(user.getLastName().trim());
        return sb.toString().trim();
    }

    // ====================== FOLLOW ======================
    public void follow(String targetUserId) {
        User current = getCurrentUser();
        targetUserId = requireTargetId(targetUserId);

        if (current.getId().equals(targetUserId)) {
            throw new CustomException("You cannot follow yourself");
        }

        requireAvailableUser(targetUserId);

        boolean alreadyFollowing = followRepository.findByUserIdAndFollowerId(targetUserId, current.getId()).isPresent();

        if (alreadyFollowing) {
            throw new CustomException("You are already following this user");
        }

        Follow follow = new Follow();
        follow.setUserId(targetUserId);
        follow.setFollowerId(current.getId());
        followRepository.save(follow);
    }

    public void unfollow(String targetUserId) {
        User current = getCurrentUser();

        boolean isFollowing = followRepository.findByUserIdAndFollowerId(targetUserId, current.getId()).isPresent();

        if (!isFollowing) {
            throw new CustomException("You are not following this user");
        }

        followRepository.deleteByUserIdAndFollowerId(targetUserId, current.getId());
    }

    public List<UserSummaryDto> getFollowers(String userId) {
        List<String> followerIds = followRepository.findByUserId(userId)
                .stream().map(Follow::getFollowerId).collect(Collectors.toList());
        return getUserSummaries(followerIds);
    }

    public List<UserSummaryDto> getFollowing(String userId) {
        List<String> followingIds = followRepository.findByFollowerId(userId)
                .stream().map(Follow::getUserId).collect(Collectors.toList());
        return getUserSummaries(followingIds);
    }

    public FollowCheckDto isFollowing(String targetUserId) {
        User current = getCurrentUser();
        boolean following = followRepository.findByUserIdAndFollowerId(targetUserId, current.getId()).isPresent();
        return new FollowCheckDto(following);
    }

    // ====================== LIKE ======================
    public void like(String targetId, String targetType) {
        User current = getCurrentUser();
        targetId = requireTargetId(targetId);
        String type = normalizeType(targetType);

        if ("USER".equals(type)) {
            if (current.getId().equals(targetId)) {
                throw new CustomException("You cannot like yourself");
            }
            requireAvailableUser(targetId);
        }

        boolean alreadyLiked = likeRepository.findByUserIdAndTargetIdAndTargetType(
                current.getId(), targetId, type).isPresent();

        if (alreadyLiked) {
            throw new CustomException("You have already liked this " + type.toLowerCase());
        }

        Like like = new Like();
        like.setUserId(current.getId());
        like.setTargetId(targetId);
        like.setTargetType(type);
        likeRepository.save(like);
    }

    public void unlike(String targetId, String targetType) {
        User current = getCurrentUser();
        targetId = requireTargetId(targetId);
        String type = normalizeType(targetType);

        boolean liked = likeRepository.findByUserIdAndTargetIdAndTargetType(
                current.getId(), targetId, type).isPresent();

        if (!liked) {
            throw new CustomException("You have not liked this " + type.toLowerCase());
        }

        likeRepository.deleteByUserIdAndTargetIdAndTargetType(
                current.getId(), targetId, type);
    }

    public LikeCheckDto isLiked(String targetId, String targetType) {
        User current = getCurrentUser();
        boolean liked = likeRepository.findByUserIdAndTargetIdAndTargetType(
                current.getId(), requireTargetId(targetId), normalizeType(targetType))
                .isPresent();
        return new LikeCheckDto(liked);
    }

    public List<UserSummaryDto> getUsersILiked() {
        User current = getCurrentUser();

        List<String> likedIds = likeRepository.findByUserIdAndTargetType(current.getId(), "USER")
                .stream()
                .sorted(java.util.Comparator.comparing(Like::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .map(Like::getTargetId)
                .collect(Collectors.toList());

        return getUserSummaries(likedIds);
    }

    public List<UserSummaryDto> getUsersWhoLiked(String targetId, String targetType) {
        String type = normalizeType(targetType);

        List<String> likerIds = likeRepository.findByTargetIdAndTargetType(targetId, type)
                .stream()
                .map(Like::getUserId)
                .collect(Collectors.toList());

        return getUserSummaries(likerIds);
    }

    // ====================== REVIEW ======================
    public void addReview(String targetId, String targetType, SocialActionRequest request) {
        User current = getCurrentUser();
        targetId = requireTargetId(targetId);
        String type = normalizeType(targetType);

        if ("USER".equals(type)) {
            if (current.getId().equals(targetId)) {
                throw new CustomException("You cannot review yourself");
            }
            requireAvailableUser(targetId);
        }

        requireValidRating(request.getRating());
        String comment = cleanComment(request.getComment());

        final String finalTargetId = targetId;
        boolean alreadyReviewed = reviewRepository.findByTargetIdAndTargetType(finalTargetId, type).stream()
                .anyMatch(r -> current.getId().equals(r.getUserId()));
        if (alreadyReviewed) {
            throw new CustomException("You have already reviewed this " + type.toLowerCase()
                    + ". You can edit your existing review instead.");
        }

        Review review = new Review();
        review.setUserId(current.getId());
        review.setTargetId(finalTargetId);
        review.setTargetType(type);
        review.setRating(request.getRating());
        review.setComment(comment);
        reviewRepository.save(review);
    }

    public void updateReview(String reviewId, ReviewUpdateRequest request) {
        User current = getCurrentUser();
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new CustomException("Review not found"));

        if (!review.getUserId().equals(current.getId())) {
            throw new CustomException("You can only edit your own review");
        }

        requireValidRating(request.getRating());

        review.setRating(request.getRating());
        review.setComment(cleanComment(request.getComment()));
        reviewRepository.save(review);
    }

    public void deleteReview(String reviewId) {
        User current = getCurrentUser();
        Review review = reviewRepository.findById(reviewId)
                .orElseThrow(() -> new CustomException("Review not found"));

        if (!review.getUserId().equals(current.getId())) {
            throw new CustomException("You can only delete your own review");
        }

        reviewRepository.deleteById(reviewId);
    }

    public List<ReviewResponseDto> getReviews(String targetId, String targetType) {
        List<Review> reviews = reviewRepository.findByTargetIdAndTargetType(
                requireTargetId(targetId), normalizeType(targetType));

        if (reviews.isEmpty()) {
            return List.of();
        }

        List<String> reviewerIds = reviews.stream()
                .map(Review::getUserId)
                .distinct()
                .collect(Collectors.toList());

        Map<String, User> userMap = userRepository.findAllById(reviewerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        return reviews.stream()
                .map(r -> {
                    User reviewer = userMap.get(r.getUserId());
                    String fullName = reviewer != null
                            ? reviewer.getFirstName() + " " + (reviewer.getLastName() != null ? reviewer.getLastName() : "")
                            : "Unknown User";

                    return new ReviewResponseDto(
                            r.getId(),
                            r.getUserId(),
                            fullName.trim(),
                            reviewer != null ? reviewer.getProfilePictureUrl() : null,
                            r.getRating(),
                            r.getComment(),
                            r.getCreatedAt()
                    );
                })
                .collect(Collectors.toList());
    }

    public List<UserSummaryDto> getUsersWhoReviewed(String targetId, String targetType) {
        String type = normalizeType(targetType);

        List<String> reviewerIds = reviewRepository.findByTargetIdAndTargetType(targetId, type)
                .stream()
                .map(Review::getUserId)
                .distinct()
                .collect(Collectors.toList());

        return getUserSummaries(reviewerIds);
    }

    // ====================== HELPER ======================
    private List<UserSummaryDto> getUserSummaries(List<String> userIds) {
        if (userIds.isEmpty()) return List.of();

        Map<String, User> userMap = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        return userIds.stream()
                .map(id -> {
                    User u = userMap.get(id);
                    if (u == null) {
                        return new UserSummaryDto(id, null, null, null, null, null, null, null, null, "CLIENT", true, null);
                    }
                    String fullName = buildFullName(u);
                    return new UserSummaryDto(
                            u.getId(),
                            u.getDisplayUsername(),
                            u.getFirstName(),
                            u.getMiddleName(),
                            u.getLastName(),
                            fullName,
                            u.getProfilePictureUrl(),
                            u.getEmail(),
                            u.getPhoneNumber(),
                            u.getRole() != null ? u.getRole().name() : "CLIENT",
                            u.isActive(),
                            null,  // No live location in list summaries
                            u.getCoverPhotoUrl()
                    );
                })
                .collect(Collectors.toList());
    }

    // ====================== STATS ======================
    public SocialStatsDto getUserStats(String userId) {
        long followers = followRepository.countByUserId(userId);
        long following = followRepository.countByFollowerId(userId);
        long likes = likeRepository.countByTargetIdAndTargetType(userId, "USER");

        Double avgRating = reviewRepository.getAverageRatingByTargetIdAndTargetType(userId, "USER");

        return new SocialStatsDto(
                followers,
                following,
                likes,
                avgRating != null ? avgRating : 0.0
        );
    }
}