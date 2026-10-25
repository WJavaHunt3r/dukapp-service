package com.ktk.dukappservice.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The signed-in user changes their own password on the profile's "Password and security" page. */
@NoArgsConstructor
@Getter
@Setter
public class OwnPasswordChangeDto {
    private String currentPassword;

    private String newPassword;

    /** The refresh token of the device making the change: it stays signed in, all other devices are signed out. */
    private String refreshToken;
}
