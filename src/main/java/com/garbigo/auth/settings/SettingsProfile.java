package com.garbigo.auth.settings;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * What is particular to this service: its name, the settings that only change after a restart because a bean builds
 * something from them once, and its feature switches. The restart list is worked out from the source: a value read in a
 * configuration class, in a constructor or in a start-up method belongs there.
 */
@Component
public class SettingsProfile {

    public String id() {
        return "auth";
    }

    public String name() {
        return "Auth service";
    }

    /** Settings read once at start-up. */
    public Set<String> restartKeys() {
        return Set.of("cloudinary.api-key", "cloudinary.api-secret", "cloudinary.cloud-name", "collector-application.max-file-mb", "collector-application.reapply-cooldown-days", "rabbitmq.queue.user-created", "spring.data.redis.host", "spring.data.redis.port");
    }

    /** Settings shown but not changeable here. */
    public Set<String> lockedKeys() {
        return Set.of();
    }

    /** Feature switches. */
    public List<SettingDef> extras() {
        return List.of(SettingDef.feature("feature.signup", "Sign up", "People can create new accounts."),
                SettingDef.feature("feature.social-login", "Google, Facebook and GitHub sign in", "People can sign in with a social account."));
    }

    /** The requests each feature switch stops. */
    public List<SettingsCatalog.FeatureRoute> routes() {
        return List.of(new SettingsCatalog.FeatureRoute("POST", "=/auth/signup", "feature.signup", "Sign up is switched off for now. Please try again later."),
                new SettingsCatalog.FeatureRoute("POST", "/auth/social", "feature.social-login", "Social sign in is switched off for now. Use your email and password."));
    }
}
