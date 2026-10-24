package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** A user has read one item of a plan. Deleted again when they take the mark back. Not audit logged. */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_READINGS", uniqueConstraints = {@UniqueConstraint(name = "UniquePlanReading", columnNames = {"PLAN", "USERS", "ITEM_NUMBER"})},
        indexes = {@Index(name = "idx_reading_plan_user", columnList = "PLAN,USERS")})
public class ReadingPlanReading extends BaseEntity<ReadingPlanReading, Long> {

    @NotNull
    @JoinColumn(name = "PLAN")
    @ManyToOne
    private ReadingPlan plan;

    @NotNull
    @JoinColumn(name = "USERS")
    @ManyToOne
    private User user;

    @Column(name = "ITEM_NUMBER")
    private int itemNumber;

    @Column(name = "READ_DATE_TIME")
    private LocalDateTime readDateTime;
}
