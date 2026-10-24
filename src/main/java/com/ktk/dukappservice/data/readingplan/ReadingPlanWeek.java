package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/** One period of a plan: the items to read and the days to do it in. */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_WEEKS", uniqueConstraints = {@UniqueConstraint(name = "UniquePlanWeek", columnNames = {"PLAN", "WEEK_NUMBER"})})
public class ReadingPlanWeek extends BaseEntity<ReadingPlanWeek, Long> {

    @NotNull
    @JoinColumn(name = "PLAN")
    @ManyToOne
    private ReadingPlan plan;

    @Column(name = "WEEK_NUMBER")
    private int weekNumber;

    @Column(name = "START_ITEM")
    private int startItem;

    @Column(name = "END_ITEM")
    private int endItem;

    @Column(name = "STARTS_ON")
    private LocalDate startsOn;

    @Column(name = "ENDS_ON")
    private LocalDate endsOn;
}
