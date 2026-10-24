package com.ktk.dukappservice.data.mailing;

import com.ktk.dukappservice.data.BaseEntity;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/** A mailing that was sent to the members: what was sent, by whom, and how many addresses it reached. */
@Getter
@Setter
@Entity
@Table(name = "MAILINGS")
public class Mailing extends BaseEntity<Mailing, Long> {

    @Column(name = "SUBJECT", length = 200)
    private String subject;

    /** The cleaned HTML of the message body, without the footer added when sending. */
    @Column(name = "BODY_HTML", columnDefinition = "text")
    private String bodyHtml;

    @JoinColumn(name = "SENT_BY")
    @ManyToOne
    private User sentBy;

    @Column(name = "SENT_DATE_TIME")
    private LocalDateTime sentDateTime;

    @Column(name = "RECIPIENT_COUNT")
    private int recipientCount;

    @Column(name = "FAILED_COUNT")
    private int failedCount;
}
