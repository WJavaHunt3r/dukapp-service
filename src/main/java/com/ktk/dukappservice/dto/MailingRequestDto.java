package com.ktk.dukappservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class MailingRequestDto {
    @NotBlank
    @Size(max = 200)
    private String subject;

    /** The message as HTML from the rich text box; it is cleaned on the server. */
    @NotBlank
    @Size(max = 100000)
    private String body;
}
