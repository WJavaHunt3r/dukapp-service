package com.ktk.dukappservice.dto;

import com.ktk.dukappservice.enums.Gender;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/** What an admin fills in to create a user; the username, MyShare id and a temporary password are generated. */
@Getter
@Setter
@NoArgsConstructor
public class UserCreateDto {
    @NotBlank
    @Size(max = 50)
    private String firstname;

    @NotBlank
    @Size(max = 50)
    private String lastname;

    /** Where the temporary password is sent. */
    @NotBlank
    @Email
    @Size(max = 200)
    private String email;

    private LocalDate birthDate;

    private Gender gender;

    private Long phoneNumber;

    private Boolean member;

    /** Optional role instead of the default one; only used when the creator may manage roles. */
    private Long roleId;
}
