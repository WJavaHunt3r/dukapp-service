package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** A reader reported a public note (once per reader and note). Deleted with the note and with the reporter. */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_PUBLIC_NOTE_REPORTS",
        uniqueConstraints = {@UniqueConstraint(name = "UniquePublicNoteReport", columnNames = {"NOTE", "USERS"})})
public class ReadingPlanPublicNoteReport extends BaseEntity<ReadingPlanPublicNoteReport, Long> {

    @NotNull
    @JoinColumn(name = "NOTE")
    @ManyToOne
    private ReadingPlanPublicNote note;

    @NotNull
    @JoinColumn(name = "USERS")
    @ManyToOne
    private User user;

    @Column(name = "REASON", length = 500)
    private String reason;

    @Column(name = "CREATED_DATE_TIME")
    private Instant createdDateTime;
}
