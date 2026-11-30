package com.ktk.dukappservice.data.activity;

import com.ktk.dukappservice.data.activityitems.ActivityItemService;
import com.ktk.dukappservice.data.transactionitems.TransactionItemService;
import com.ktk.dukappservice.data.transactions.Transaction;
import com.ktk.dukappservice.data.transactions.TransactionService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Account;
import com.ktk.dukappservice.enums.TransactionType;
import com.ktk.dukappservice.service.TransactionServiceUtils;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ActivityServiceTest {

    private final ActivityRepository repository = mock(ActivityRepository.class);
    private final TransactionService transactionService = mock(TransactionService.class);
    private final ActivityItemService activityItemService = mock(ActivityItemService.class);
    private final ActivityService service = new ActivityService(repository, mock(TransactionItemService.class),
            transactionService, activityItemService, mock(TransactionServiceUtils.class));

    private Activity activity(boolean registeredInApp) {
        Activity activity = new Activity();
        activity.setId(42L);
        activity.setDescription("Ratiolab takarítás");
        activity.setAccount(Account.MYSHARE);
        activity.setTransactionType(TransactionType.HOURS);
        activity.setRegisteredInApp(registeredInApp);
        activity.setRegisteredInTeams(true);
        when(repository.findById(42L)).thenReturn(Optional.of(activity));
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
        return activity;
    }

    private static Transaction transactionOf(Long activityId) {
        Transaction transaction = new Transaction();
        transaction.setId(7L);
        transaction.setActivityId(activityId);
        return transaction;
    }

    @Test
    void registering_links_the_transaction_to_the_activity() {
        Activity activity = activity(false);
        when(transactionService.save(any())).thenAnswer(i -> {
            Transaction t = i.getArgument(0);
            t.setId(7L);
            return t;
        });
        when(activityItemService.findByActivity(42L)).thenReturn(Page.empty());

        service.registerActivity(activity, new User());

        ArgumentCaptor<Transaction> saved = ArgumentCaptor.forClass(Transaction.class);
        verify(transactionService).save(saved.capture());
        assertThat(saved.getValue().getActivityId()).isEqualTo(42L);
        assertThat(saved.getValue().getName()).isEqualTo("Ratiolab takarítás");
    }

    @Test
    void the_transaction_list_still_shows_the_transactions_own_id() {
        // the controllers copy with the default ModelMapper: "activityId" must not be taken for "id"
        Transaction transaction = transactionOf(42L);
        transaction.setName("Ratiolab takarítás");

        var dto = new org.modelmapper.ModelMapper().map(transaction, com.ktk.dukappservice.dto.TransactionDto.class);

        assertThat(dto.getId()).isEqualTo(7L);
        assertThat(dto.getName()).isEqualTo("Ratiolab takarítás");

        // and a transaction made by hand in the app gets no activity
        dto.setId(5L);
        Transaction fromApp = new org.modelmapper.ModelMapper().map(dto, Transaction.class);
        assertThat(fromApp.getId()).isEqualTo(5L);
        assertThat(fromApp.getActivityId()).isNull();
    }

    @Test
    void deleting_its_transaction_unmarks_the_activity_but_keeps_it_in_teams() {
        Activity activity = activity(true);

        Optional<Activity> changed = service.transactionDeleted(transactionOf(42L));

        assertThat(changed).contains(activity);
        assertThat(activity.isRegisteredInApp()).isFalse();
        assertThat(activity.isRegisteredInTeams()).isTrue(); // registering again won't send it to SharePoint twice
        verify(repository).save(activity);
    }

    @Test
    void a_transaction_made_by_hand_or_before_the_link_changes_no_activity() {
        assertThat(service.transactionDeleted(transactionOf(null))).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test
    void an_activity_already_unmarked_or_gone_is_left_alone() {
        activity(false);
        assertThat(service.transactionDeleted(transactionOf(42L))).isEmpty();
        assertThat(service.transactionDeleted(transactionOf(99L))).isEmpty();
        verify(repository, never()).save(any());
    }
}
