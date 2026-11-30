package com.ktk.dukappservice.data.camps;

import com.ktk.dukappservice.data.users.User;

import java.time.LocalDate;

/**
 * A registration's default price: the camp's Brunstad fee plus its local fee for the user's age band.
 * The age is measured on 1 January of the camp's season; under 18 pays the U18 fees, 18 and older the O18 fees.
 * Users without a birth date pay the O18 fees.
 */
public final class CampFees {

    public static final int ADULT_AGE = 18;

    private CampFees() {
    }

    public static LocalDate ageReferenceDate(Camp camp) {
        return LocalDate.of(camp.getSeason().getSeasonYear(), 1, 1);
    }

    public static boolean isUnder18(Camp camp, User user) {
        return user.getBirthDate() != null && user.getAgeAtDate(ageReferenceDate(camp)) < ADULT_AGE;
    }

    public static int priceFor(Camp camp, User user) {
        return isUnder18(camp, user)
                ? orZero(camp.getU18BrunstadFee()) + orZero(camp.getU18LocalFee())
                : orZero(camp.getO18BrunstadFee()) + orZero(camp.getO18LocalFee());
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }
}
