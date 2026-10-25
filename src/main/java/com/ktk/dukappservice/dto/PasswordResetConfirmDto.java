package com.ktk.dukappservice.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The secret from a password reset link, and the new password (only for confirming). */
@NoArgsConstructor
@Getter
@Setter
public class PasswordResetConfirmDto {
    private String token;

    private String newPassword;
}
