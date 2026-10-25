package com.ktk.dukappservice.data.bible;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * A user's highlight, note or bookmark in the Bible reader. The app makes the id ({@link #uuid}), so a change made
 * offline can be sent later and sending it twice does no harm. A deleted one stays as a tombstone ({@link #deleted},
 * note text removed) so other devices learn about the deletion, and is purged after a while. Personal: not audit
 * logged, deleted together with the user.
 */
@Getter
@Setter
@Entity
@Table(name = "BIBLE_ANNOTATIONS",
        uniqueConstraints = {@UniqueConstraint(name = "UniqueBibleAnnotation", columnNames = {"USERS", "UUID"})},
        indexes = {@Index(name = "idx_bible_annotation_sync", columnList = "USERS,UPDATED_DATE_TIME")})
public class BibleAnnotation extends BaseEntity<BibleAnnotation, Long> {

    public enum Type { HIGHLIGHT, NOTE, BOOKMARK }

    @NotNull
    @Column(name = "UUID", length = 36)
    private String uuid;

    @NotNull
    @JoinColumn(name = "USERS")
    @ManyToOne
    private User user;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "TYPE", length = 20)
    private Type type;

    /** The translation it was made in. */
    @Column(name = "TRANSLATION", length = 20)
    private String translation;

    /** The chapter's verse numbering label in that translation ("kjv", "heb", "kar", ...): it is shown in the translations whose chapter has the same label. */
    @Column(name = "NUMBERING", length = 20)
    private String numbering;

    /** OSIS book code: "Gen", "John". */
    @Column(name = "BOOK", length = 10)
    private String book;

    @Column(name = "CHAPTER")
    private int chapter;

    @Column(name = "VERSE_START")
    private int verseStart;

    @Column(name = "VERSE_END")
    private int verseEnd;

    /** Highlights only: "yellow", "green", ... */
    @Column(name = "COLOR", length = 20)
    private String color;

    /** Notes only. */
    @Column(name = "NOTE_TEXT", columnDefinition = "text")
    private String note;

    @Column(name = "CREATED_DATE_TIME")
    private Instant createdDateTime;

    /** Set on every change, deletion included: what the sync asks by. */
    @Column(name = "UPDATED_DATE_TIME")
    private Instant updatedDateTime;

    @Column(name = "DELETED", columnDefinition = "boolean default false")
    private boolean deleted;
}
