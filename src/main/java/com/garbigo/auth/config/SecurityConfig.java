package com.garbigo.auth.config;

import com.garbigo.auth.security.InternalApiKeyFilter;
import com.garbigo.auth.security.JwtFilter;
import com.garbigo.auth.security.UserDetailsServiceImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.multipart.MultipartResolver;
import org.springframework.web.multipart.support.StandardServletMultipartResolver;

import java.util.List;

@Configuration
public class SecurityConfig {

    private final JwtFilter jwtFilter;
    private final InternalApiKeyFilter internalApiKeyFilter;

    public SecurityConfig(JwtFilter jwtFilter, InternalApiKeyFilter internalApiKeyFilter,
                           UserDetailsServiceImpl userDetailsService) {
        this.jwtFilter = jwtFilter;
        this.internalApiKeyFilter = internalApiKeyFilter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    /**
     * FIX FOR MULTIPART UPLOADS
     */
    @Bean
    MultipartResolver multipartResolver() {
        return new StandardServletMultipartResolver();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // === PUBLIC ENDPOINTS ===
                .requestMatchers(
                    "/",
                    "/health",
                    "/console",
                    "/console/",
                    "/console/**",
                    "/auth/signup",
                    "/auth/signin",
                    "/auth/verify",
                    "/auth/reset-password/request",
                    "/auth/reset-password/confirm",
                    "/auth/resend-verification",
                    "/auth/social/google",
                    "/auth/social/facebook",
                    "/auth/social/github"
                ).permitAll()

                // Profile pictures are shown next to names in other services, so they are public. The address holds a random token.
                .requestMatchers(HttpMethod.GET, "/media/profile/*/*").permitAll()

                // Account security: owner links from emails work without a sign-in
                .requestMatchers(HttpMethod.POST, "/security/actions/inspect", "/security/actions/report-unauthorized")
                    .permitAll()

                // Collectors search (for clients)
                .requestMatchers(HttpMethod.GET, "/users/collectors", "/users/collectors/**").authenticated()

                // Allow preflight CORS requests
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                // Public monitoring & docs
                .requestMatchers(
                    "/actuator/**",
                    "/swagger-ui/**",
                    "/v3/api-docs/**",
                    "/favicon.ico"
                ).permitAll()

                // ====================== USER PROFILE ENDPOINTS ======================
                .requestMatchers(HttpMethod.GET, "/users/profile").authenticated()
                .requestMatchers(HttpMethod.PUT, "/users/profile").authenticated()           // JSON Profile Update
                .requestMatchers(HttpMethod.PUT, "/users/profile/picture").authenticated() // Profile Picture Upload
                .requestMatchers(HttpMethod.PUT, "/users/profile/cover-photo").authenticated()    // Cover Photo Upload
                .requestMatchers(HttpMethod.DELETE, "/users/profile/cover-photo").authenticated() // Cover Photo Remove

                // Live Location
                .requestMatchers("/users/live-location/**").authenticated()

                // ====================== COLLECTOR APPLICATIONS ======================
                .requestMatchers("/collector-applications/options", "/collector-applications/requirements").authenticated()
                .requestMatchers("/collector-applications/me", "/collector-applications/me/**").authenticated()
                .requestMatchers(HttpMethod.POST, "/collector-applications/*/promote").hasAnyRole("ADMIN", "OPERATIONS", "FINANCE")
                .requestMatchers("/collector-applications", "/collector-applications/**")
                    .hasAnyRole("ADMIN", "OPERATIONS", "FINANCE", "SUPPORT")

                // ====================== ACCOUNT SECURITY ======================
                .requestMatchers("/security/admin/**").hasRole("ADMIN")
                .requestMatchers("/security/**").authenticated()

                // ====================== ADMIN ONLY (MUST BE AFTER USER RULES) ======================
                .requestMatchers("/users/**").hasRole("ADMIN")

                // The admin gateway: settings of every service and the mail test. Administrators only.
                .requestMatchers("/admin/**").hasRole("ADMIN")

                // ====================== INTERNAL SERVICE-TO-SERVICE ======================
                // Gated purely on ROLE_INTERNAL, granted only by InternalApiKeyFilter when a
                // valid X-Internal-Api-Key header is present - never satisfied by a user's
                // own JWT, regardless of that user's role.
                .requestMatchers("/internal/**").hasRole("INTERNAL")

                // Catch-all
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(internalApiKeyFilter, JwtFilter.class);

        return http.build();
    }

    // CORS Configuration
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
