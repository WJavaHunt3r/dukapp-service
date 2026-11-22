package com.ktk.dukappservice.data.mailing;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class MailingExtraRecipientServiceTest {

    private final MailingExtraRecipientRepository repository = mock(MailingExtraRecipientRepository.class);
    private final List<MailingExtraRecipient> store = new ArrayList<>();
    private final MailingExtraRecipientService service = new MailingExtraRecipientService(repository);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void inMemory() {
        when(repository.save(any())).thenAnswer(i -> {
            MailingExtraRecipient r = i.getArgument(0);
            r.setId((long) store.size() + 1);
            store.add(r);
            return r;
        });
        when(repository.count()).thenAnswer(i -> (long) store.size());
        when(repository.findByEmailIn(any())).thenAnswer(i -> {
            Collection<String> emails = i.getArgument(0);
            return store.stream().filter(r -> emails.contains(r.getEmail())).toList();
        });
        when(repository.findById(anyLong())).thenAnswer(i -> store.stream().filter(r -> r.getId().equals(i.getArgument(0))).findFirst());
    }

    private static int status(Runnable call) {
        try {
            call.run();
        } catch (ResponseStatusException e) {
            return e.getStatusCode().value();
        }
        return 200;
    }

    @Test
    void a_pasted_list_is_split_stored_in_lower_case_and_the_rest_reported() {
        var result = service.add(List.of("Anna@X.org, b@y.org;\nnot-an-address  c@z.org", "anna@x.org"), "  Kovács Anna  ");

        assertThat(result.added()).extracting(MailingExtraRecipient::getEmail).containsExactly("anna@x.org", "b@y.org", "c@z.org");
        assertThat(result.added()).extracting(MailingExtraRecipient::getName).containsOnly("Kovács Anna");
        assertThat(result.invalid()).containsExactly("not-an-address");
        assertThat(result.alreadyListed()).isEmpty();
    }

    @Test
    void an_address_already_listed_is_not_added_again() {
        service.add(List.of("anna@x.org"), null);

        var result = service.add(List.of("ANNA@x.org", "new@x.org"), null);

        assertThat(result.alreadyListed()).containsExactly("anna@x.org");
        assertThat(result.added()).extracting(MailingExtraRecipient::getEmail).containsExactly("new@x.org");
        assertThat(store).hasSize(2);
    }

    @Test
    void nothing_given_too_long_a_name_or_too_many_addresses_is_refused() {
        assertThat(status(() -> service.add(List.of(" , "), null))).isEqualTo(400);
        assertThat(status(() -> service.add(List.of("a@x.org"), "x".repeat(101)))).isEqualTo(400);

        when(repository.count()).thenReturn((long) MailingExtraRecipientService.MAX_RECIPIENTS);
        assertThat(status(() -> service.add(List.of("a@x.org"), null))).isEqualTo(409);
        assertThat(store).isEmpty();
    }

    @Test
    void only_invalid_text_adds_nothing_and_says_so() {
        var result = service.add(List.of("hello world"), null);

        assertThat(result.added()).isEmpty();
        assertThat(result.invalid()).containsExactly("hello", "world");
    }

    @Test
    void removing_an_unknown_recipient_is_a_404() {
        var added = service.add(List.of("a@x.org"), null).added().getFirst();

        service.remove(added.getId());
        verify(repository).delete(added);
        assertThat(status(() -> service.remove(99L))).isEqualTo(404);
    }
}
