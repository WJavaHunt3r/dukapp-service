package com.ktk.dukappservice.data.userstatus;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.goals.Goal;
import com.ktk.dukappservice.data.goals.GoalRepository;
import com.ktk.dukappservice.data.usercamps.UserCamp;
import com.ktk.dukappservice.data.usercamps.UserCampRepository;
import com.ktk.dukappservice.data.users.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

/**
 * Adds what a user still owes from the previous season to their goal, as a registration for the season's
 * "Hátralék" camp ({@link Camp#isLeftover()}), so they see why their goal is higher. The goal always contains the
 * registration's price: when the amount changes (a late booking in the old season) both change by the difference.
 * The other direction, credit that is left, is {@link CarryOverService}.
 */
@Service
public class ShortfallService {
    private final GoalRepository goals;
    private final CampRepository camps;
    private final UserCampRepository registrations;
    private final ZoneId zone;

    public ShortfallService(GoalRepository goals, CampRepository camps, UserCampRepository registrations,
                            @Value("${app.timezone:Europe/Budapest}") String timezone) {
        this.goals = goals;
        this.camps = camps;
        this.registrations = registrations;
        this.zone = ZoneId.of(timezone);
    }

    int currentYear() {
        return LocalDate.now(zone).getYear();
    }

    /**
     * Makes the user's goal of the season contain this shortfall of the season before. While that one is still
     * running nothing is owed yet. Without a goal there is nothing to add it to, and a registration goes.
     */
    @Transactional
    public void book(User user, int seasonYear, int shortfall) {
        int amount = currentYear() >= seasonYear ? Math.max(shortfall, 0) : 0;
        // Locked, so two recalculations at once can't add the difference twice
        Optional<Goal> goal = goals.findForUpdate(user.getId(), seasonYear);
        Optional<UserCamp> registration = registrations.findLeftover(user.getId(), seasonYear);
        if (goal.isEmpty()) {
            registration.ifPresent(registrations::delete);
            return;
        }
        int booked = registration.map(UserCamp::getPrice).orElse(0);
        if (booked == amount) {
            return;
        }
        goal.get().setGoal(Math.max(goal.get().getGoal() + amount - booked, 0));
        goals.save(goal.get());
        if (amount == 0) {
            registration.ifPresent(registrations::delete);
            return;
        }
        UserCamp entry = registration.orElseGet(() -> {
            UserCamp created = new UserCamp();
            created.setUser(user);
            created.setCamp(campOf(goal.get()));
            created.setParticipates(true);
            return created;
        });
        entry.setPrice(amount);
        registrations.save(entry);
    }

    private synchronized Camp campOf(Goal goal) {
        int seasonYear = goal.getSeason().getSeasonYear();
        return camps.findFirstByLeftoverTrueAndSeasonSeasonYearOrderById(seasonYear).orElseGet(() -> {
            Camp camp = new Camp();
            camp.setLeftover(true);
            camp.setSeason(goal.getSeason());
            camp.setCampName("Hátralék " + CarryOverService.fromYear(seasonYear - 1));
            camp.setCampDate(LocalDate.of(seasonYear, 1, 1));
            camp.setFinanceCheckDate(LocalDate.of(seasonYear, 1, 1));
            camp.setU18BrunstadFee(0);
            camp.setU18LocalFee(0);
            camp.setO18BrunstadFee(0);
            camp.setO18LocalFee(0);
            return camps.save(camp);
        });
    }
}
