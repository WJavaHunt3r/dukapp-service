package com.ktk.dukappservice.data.mailing;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.service.microsoft.MicrosoftService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MailingServiceTest {
    private final UserService userService = mock(UserService.class);
    private final MicrosoftService microsoft = mock(MicrosoftService.class);
    private final MailingRepository repository = mock(MailingRepository.class);
    private final MailingExtraRecipientService extraRecipients = mock(MailingExtraRecipientService.class);
    private MailingService service;
    private User sender;

    private static User member(long id, String email) {
        User u = new User();
        u.setId(id);
        u.setFirstname("M" + id);
        u.setLastname("Member");
        u.setEmail(email);
        u.setMember(true);
        return u;
    }

    @BeforeEach
    void setUp() {
        service = new MailingService(userService, microsoft, repository, extraRecipients);
        when(microsoft.isMailingConfigured()).thenReturn(true);
        when(microsoft.getMailingAddress()).thenReturn("list@example.org");
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
        sender = member(1, "admin@example.org");
    }

    @Test
    void recipientsAreTheMembersWithAUsableAddressEachOnce() {
        when(userService.findMembers()).thenReturn(List.of(member(1, "a@x.org"), member(2, "A@X.org"), member(3, null),
                member(4, "not-an-address"), member(5, " b@x.org ")));

        MailingService.Recipients recipients = service.recipients();

        assertThat(recipients.addresses()).containsExactly("a@x.org", "b@x.org");
        assertThat(recipients.membersWithoutEmail()).isEqualTo(2);
        assertThat(recipients.members()).isEqualTo(4);
        assertThat(recipients.withoutEmail()).containsExactly("Member M3", "Member M4");
    }

    @Test
    void theOtherRecipientsAreAddedAfterTheMembersAndAnAddressOfAMemberCountsOnce() {
        when(userService.findMembers()).thenReturn(List.of(member(1, "Anna@X.org"), member(2, null)));
        when(extraRecipients.addresses()).thenReturn(List.of("anna@x.org", "outside@y.org"));

        MailingService.Recipients recipients = service.recipients();

        assertThat(recipients.addresses()).containsExactly("Anna@X.org", "outside@y.org");
        assertThat(recipients.extra()).isEqualTo(1);
        assertThat(recipients.members()).isEqualTo(2);
        assertThat(recipients.membersWithoutEmail()).isEqualTo(1);
    }

    @Test
    void theMailingAlsoGoesToTheOtherRecipients() throws Exception {
        when(userService.findMembers()).thenReturn(List.of(member(1, "a@x.org")));
        when(extraRecipients.addresses()).thenReturn(List.of("outside@y.org"));

        Mailing mailing = service.send("Hello", "<p>Body</p>", sender);

        verify(microsoft).sendMailing(eq("Hello"), anyString(), eq(List.of("list@example.org")), eq(List.of("a@x.org", "outside@y.org")));
        assertThat(mailing.getRecipientCount()).isEqualTo(2);
    }

    @Test
    void htmlIsCleanedOfScriptsHandlersAndImagesButKeepsFormatting() {
        String cleaned = MailingService.clean("<p onclick=\"x()\">Hello <strong>you</strong> <u>all</u></p><script>alert(1)</script>"
                + "<img src=\"http://track.example/p.png\"><a href=\"javascript:alert(1)\">bad</a><a href=\"https://ok.example\">ok</a>"
                + "<span style=\"color:#ff0000\">red</span><ul><li>one</li></ul>");

        assertThat(cleaned).contains("<strong>you</strong>", "<u>all</u>", "<ul><li>one</li></ul>", "color:#ff0000", "https://ok.example");
        assertThat(cleaned).doesNotContain("script", "onclick", "<img", "javascript:");
    }

    @Test
    void theMailingGoesOutInBatchesWithTheMembersInBlindCopy() throws Exception {
        List<User> members = new ArrayList<>();
        for (int i = 1; i <= 123; i++) {
            members.add(member(i, "m" + i + "@x.org"));
        }
        when(userService.findMembers()).thenReturn(members);

        Mailing mailing = service.send("Hello", "<p>Body</p>", sender);

        ArgumentCaptor<Collection<String>> to = ArgumentCaptor.forClass(Collection.class);
        ArgumentCaptor<Collection<String>> bcc = ArgumentCaptor.forClass(Collection.class);
        verify(microsoft, times(3)).sendMailing(eq("Hello"), anyString(), to.capture(), bcc.capture());
        assertThat(bcc.getAllValues()).extracting(Collection::size).containsExactly(50, 50, 23);
        assertThat(to.getAllValues()).allSatisfy(t -> assertThat(t).containsExactly("list@example.org"));
        assertThat(mailing.getRecipientCount()).isEqualTo(123);
        assertThat(mailing.getFailedCount()).isZero();
        assertThat(mailing.getBodyHtml()).isEqualTo("<p>Body</p>");
    }

    @Test
    void aFailingBatchIsCountedAndTheOthersStillGoOut() throws Exception {
        List<User> members = new ArrayList<>();
        for (int i = 1; i <= 60; i++) {
            members.add(member(i, "m" + i + "@x.org"));
        }
        when(userService.findMembers()).thenReturn(members);
        doThrow(new RuntimeException("boom")).doNothing().when(microsoft).sendMailing(anyString(), anyString(), anyCollection(), anyCollection());

        Mailing mailing = service.send("Hello", "<p>Body</p>", sender);

        assertThat(mailing.getFailedCount()).isEqualTo(50);
        verify(microsoft, times(2)).sendMailing(anyString(), anyString(), anyCollection(), anyCollection());
    }

    @Test
    void emptyMessagesNoMembersAndAMissingMailboxAreRefused() {
        when(userService.findMembers()).thenReturn(List.of());
        assertThatThrownBy(() -> service.send("Hi", "<p>text</p>", sender)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThatThrownBy(() -> service.send("Hi", "<p> </p>", sender)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(400));

        when(microsoft.isMailingConfigured()).thenReturn(false);
        assertThatThrownBy(() -> service.send("Hi", "<p>text</p>", sender)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(503));
    }

    @Test
    void theTestMailGoesOnlyToTheSenderAndIsNotStored() throws Exception {
        service.sendTest("Hello", "<p>Body</p>", sender);

        verify(microsoft).sendMailing(eq("[Teszt] Hello"), anyString(), eq(List.of("admin@example.org")), eq(List.of()));
        verify(repository, never()).save(any());
    }
}
