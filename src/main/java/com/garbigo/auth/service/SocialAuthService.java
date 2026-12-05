package com.garbigo.auth.service;

import com.garbigo.auth.dto.SignInResult;
import com.garbigo.auth.enums.SignInMethod;
import com.garbigo.auth.model.User;
import com.garbigo.auth.security.ClientContext;
import com.garbigo.auth.util.EmailAddresses;
import com.garbigo.auth.util.LogSupport;
import com.garbigo.auth.dto.SocialLoginRequest;
import com.garbigo.auth.exception.CustomException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class SocialAuthService {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT =
            new ParameterizedTypeReference<>() {};

    private static final ParameterizedTypeReference<List<Map<String, Object>>> JSON_ARRAY =
            new ParameterizedTypeReference<>() {};

    private static final Logger log = LoggerFactory.getLogger(SocialAuthService.class);

    private final SocialAccountLinker linker;
    private final AuthService authService;
    private final RestClient restClient = RestClient.create();

    @Value("${google.client-id:}")
    private String googleClientId;

    @Value("${google.client-secret:}")
    private String googleClientSecret;

    @Value("${facebook.app-id:}")
    private String facebookAppId;

    @Value("${facebook.app-secret:}")
    private String facebookAppSecret;

    @Value("${github.client-id:}")
    private String githubClientId;

    @Value("${github.client-secret:}")
    private String githubClientSecret;

    public SocialAuthService(SocialAccountLinker linker, AuthService authService) {
        this.linker = linker;
        this.authService = authService;
    }

    public SignInResult googleLogin(SocialLoginRequest request, ClientContext ctx) {
        requireConfigured(googleClientId, "Google", "GOOGLE_CLIENT_ID");
        try {
            String idTokenText = request.getToken();
            if (hasText(request.getRedirectUri())) {
                idTokenText = exchangeGoogleCodeForIdToken(request.getToken(), request.getRedirectUri().trim());
            }

            GoogleIdTokenVerifier verifier = new GoogleIdTokenVerifier.Builder(
                    new NetHttpTransport(), new GsonFactory())
                    .setAudience(Collections.singletonList(googleClientId.trim()))
                    .build();

            GoogleIdToken idToken = verifier.verify(idTokenText);
            if (idToken == null) {
                log.warn("Google sign-in: the ID token failed verification (bad signature, expired, wrong token "
                        + "type, or the audience does not match GOOGLE_CLIENT_ID)");
                throw new CustomException("We couldn't verify your Google account. Please try signing in again.");
            }

            GoogleIdToken.Payload payload = idToken.getPayload();
            String email = EmailAddresses.normalize(payload.getEmail());
            if (email == null) {
                throw new CustomException("Your Google account didn't share an email address. "
                        + "Please sign up with email instead.");
            }
            String name = (String) payload.get("name");
            boolean confirmed = Boolean.TRUE.equals(payload.getEmailVerified());

            return complete(new SocialAccountLinker.Identity(email, name != null ? name : "Google User", null,
                    confirmed, SignInMethod.GOOGLE), ctx);
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            throw providerFailure("Google", e);
        }
    }

    public SignInResult facebookLogin(SocialLoginRequest request, ClientContext ctx) {
        requireConfigured(facebookAppId, "Facebook", "FACEBOOK_APP_ID");
        requireConfigured(facebookAppSecret, "Facebook", "FACEBOOK_APP_SECRET");
        try {
            String userToken = request.getToken();
            if (hasText(request.getRedirectUri())) {
                userToken = exchangeFacebookCodeForToken(request.getToken(), request.getRedirectUri().trim());
            }
            String appAccessToken = facebookAppId.trim() + "|" + facebookAppSecret.trim();

            Map<String, Object> response = facebookGet("https://graph.facebook.com/debug_token"
                    + "?input_token=" + formEncode(userToken)
                    + "&access_token=" + formEncode(appAccessToken));

            @SuppressWarnings("unchecked")
            Map<String, Object> data = response != null ? (Map<String, Object>) response.get("data") : null;

            if (data == null || !Boolean.TRUE.equals(data.get("is_valid"))) {
                throw new CustomException("We couldn't verify your Facebook account. Please try signing in again.");
            }

            if (!facebookAppId.trim().equals(String.valueOf(data.get("app_id")))) {
                log.warn("Facebook sign-in: the token was issued for a different app");
                throw new CustomException("We couldn't verify your Facebook account. Please try signing in again.");
            }

            String userId = (String) data.get("user_id");
            Map<String, Object> userInfo = facebookGet("https://graph.facebook.com/" + formEncode(userId)
                    + "?fields=id,name,email&access_token=" + formEncode(userToken));
            if (userInfo == null) {
                throw new CustomException("We couldn't retrieve your Facebook profile. Please try again.");
            }

            String email = EmailAddresses.normalize((String) userInfo.get("email"));
            String name = (String) userInfo.get("name");

            if (email == null) {
                throw new CustomException("Your Facebook account didn't share an email address. Please add "
                        + "an email to your Facebook account and allow email access, or sign up with email instead.");
            }

            return complete(new SocialAccountLinker.Identity(email, name != null ? name : "Facebook User", null,
                    false, SignInMethod.FACEBOOK), ctx);
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            throw providerFailure("Facebook", e);
        }
    }

    public SignInResult githubLogin(SocialLoginRequest request, ClientContext ctx) {
        requireConfigured(githubClientId, "GitHub", "GITHUB_CLIENT_ID");
        requireConfigured(githubClientSecret, "GitHub", "GITHUB_CLIENT_SECRET");
        try {
            String accessToken = exchangeGithubCodeForToken(request.getToken());

            Map<String, Object> profile = restClient.get()
                    .uri("https://api.github.com/user")
                    .headers(headers -> githubHeaders(headers, accessToken))
                    .retrieve()
                    .body(JSON_OBJECT);
            if (profile == null) {
                throw new CustomException("We couldn't retrieve your GitHub profile. Please try again.");
            }

            String name = (String) profile.get("name");
            String login = (String) profile.get("login");

            String email = fetchPrimaryGithubEmail(accessToken);
            boolean confirmed = email != null;
            if (email == null) {
                email = (String) profile.get("email");
            }
            email = EmailAddresses.normalize(email);

            if (email == null) {
                throw new CustomException("Your GitHub account needs a verified email address before you can "
                        + "sign in. Please verify an email on GitHub and try again.");
            }

            return complete(new SocialAccountLinker.Identity(email, name != null ? name : login, login,
                    confirmed, SignInMethod.GITHUB), ctx);
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            throw providerFailure("GitHub", e);
        }
    }

    /** Says plainly what is missing on the server, instead of a provider error the person cannot act on. */
    /**
     * Turns anything that went wrong while talking to a sign-in provider into one log line and one message the
     * person can act on. A network problem, a refusal from the provider and a genuine bug are told apart, so the log
     * says which it was and the screen never shows a technical message.
     */
    private static CustomException providerFailure(String provider, Exception e) {
        if (e instanceof ResourceAccessException || e instanceof java.io.IOException) {
            LogSupport.problem(log, provider + " sign-in: " + provider + " could not be reached", e);
            return new CustomException("We couldn't reach " + provider
                    + ". Please check your internet connection and try again.");
        }
        if (e instanceof RestClientResponseException refused) {
            log.warn("{} sign-in: {} answered {} {}", provider, provider, refused.getStatusCode().value(),
                    refused.getStatusText());
            return new CustomException(provider + " did not accept the sign in. Please try again.");
        }
        LogSupport.failure(log, provider + " sign-in failed", e);
        return new CustomException("We couldn't sign you in with " + provider + ". Please try again.");
    }

    private static void requireConfigured(String value, String provider, String variable) {
        if (!hasText(value)) {
            log.warn("{} sign-in was tried, but {} is empty in .env", provider, variable);
            throw new CustomException(provider + " sign-in is not set up on this server yet.");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** Browser flow: trades the one time code for Google's ID token. The token is then verified like any other. */
    private String exchangeGoogleCodeForIdToken(String code, String redirectUri) {
        requireConfigured(googleClientSecret, "Google", "GOOGLE_CLIENT_SECRET");
        org.springframework.util.LinkedMultiValueMap<String, String> form = new org.springframework.util.LinkedMultiValueMap<>();
        form.add("code", code.trim());
        form.add("client_id", googleClientId.trim());
        form.add("client_secret", googleClientSecret.trim());
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");
        try {
            Map<String, Object> body = restClient.post()
                    .uri("https://oauth2.googleapis.com/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(JSON_OBJECT);
            String idToken = body != null ? (String) body.get("id_token") : null;
            if (idToken == null) {
                log.warn("Google sign-in: the code exchange did not return an ID token");
                throw new CustomException("We couldn't sign you in with Google. Please try again.");
            }
            return idToken;
        } catch (org.springframework.web.client.RestClientResponseException e) {
            log.warn("Google sign-in: the code exchange was refused ({}). Check that GOOGLE_CLIENT_ID and "
                    + "GOOGLE_CLIENT_SECRET belong to the same client, that the redirect address is listed for it in "
                    + "Google Cloud, and that the code was used only once. Google said: {}",
                    e.getStatusCode().value(), e.getResponseBodyAsString());
            throw new CustomException("Google did not accept that code. Start the Google sign in again and paste the "
                    + "new code straight away.");
        }
    }

    /**
     * Browser flow: trades the one time code for a Facebook user access token.
     *
     * Facebook insists that the redirect address in this call is identical to the one in the sign in request, and it
     * can treat "http://localhost:3000" and "http://localhost:3000/" as different. The address the app sent is tried
     * first. When Facebook answers that the address does not match (subcode 36008), the same address with the trailing
     * slash added or removed is tried once, which is what a person would otherwise have to find out by hand.
     */
    private String exchangeFacebookCodeForToken(String code, String redirectUri) {
        String other = redirectUri.endsWith("/") ? redirectUri.substring(0, redirectUri.length() - 1) : redirectUri + "/";
        try {
            return requestFacebookToken(code, redirectUri);
        } catch (org.springframework.web.client.RestClientResponseException first) {
            if (!isFacebookRedirectMismatch(first)) {
                throw facebookRefused(first, redirectUri);
            }
            log.warn("Facebook sign-in: the redirect address {} did not match, trying {}", redirectUri, other);
            try {
                String token = requestFacebookToken(code, other);
                log.warn("Facebook sign-in: it worked with {}. Add both {} and {} under Valid OAuth Redirect URIs.",
                        other, redirectUri, other);
                return token;
            } catch (org.springframework.web.client.RestClientResponseException second) {
                throw facebookRefused(second, redirectUri);
            }
        }
    }

    private String requestFacebookToken(String code, String redirectUri) {
        // The address is encoded by hand and passed as a finished URI, so Facebook receives exactly the characters it
        // got in the sign in request. No version in the path: the app's own default version is used, the same one the
        // sign in dialog uses, so an expired fixed version cannot make the two calls disagree.
        java.net.URI uri = java.net.URI.create("https://graph.facebook.com/oauth/access_token"
                + "?client_id=" + formEncode(facebookAppId.trim())
                + "&client_secret=" + formEncode(facebookAppSecret.trim())
                + "&redirect_uri=" + formEncode(redirectUri)
                + "&code=" + formEncode(code.trim()));
        Map<String, Object> body = facebookGet(uri);
        String token = body != null ? (String) body.get("access_token") : null;
        if (token == null) {
            log.warn("Facebook sign-in: the code exchange did not return an access token");
            throw new CustomException("We couldn't sign you in with Facebook. Please try again.");
        }
        return token;
    }

    private static final tools.jackson.databind.json.JsonMapper FACEBOOK_JSON =
            tools.jackson.databind.json.JsonMapper.builder().build();

    private Map<String, Object> facebookGet(String url) {
        return facebookGet(java.net.URI.create(url));
    }

    /**
     * Facebook labels its answers text/javascript when the address has no version in it, which the JSON reader of
     * RestClient refuses. The answer is read as plain text and parsed here, whatever its content type says.
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> facebookGet(java.net.URI uri) {
        String text = restClient.get().uri(uri).accept(MediaType.ALL).retrieve().body(String.class);
        if (text == null || text.isBlank()) {
            return null;
        }
        return FACEBOOK_JSON.readValue(text.trim(), Map.class);
    }

    private static String formEncode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static boolean isFacebookRedirectMismatch(org.springframework.web.client.RestClientResponseException e) {
        String text = e.getResponseBodyAsString();
        return text != null && (text.contains("36008") || text.contains("redirect_uri"));
    }

    private CustomException facebookRefused(org.springframework.web.client.RestClientResponseException e, String redirectUri) {
        String said = e.getResponseBodyAsString();
        log.warn("Facebook sign-in: the code exchange was refused ({}) for the redirect address {}. Check "
                + "FACEBOOK_APP_ID, FACEBOOK_APP_SECRET and that the address is listed under Valid OAuth Redirect URIs. "
                + "Facebook said: {}", e.getStatusCode().value(), redirectUri, said);
        if (isFacebookRedirectMismatch(e)) {
            return new CustomException("Facebook did not accept the redirect address " + redirectUri + ". In your "
                    + "Facebook app, open Facebook Login, Settings, and list both " + redirectUri + " and "
                    + (redirectUri.endsWith("/") ? redirectUri.substring(0, redirectUri.length() - 1) : redirectUri + "/")
                    + " under Valid OAuth Redirect URIs, then try again.");
        }
        return new CustomException("Facebook did not accept that sign in. Please start the Facebook sign in again.");
    }

    private SignInResult complete(SocialAccountLinker.Identity identity, ClientContext ctx) {
        User user = linker.resolveAndPromote(identity);
        return authService.finishSignIn(user, identity.provider(), ctx);
    }

    private static void githubHeaders(HttpHeaders headers, String accessToken) {
        headers.setBearerAuth(accessToken);
        headers.set(HttpHeaders.ACCEPT, "application/vnd.github+json");
    }

    private String exchangeGithubCodeForToken(String code) {
        Map<String, String> body = Map.of(
                "client_id", githubClientId,
                "client_secret", githubClientSecret,
                "code", code
        );

        Map<String, Object> tokenBody = restClient.post()
                .uri("https://github.com/login/oauth/access_token")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JSON_OBJECT);
        String accessToken = tokenBody != null ? (String) tokenBody.get("access_token") : null;

        if (accessToken == null) {
            log.warn("GitHub sign-in: the code exchange did not return an access token");
            throw new CustomException("We couldn't sign you in with GitHub. Please try again.");
        }

        return accessToken;
    }

    private String fetchPrimaryGithubEmail(String accessToken) {
        try {
            List<Map<String, Object>> emails = restClient.get()
                    .uri("https://api.github.com/user/emails")
                    .headers(headers -> githubHeaders(headers, accessToken))
                    .retrieve()
                    .body(JSON_ARRAY);
            if (emails == null) {
                return null;
            }

            return emails.stream()
                    .filter(e -> Boolean.TRUE.equals(e.get("primary")) && Boolean.TRUE.equals(e.get("verified")))
                    .map(e -> (String) e.get("email"))
                    .findFirst()
                    .orElse(null);
        } catch (Exception e) {
            log.debug("Could not read the GitHub email list: {}", e.getClass().getSimpleName());
            return null;
        }
    }
}
