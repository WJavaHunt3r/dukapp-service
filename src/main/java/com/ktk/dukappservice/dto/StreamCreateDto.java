package com.ktk.dukappservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class StreamCreateDto {
    @NotBlank
    @Size(max = 100)
    private String title;

    /** Language of the audio, e.g. "hu" or "en". Optional. */
    @Size(max = 20)
    private String language;
}
