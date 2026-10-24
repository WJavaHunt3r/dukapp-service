package com.ktk.dukappservice.dto;

/** Body of {@code PUT /api/user/{id}/church}; a null church takes the user out of the church. */
public record UserChurchDto(Long churchId) {
}
