package com.ktk.dukappservice.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** What the iOS app sends after "Sign in with Apple". Apple gives the name only the first time, in the app, not in the token. */
@Getter
@Setter
@NoArgsConstructor
public class AppleLoginDto {
    private String identityToken;

    /** Single-use code from the sign-in; traded for a refresh token so it can be revoked when the account is deleted. */
    private String authorizationCode;
    private String givenName;
    private String familyName;
}
