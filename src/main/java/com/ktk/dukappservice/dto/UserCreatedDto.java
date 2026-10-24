package com.ktk.dukappservice.dto;

/** The new user, and whether the e-mail with the temporary password could be sent. */
public record UserCreatedDto(UserDto user, boolean emailSent) {
}
