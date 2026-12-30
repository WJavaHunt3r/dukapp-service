package com.ktk.dukappservice.data.join;

/** How a month was decided. */
public enum JoinWinner {
    U18,
    UNG,
    /** Both groups reached their goal in the same recalculation: an admin decides. */
    TIE,
    /** The month ended before a group reached its goal. */
    NOBODY;

    static JoinWinner of(JoinGroup group) {
        return group == JoinGroup.U18 ? U18 : UNG;
    }
}
