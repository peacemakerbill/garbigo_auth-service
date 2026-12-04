package com.garbigo.auth.service;

import com.cloudinary.Cloudinary;
import com.garbigo.auth.dto.AdminOverviewDtos;
import com.garbigo.auth.dto.AdminUserDtos;
import com.garbigo.auth.dto.InternalUserDto;
import com.garbigo.auth.dto.ProfileUpdateDto;
import com.garbigo.auth.dto.ProfileUpdateRequest;
import com.garbigo.auth.dto.UserDto;
import com.garbigo.auth.enums.SecurityEventType;
import com.garbigo.auth.enums.SessionRevokeReason;
import com.garbigo.auth.exception.CustomException;
import com.garbigo.auth.enums.Role;
import com.garbigo.auth.model.User;
import com.garbigo.auth.model.SecurityEvent;
import com.garbigo.auth.model.UserSession;
import com.garbigo.auth.repository.SecurityEventRepository;
import com.garbigo.auth.repository.UserRepository;
import com.garbigo.auth.util.EmailAddresses;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ModelMapper modelMapper;
    private final AuthService authService;
    private final MongoTemplate mongoTemplate;
    private final AdminRoleService adminRoleService;
    private final SecurityAuditService audit;
    private final ProfilePictureService profilePictures;
    private final SessionService sessionService;
    private final SecurityEventRepository securityEvents;

    public UserService(UserRepository userRepository, Cloudinary cloudinary,
                       PasswordEncoder passwordEncoder, AuthService authService, ModelMapper modelMapper,
                       MongoTemplate mongoTemplate, AdminRoleService adminRoleService, SecurityAuditService audit,
                       ProfilePictureService profilePictures, SessionService sessionService,
                       SecurityEventRepository securityEvents) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authService = authService;
        this.modelMapper = modelMapper;
        this.mongoTemplate = mongoTemplate;
        this.adminRoleService = adminRoleService;
        this.audit = audit;
        this.profilePictures = profilePictures;
        this.sessionService = sessionService;
        this.securityEvents = securityEvents;
    }

    public UserDto getCurrentUserDto(String userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        return modelMapper.map(user, UserDto.class);
    }

    public UserDto updateProfile(ProfileUpdateDto dto) {
        User user = getCurrentUser();
        String previousEmail = user.getEmail();
        updateUserFields(user, dto);
        userRepository.save(user);
        finishEmailChange(user, previousEmail);
        return modelMapper.map(user, UserDto.class);
    }

    public UserDto updateProfile(ProfileUpdateRequest request) {
        User user = getCurrentUser();
        String previousEmail = user.getEmail();

        updateUserFields(user, request);

        if (request.getProfilePicture() != null && !request.getProfilePicture().isEmpty()) {
            try {
                String contentType = request.getProfilePicture().getContentType();
                if (contentType != null && !contentType.startsWith("image/")) {
                    throw new CustomException("Please upload an image file for your profile picture.");
                }

                if (profilePictures.available()) {
                    profilePictures.store(user, request.getProfilePicture());
                } else {
                    user.setProfilePictureUrl(authService.uploadProfilePicture(request.getProfilePicture()));
                }
            } catch (CustomException e) {
                throw e;
            } catch (Exception e) {
                throw new CustomException("We couldn't upload your profile picture. Please try again.");
            }
        }

        userRepository.save(user);
        finishEmailChange(user, previousEmail);
        return modelMapper.map(user, UserDto.class);
    }

    /** Sets the signed in person's cover photo from an uploaded image. */
    public UserDto updateCoverPhoto(org.springframework.web.multipart.MultipartFile file) {
        User user = getCurrentUser();
        if (file == null || file.isEmpty()) {
            throw new CustomException("Please choose a picture for your cover.");
        }
        String contentType = file.getContentType();
        if (contentType != null && !contentType.startsWith("image/")) {
            throw new CustomException("Please upload an image file for your cover photo.");
        }
        try {
            if (profilePictures.available()) {
                profilePictures.storeCover(user, file);
            } else {
                user.setCoverPhotoUrl(authService.uploadProfilePicture(file));
            }
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            throw new CustomException("We couldn't upload your cover photo. Please try again.");
        }
        userRepository.save(user);
        return modelMapper.map(user, UserDto.class);
    }

    /** Takes the cover photo off the signed in person's profile. */
    public UserDto removeCoverPhoto() {
        User user = getCurrentUser();
        profilePictures.removeCover(user);
        userRepository.save(user);
        return modelMapper.map(user, UserDto.class);
    }

    private void updateUserFields(User user, Object request) {
        if (request instanceof ProfileUpdateDto dto) {
            updateFromDto(user, dto);
        } else if (request instanceof ProfileUpdateRequest req) {
            updateFromRequest(user, req);
        }
    }

    private void updateFromDto(User user, ProfileUpdateDto dto) {
        applyEmailChange(user, dto.getEmail());

        if (dto.getPhoneNumber() != null && !dto.getPhoneNumber().trim().isEmpty()
                && !dto.getPhoneNumber().equals(user.getPhoneNumber())) {
            if (userRepository.findByPhoneNumber(dto.getPhoneNumber()).isPresent()) {
                throw new CustomException("This phone number is already used by another account.");
            }
            user.setPhoneNumber(dto.getPhoneNumber());
        }

        if (dto.getUsername() != null && !dto.getUsername().trim().isEmpty()
                && !dto.getUsername().equals(user.getDisplayUsername())) {
            if (!userRepository.findByDisplayUsername(dto.getUsername()).isEmpty()) {
                throw new CustomException("This username is already taken.");
            }
            user.setDisplayUsername(dto.getUsername());
        }

        if (dto.getFirstName() != null) user.setFirstName(dto.getFirstName());
        if (dto.getMiddleName() != null) user.setMiddleName(dto.getMiddleName());
        if (dto.getLastName() != null) user.setLastName(dto.getLastName());
        if (dto.getHomeAddress() != null) user.setHomeAddress(dto.getHomeAddress());
        if (dto.getWastePreferences() != null) user.setWastePreferences(dto.getWastePreferences());
        if (dto.getCollectionSchedule() != null) user.setCollectionSchedule(dto.getCollectionSchedule());
    }

    private void updateFromRequest(User user, ProfileUpdateRequest req) {
        applyEmailChange(user, req.getEmail());

        if (req.getPhoneNumber() != null && !req.getPhoneNumber().trim().isEmpty()
                && !req.getPhoneNumber().equals(user.getPhoneNumber())) {
            if (userRepository.findByPhoneNumber(req.getPhoneNumber()).isPresent()) {
                throw new CustomException("This phone number is already used by another account.");
            }
            user.setPhoneNumber(req.getPhoneNumber());
        }

        if (req.getUsername() != null && !req.getUsername().trim().isEmpty()
                && !req.getUsername().equals(user.getDisplayUsername())) {
            if (!userRepository.findByDisplayUsername(req.getUsername()).isEmpty()) {
                throw new CustomException("This username is already taken.");
            }
            user.setDisplayUsername(req.getUsername());
        }

        if (req.getFirstName() != null) user.setFirstName(req.getFirstName());
        if (req.getMiddleName() != null) user.setMiddleName(req.getMiddleName());
        if (req.getLastName() != null) user.setLastName(req.getLastName());
        if (req.getHomeAddress() != null) user.setHomeAddress(req.getHomeAddress());
        if (req.getWastePreferences() != null) user.setWastePreferences(req.getWastePreferences());
        if (req.getCollectionSchedule() != null) user.setCollectionSchedule(req.getCollectionSchedule());
    }

    public UserDto createUser(User user) {
        if (user.getEmail() != null && userRepository.findByEmail(user.getEmail()).isPresent()) {
            throw new CustomException("This email is already registered.");
        }
        if (user.getPhoneNumber() != null && !user.getPhoneNumber().trim().isEmpty()) {
            if (userRepository.findByPhoneNumber(user.getPhoneNumber()).isPresent()) {
                throw new CustomException("This phone number is already registered.");
            }
        }
        if (user.getDisplayUsername() != null && !user.getDisplayUsername().trim().isEmpty()) {
            if (!userRepository.findByDisplayUsername(user.getDisplayUsername()).isEmpty()) {
                throw new CustomException("This username is already taken.");
            }
        }

        if (user.getPassword() != null && !user.getPassword().isBlank()) {
            user.setPassword(passwordEncoder.encode(user.getPassword()));
        }

        userRepository.save(user);

        if (user.getRole() == Role.ADMIN) {
            audit.record(SecurityEventType.ADMIN_ROLE_CHANGED, user.getId(), getCurrentUser().getId(),
                    "An administrator account was created by another administrator");
        }
        return modelMapper.map(user, UserDto.class);
    }

    public UserDto updateUser(String id, User update) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        String previousEmail = user.getEmail();
        applyEmailChange(user, update.getEmail());

        if (update.getPhoneNumber() != null && !update.getPhoneNumber().equals(user.getPhoneNumber())) {
            if (userRepository.findByPhoneNumber(update.getPhoneNumber()).isPresent()) {
                throw new CustomException("This phone number is already used by another account.");
            }
            user.setPhoneNumber(update.getPhoneNumber());
        }

        if (update.getDisplayUsername() != null && !update.getDisplayUsername().equals(user.getDisplayUsername())) {
            if (!userRepository.findByDisplayUsername(update.getDisplayUsername()).isEmpty()) {
                throw new CustomException("This username is already taken.");
            }
            user.setDisplayUsername(update.getDisplayUsername());
        }

        if (update.getFirstName() != null) user.setFirstName(update.getFirstName());
        if (update.getMiddleName() != null) user.setMiddleName(update.getMiddleName());
        if (update.getLastName() != null) user.setLastName(update.getLastName());
        if (update.getHomeAddress() != null) user.setHomeAddress(update.getHomeAddress());

        userRepository.save(user);
        finishEmailChange(user, previousEmail);

        if (update.getRole() != null) {
            adminRoleService.changeRole(getCurrentUser(), user, update.getRole(), "ADMIN_USER_UPDATE");
        }
        return modelMapper.map(user, UserDto.class);
    }

    public void deleteUser(String id) {
        User userToDelete = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        User currentUser = getCurrentUser();

        if (userToDelete.getId().equals(currentUser.getId())) {
            throw new CustomException("You can't delete your own account.");
        }

        if (userToDelete.getRole() == Role.ADMIN) {
            long adminCount = userRepository.countByRole(Role.ADMIN);
            if (adminCount <= 1) {
                throw new CustomException("You can't remove the last admin account.");
            }
        }

        sessionService.revokeAll(id, SessionRevokeReason.REVOKED_BY_ADMIN);
        userRepository.deleteById(id);
        audit.record(SecurityEventType.USER_STATE_CHANGED, id, currentUser.getId(), "action=delete");
    }

    public void archiveUser(String id) {
        preventSelfModification(id, "archive");
        preventLastAdminModification(id, "archive");

        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        if (user.isArchived()) {
            throw new CustomException("This user is already archived.");
        }

        user.setArchived(true);
        userRepository.save(user);
        sessionService.revokeAll(id, SessionRevokeReason.REVOKED_BY_ADMIN);
        recordChange(user, "archive");
    }

    public void unarchiveUser(String id) {
        preventSelfModification(id, "unarchive");

        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        if (!user.isArchived()) {
            throw new CustomException("This user isn't archived.");
        }

        user.setArchived(false);
        userRepository.save(user);
        recordChange(user, "unarchive");
    }

    public void activateUser(String id) {
        preventSelfModification(id, "activate");

        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        if (user.isActive()) {
            throw new CustomException("This user is already active.");
        }

        user.setActive(true);
        userRepository.save(user);
        recordChange(user, "activate");
    }

    public void deactivateUser(String id) {
        preventSelfModification(id, "deactivate");
        preventLastAdminModification(id, "deactivate");

        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        if (!user.isActive()) {
            throw new CustomException("This user is already deactivated.");
        }

        user.setActive(false);
        userRepository.save(user);
        sessionService.revokeAll(id, SessionRevokeReason.REVOKED_BY_ADMIN);
        recordChange(user, "deactivate");
    }

    public void verifyUser(String id) {
        preventSelfModification(id, "verify");

        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        if (user.isVerified()) {
            throw new CustomException("This user is already verified.");
        }

        user.setVerified(true);
        userRepository.save(user);
        recordChange(user, "verify");
    }

    public void unverifyUser(String id) {
        preventSelfModification(id, "unverify");
        preventLastAdminModification(id, "unverify");

        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        if (!user.isVerified()) {
            throw new CustomException("This user isn't verified.");
        }

        user.setVerified(false);
        userRepository.save(user);
        sessionService.revokeAll(id, SessionRevokeReason.REVOKED_BY_ADMIN);
        recordChange(user, "unverify");
    }

    private void applyEmailChange(User user, String requested) {
        String email = EmailAddresses.normalize(requested);
        if (email == null || email.equalsIgnoreCase(user.getEmail())) {
            return;
        }
        boolean taken = userRepository.findAllByEmailIgnoreCase(email).stream()
                .anyMatch(other -> !other.getId().equals(user.getId()));
        if (taken) {
            throw new CustomException("This email is already used by another account.");
        }
        user.setEmail(email);
        user.setVerified(false);
    }

    private void finishEmailChange(User user, String previousEmail) {
        if (previousEmail != null && user.getEmail() != null && !previousEmail.equals(user.getEmail())) {
            authService.afterEmailChange(user, previousEmail);
        }
    }

    private void recordChange(User target, String action) {
        audit.record(SecurityEventType.USER_STATE_CHANGED, target.getId(), getCurrentUser().getId(), "action=" + action);
    }

    private static final int BULK_LIMIT = 200;

    /** Applies one action to many accounts. One account failing never stops the others. */
    public AdminUserDtos.BulkResult bulk(String action, List<String> ids) {
        if (action == null || action.isBlank()) {
            throw new CustomException("Choose what to do with the selected accounts.");
        }
        if (ids == null || ids.isEmpty()) {
            throw new CustomException("Select at least one account.");
        }
        List<String> unique = new ArrayList<>(new LinkedHashSet<>(ids));
        if (unique.size() > BULK_LIMIT) {
            throw new CustomException("Select at most " + BULK_LIMIT + " accounts at a time.");
        }
        String normalized = action.trim().toLowerCase();
        List<AdminUserDtos.BulkOutcome> outcomes = new ArrayList<>();
        int succeeded = 0;
        for (String id : unique) {
            try {
                switch (normalized) {
                    case "activate" -> activateUser(id);
                    case "deactivate" -> deactivateUser(id);
                    case "verify" -> verifyUser(id);
                    case "unverify" -> unverifyUser(id);
                    case "archive" -> archiveUser(id);
                    case "unarchive" -> unarchiveUser(id);
                    default -> throw new CustomException("That action isn't available.");
                }
                outcomes.add(new AdminUserDtos.BulkOutcome(id, true, "Done"));
                succeeded++;
            } catch (CustomException e) {
                outcomes.add(new AdminUserDtos.BulkOutcome(id, false, e.getMessage()));
            }
        }
        return new AdminUserDtos.BulkResult(normalized, succeeded, outcomes.size() - succeeded, outcomes);
    }

    /** The account with its live sessions and the latest security events about it. */
    public AdminUserDtos.UserDetail getUserDetail(String id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));
        List<UserSession> live = sessionService.listActive(id);
        List<AdminUserDtos.SessionInfo> sessions = live.stream()
                .limit(10)
                .map(s -> new AdminUserDtos.SessionInfo(s.getId(), s.getDeviceLabel(), s.getIp(), s.getLocation(),
                        s.getSignInMethod(), s.getCreatedAt(), s.getLastSeenAt()))
                .collect(Collectors.toList());
        List<AdminOverviewDtos.RecentEvent> events = securityEvents
                .findByUserId(id, PageRequest.of(0, 15, Sort.by(Sort.Direction.DESC, "occurredAt")))
                .getContent().stream()
                .map(this::toRecentEvent)
                .collect(Collectors.toList());
        return new AdminUserDtos.UserDetail(modelMapper.map(user, UserDto.class), live.size(),
                live.isEmpty() ? null : live.get(0).getLastSeenAt(), sessions, events);
    }

    private AdminOverviewDtos.RecentEvent toRecentEvent(SecurityEvent e) {
        return new AdminOverviewDtos.RecentEvent(e.getId(), e.getType() == null ? null : e.getType().name(),
                e.getUserId(), e.getActorId(), e.getIp(), e.getDetail(), e.getOccurredAt());
    }

    private void preventSelfModification(String targetId, String action) {
        User current = getCurrentUser();
        if (current.getId().equals(targetId)) {
            throw new CustomException("You can't " + action + " your own account.");
        }
    }

    private void preventLastAdminModification(String targetId, String action) {
        User targetUser = userRepository.findById(targetId)
                .orElseThrow(() -> new CustomException("We couldn't find that user."));

        if (targetUser.getRole() == Role.ADMIN) {
            long adminCount = userRepository.countByRole(Role.ADMIN);
            if (adminCount <= 1) {
                throw new CustomException("You can't " + action + " the last admin account.");
            }
        }
    }

    private User getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new CustomException("Please sign in to continue.");
        }
        return (User) authentication.getPrincipal();
    }

    public List<UserDto> getAllUsers(String search, Role role, Boolean verified, Boolean active, Boolean archived) {
        List<Criteria> criteriaList = new ArrayList<>();

        if (search != null && !search.isBlank()) {
            // Every word has to match something, so "jane doe" finds Jane Doe but not every Jane.
            for (String word : search.trim().split("\\s+")) {
                String pattern = Pattern.quote(word);
                criteriaList.add(new Criteria().orOperator(
                        Criteria.where("email").regex(pattern, "i"),
                        Criteria.where("username").regex(pattern, "i"),
                        Criteria.where("phoneNumber").regex(pattern, "i"),
                        Criteria.where("firstName").regex(pattern, "i"),
                        Criteria.where("middleName").regex(pattern, "i"),
                        Criteria.where("lastName").regex(pattern, "i")
                ));
            }
        }
        if (role != null) {
            criteriaList.add(Criteria.where("role").is(role));
        }
        if (verified != null) {
            criteriaList.add(Criteria.where("verified").is(verified));
        }
        if (active != null) {
            criteriaList.add(Criteria.where("active").is(active));
        }
        if (archived != null) {
            criteriaList.add(Criteria.where("archived").is(archived));
        }

        Query query = new Query();
        if (!criteriaList.isEmpty()) {
            query.addCriteria(new Criteria().andOperator(criteriaList.toArray(new Criteria[0])));
        }
        query.with(Sort.by(Sort.Direction.DESC, "createdAt"));

        return mongoTemplate.find(query, User.class).stream()
                .map(u -> modelMapper.map(u, UserDto.class))
                .collect(Collectors.toList());
    }

    public List<InternalUserDto> getAllUsersInternal() {
        return userRepository.findAll().stream()
                .map(this::toInternalDto)
                .collect(Collectors.toList());
    }

    private InternalUserDto toInternalDto(User user) {
        return new InternalUserDto(
                user.getId(),
                user.getDisplayUsername(),
                user.getFirstName(),
                user.getMiddleName(),
                user.getLastName(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getHomeAddress(),
                user.getProfilePictureUrl(),
                user.getRole(),
                user.getWastePreferences(),
                user.getCollectionSchedule(),
                user.isVerified(),
                user.isActive(),
                user.isArchived(),
                user.getFollowers(),
                user.getLikes(),
                user.getReviews(),
                user.getLiveLocations(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}