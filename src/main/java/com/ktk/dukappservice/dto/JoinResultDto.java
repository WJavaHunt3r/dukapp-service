package com.ktk.dukappservice.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** A finished month's counts as an admin corrects them (the winner: {@link JoinWinnerDto}). */
public record JoinResultDto(@NotNull @Min(0) Integer u18Count, @NotNull @Min(0) Integer u18OnTrack,
                            @NotNull @Min(0) Integer ungCount, @NotNull @Min(0) Integer ungOnTrack) {
}
