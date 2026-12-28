package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampFees;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.jobs.JobService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.CampOverviewDto;
import com.ktk.dukappservice.enums.Permission;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A user's camps for this year and next year (the app's Status page): every camp of those seasons with the price
 * the user pays (their registration's price, else the camp's fee for their age band, {@link CampFees}) and whether
 * they are registered. A season without camps is left out. Readable by the user, their spouse, their parents
 * (as for jobs, {@link JobService#isParentOf}) and {@code CAMP_MANAGE}.
 */
@Service
public class CampOverviewService {

    private final CampRepository camps;
    private final UserCampRepository registrations;
    private final ZoneId zone;

    public CampOverviewService(CampRepository camps, UserCampRepository registrations,
                               @Value("${app.timezone:Europe/Budapest}") String timezone) {
        this.camps = camps;
        this.registrations = registrations;
        this.zone = ZoneId.of(timezone);
    }

    public static boolean canSee(User actor, User user) {
        return actor.getId().equals(user.getId())
                || actor.hasPermission(Permission.CAMP_MANAGE)
                || JobService.isSpouseOf(actor, user)
                || JobService.isParentOf(actor, user);
    }

    @Transactional(readOnly = true)
    public CampOverviewDto overview(User actor, User user) {
        if (!canSee(actor, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission denied!");
        }
        return overview(user, LocalDate.now(zone).getYear());
    }

    CampOverviewDto overview(User user, int currentYear) {
        List<Integer> years = List.of(currentYear, currentYear + 1);
        Map<Long, UserCamp> mine = registrations.findByUserIdAndSeasonYears(user.getId(), years).stream()
                .collect(Collectors.toMap(uc -> uc.getCamp().getId(), Function.identity(), (a, b) -> a));
        List<CampOverviewDto.Season> seasons = new ArrayList<>();
        for (Integer year : years) {
            // What is owed from last season is only shown to those who owe something
            List<Camp> seasonCamps = camps.findBySeasonYear(year).stream()
                    .filter(camp -> !camp.isLeftover() || mine.containsKey(camp.getId())).toList();
            if (seasonCamps.isEmpty()) continue;
            List<CampOverviewDto.CampEntry> entries = seasonCamps.stream().map(camp -> entry(camp, user, mine.get(camp.getId()))).toList();
            int total = entries.stream().filter(CampOverviewDto.CampEntry::participates).mapToInt(CampOverviewDto.CampEntry::price).sum();
            int count = (int) entries.stream().filter(CampOverviewDto.CampEntry::participates).count();
            seasons.add(new CampOverviewDto.Season(year, total, count, entries));
        }
        return new CampOverviewDto(user.getId(), user.getFullName(), seasons);
    }

    private static CampOverviewDto.CampEntry entry(Camp camp, User user, UserCamp registration) {
        int defaultPrice = CampFees.priceFor(camp, user);
        boolean registered = registration != null;
        int price = registered && registration.getPrice() != null ? registration.getPrice() : defaultPrice;
        return new CampOverviewDto.CampEntry(camp.getId(), camp.getCampName(), camp.getCampDate(), camp.getFinanceCheckDate(),
                price, defaultPrice, CampFees.isUnder18(camp, user), registered,
                registered && registration.isParticipates(), registered ? registration.getId() : null);
    }
}
