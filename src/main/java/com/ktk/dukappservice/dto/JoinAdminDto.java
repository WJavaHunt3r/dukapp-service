package com.ktk.dukappservice.dto;

/**
 * @param withoutBirthDate people of the church with a goal who are in no group because their birth date is missing
 * @param otherAges        people of the church with a goal who are too old or too young
 */
public record JoinAdminDto(JoinDto join, int withoutBirthDate, int otherAges) {
}
