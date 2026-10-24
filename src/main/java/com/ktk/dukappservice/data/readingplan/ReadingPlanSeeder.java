package com.ktk.dukappservice.data.readingplan;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * Creates the first reading plan, the autumn challenge to read all 150 psalms by 13 November 2026, when there is no
 * plan at all yet. Switch it off with {@code app.readingPlan.seedPsalms=false}; later plans are added the same way
 * (or directly in the database) until there is an admin screen for it.
 */
@Component
public class ReadingPlanSeeder {
    private static final Logger LOG = LoggerFactory.getLogger(ReadingPlanSeeder.class);

    /** The title of the first plan: how it is told apart when its translations are added. */
    static final String PSALMS_TITLE = "Zsoltárok olvasási terv";

    private final ReadingPlanRepository plans;
    private final ReadingPlanWeekRepository weeks;
    private final ReadingPlanTextRepository texts;
    private final boolean enabled;

    public ReadingPlanSeeder(ReadingPlanRepository plans, ReadingPlanWeekRepository weeks, ReadingPlanTextRepository texts,
                             @Value("${app.readingPlan.seedPsalms:true}") boolean enabled) {
        this.plans = plans;
        this.weeks = weeks;
        this.texts = texts;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        if (!enabled) {
            return;
        }
        if (plans.count() == 0) {
            ReadingPlan plan = new ReadingPlan();
            plan.setTitle(PSALMS_TITLE);
            plan.setBookKey("Ps");
            plan.setItemCount(150);
            plan.setStartDate(LocalDate.of(2026, 10, 21));
            plan.setEndDate(LocalDate.of(2026, 11, 13));
            plan.setDescription("Az őszi konferenciáig Dáviddal és Christoffal együtt az a célunk, hogy elolvassuk mind a 150 zsoltárt, "
                    + "és felkészülten érkezzünk, hiszen a konferencia témája ezek köré fog épülni.");
            plan.setActive(true);
            plans.save(plan);
            addWeek(plan, 1, 1, 38, LocalDate.of(2026, 10, 21), LocalDate.of(2026, 10, 27));
            addWeek(plan, 2, 39, 76, LocalDate.of(2026, 10, 28), LocalDate.of(2026, 11, 3));
            addWeek(plan, 3, 77, 113, LocalDate.of(2026, 11, 4), LocalDate.of(2026, 11, 9));
            addWeek(plan, 4, 114, 150, LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 13));
            LOG.info("Created the reading plan '{}'", plan.getTitle());
        }
        // Also for a plan created by an earlier start: add the translations it is missing
        for (ReadingPlan plan : plans.findAll()) {
            if (PSALMS_TITLE.equals(plan.getTitle())) {
                addText(plan, "en", "Psalms reading plan",
                        "Until the autumn conference, together with David and Christoff, our goal is to read all 150 psalms and arrive well "
                                + "prepared, since the theme of the conference will be built around them.");
            }
        }
    }

    private void addText(ReadingPlan plan, String language, String title, String description) {
        if (texts.findByPlanIdAndLanguageCode(plan.getId(), language).isPresent()) {
            return;
        }
        ReadingPlanText text = new ReadingPlanText();
        text.setPlan(plan);
        text.setLanguageCode(language);
        text.setTitle(title);
        text.setDescription(description);
        texts.save(text);
        LOG.info("Added the {} text of the reading plan '{}'", language, plan.getTitle());
    }

    private void addWeek(ReadingPlan plan, int number, int from, int to, LocalDate startsOn, LocalDate endsOn) {
        ReadingPlanWeek week = new ReadingPlanWeek();
        week.setPlan(plan);
        week.setWeekNumber(number);
        week.setStartItem(from);
        week.setEndItem(to);
        week.setStartsOn(startsOn);
        week.setEndsOn(endsOn);
        weeks.save(week);
    }
}
