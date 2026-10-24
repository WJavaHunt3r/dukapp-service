package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/**
 * A community reading challenge: {@code itemCount} numbered items (e.g. the 150 psalms) to read between two dates.
 * Everyone marks the items they have read; weeks give a pace to follow.
 */
@Getter
@Setter
@Entity
@Table(name = "READING_PLANS")
public class ReadingPlan extends BaseEntity<ReadingPlan, Long> {

    @NotBlank
    @Size(max = 100)
    @Column(name = "TITLE", length = 100)
    private String title;

    /** Which text the app shows for the items, e.g. "Ps" for the Psalms (the app bundles the text). */
    @NotBlank
    @Size(max = 20)
    @Column(name = "BOOK_KEY", length = 20)
    private String bookKey;

    @Column(name = "ITEM_COUNT")
    private int itemCount;

    @NotNull
    @Column(name = "START_DATE")
    private LocalDate startDate;

    @NotNull
    @Column(name = "END_DATE")
    private LocalDate endDate;

    @Size(max = 1000)
    @Column(name = "DESCRIPTION", length = 1000)
    private String description;

    /** The newest active plan is the one the app shows. */
    @Column(name = "ACTIVE", columnDefinition = "boolean default true")
    private boolean active = true;
}
