package com.ktk.dukappservice.dto;

import com.ktk.dukappservice.data.join.JoinWinner;
import jakarta.validation.constraints.NotNull;

/** The winner as an admin sets it: U18, UNG or NOBODY. */
public record JoinWinnerDto(@NotNull JoinWinner winner) {
}
