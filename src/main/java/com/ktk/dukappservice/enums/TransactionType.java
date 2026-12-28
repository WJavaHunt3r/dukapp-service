package com.ktk.dukappservice.enums;

public enum TransactionType {
    HOURS, CREDIT, POINT, BMM_PERFECT_WEEK, VAER_ET_FORBILDE, DUKA_MUNKA, DUKA_MUNKA_2000,
    /** What a user has left from the previous season, booked by {@code CarryOverService}; sent to clients as CREDIT. */
    CARRY_OVER;

    /** The type clients get: installed app versions fail on a list with a type they don't know. */
    public static TransactionType forClients(TransactionType type) {
        return type == CARRY_OVER ? CREDIT : type;
    }
}
