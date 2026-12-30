package com.ktk.dukappservice.data.goals;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * A season's goals as the "club target proposals" import file of MyShare. The columns, the fixed values, the
 * byte order mark and the line ends are those of the example file MyShare gives out: don't change them.
 */
@Service
public class GoalExportService {
    static final String HEADER = "PERSONID,AGE,LASTNAME,FIRSTNAME,CLUBID,TOTALPROPOSEDAMOUNT,DESCRIPTION,TARGETTYPEPRIORITY,CLUBSEASONID";
    private static final int CLUB_ID = 3964;
    private static final int TARGET_TYPE_PRIORITY = 1;
    private static final int CLUB_SEASON_ID = 13;
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    /** @param withoutMyShareId names of those left out, as MyShare doesn't know them */
    public record Export(String fileName, String csv, int count, List<String> withoutMyShareId) {
    }

    private final GoalRepository goalRepository;
    private final ZoneId zone;

    public GoalExportService(GoalRepository goalRepository, @Value("${app.timezone:Europe/Budapest}") String timezone) {
        this.goalRepository = goalRepository;
        this.zone = ZoneId.of(timezone);
    }

    @Transactional(readOnly = true)
    public Export export(int seasonYear) {
        return export(seasonYear, LocalDate.now(zone));
    }

    Export export(int seasonYear, LocalDate today) {
        Collator hungarian = Collator.getInstance(Locale.of("hu", "HU"));
        List<Goal> goals = goalRepository.findAllBySeasonYear(seasonYear).stream()
                .sorted(Comparator.comparing((Goal g) -> text(g.getUser().getLastname()), hungarian)
                        .thenComparing(g -> text(g.getUser().getFirstname()), hungarian))
                .toList();
        String rows = goals.stream().filter(g -> hasMyShareId(g.getUser()))
                .map(g -> row(g, today) + "\n").collect(Collectors.joining());
        List<String> without = goals.stream().map(Goal::getUser).filter(u -> !hasMyShareId(u)).map(User::getFullName).toList();
        return new Export("clubtargetproposals_" + seasonYear, BYTE_ORDER_MARK + HEADER + "\n" + rows,
                goals.size() - without.size(), without);
    }

    /** Users who signed up in the app got a made-up id, which MyShare doesn't know. */
    private static boolean hasMyShareId(User user) {
        return user.getMyShareID() != null && user.getMyShareID() < UserService.FIRST_APP_MYSHARE_ID;
    }

    private static String row(Goal goal, LocalDate today) {
        User user = goal.getUser();
        String age = user.getBirthDate() == null ? "" : String.valueOf(Period.between(user.getBirthDate(), today).getYears());
        return String.join(",", String.valueOf(user.getMyShareID()), age, field(user.getLastname()), field(user.getFirstname()),
                String.valueOf(CLUB_ID), String.valueOf(goal.getGoal() == null ? 0 : goal.getGoal()), "",
                String.valueOf(TARGET_TYPE_PRIORITY), String.valueOf(CLUB_SEASON_ID));
    }

    private static String field(String value) {
        String text = text(value);
        return text.matches("(?s).*[,\"\\r\\n].*") ? '"' + text.replace("\"", "\"\"") + '"' : text;
    }

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }
}
