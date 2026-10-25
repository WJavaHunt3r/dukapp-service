package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * A note on verses of a plan's item (a psalm) that every member taking part can read, with its author's name. Readers
 * can report it ({@link ReadingPlanPublicNoteReport}); managers (READING_PLAN_MANAGE) hide or delete it. Deleted with
 * the author.
 */
@Getter
@Setter
@Entity
@Table(name = "READING_PLAN_PUBLIC_NOTES", indexes = {@Index(name = "idx_public_note_item", columnList = "PLAN,ITEM_NUMBER")})
public class ReadingPlanPublicNote extends BaseEntity<ReadingPlanPublicNote, Long> {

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

    @Column(name = "VERSE_START")
    private int verseStart;

    @Column(name = "VERSE_END")
    private int verseEnd;

    /** The translation it was written in, and its chapter's verse numbering label ("kjv", "heb"). */
    @Column(name = "TRANSLATION", length = 20)
    private String translation;

    @Column(name = "NUMBERING", length = 20)
    private String numbering;

    @Column(name = "NOTE_TEXT", length = 2000)
    private String text;

    @Column(name = "CREATED_DATE_TIME")
    private Instant createdDateTime;

    @Column(name = "UPDATED_DATE_TIME")
    private Instant updatedDateTime;

    /** Hidden by a manager: only the author and managers see it then. */
    @Column(name = "HIDDEN", columnDefinition = "boolean default false")
    private boolean hidden;
}
