package com.garbigo.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SocialLoginRequest {

    /**
     * What the provider gave the app. For Google and Facebook sign in inside a phone app this is the ID token or access
     * token from the provider's SDK. For GitHub, and for Google and Facebook in the browser flow, it is the one time
     * authorisation code.
     */
    @NotBlank(message = "Token is required")
    private String token;

    /**
     * Only for the browser flow of Google and Facebook: the exact redirect address the app sent the person to. When it is
     * present, token is an authorisation code that this service exchanges with the provider.
     */
    @Size(max = 500, message = "Redirect address is too long")
    private String redirectUri;
}
