package com.ktk.dukappservice.data.userstatus;

import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundRepository;
import com.ktk.dukappservice.data.transactionitems.TransactionItem;
import com.ktk.dukappservice.data.transactionitems.TransactionItemRepository;
import com.ktk.dukappservice.data.transactionitems.TransactionItemService;
import com.ktk.dukappservice.data.transactions.Transaction;
import com.ktk.dukappservice.data.transactions.TransactionRepository;
import com.ktk.dukappservice.data.transactions.TransactionService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Account;
import com.ktk.dukappservice.enums.TransactionType;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Books what a user has left from the previous season as one {@link TransactionType#CARRY_OVER} item in the first
 * round of the season, so it can be seen among their transactions. {@link UserStatusService} works out the amount and
 * calls this on every recalculation: the item is created, changed or removed to match, never duplicated.
 */
@Service
public class CarryOverService {
    /** The first season that starts with a carry-over item; earlier ones use {@code UserStatus.transition}. */
    public static final int FIRST_SEASON = 2027;

    private final TransactionItemRepository itemRepository;
    private final TransactionItemService itemService;
    private final TransactionRepository transactionRepository;
    private final TransactionService transactionService;
    private final RoundRepository roundRepository;

    public CarryOverService(TransactionItemRepository itemRepository, TransactionItemService itemService,
                            TransactionRepository transactionRepository, TransactionService transactionService,
                            RoundRepository roundRepository) {
        this.itemRepository = itemRepository;
        this.itemService = itemService;
        this.transactionRepository = transactionRepository;
        this.transactionService = transactionService;
        this.roundRepository = roundRepository;
    }

    public static boolean appliesTo(int seasonYear) {
        return seasonYear >= FIRST_SEASON;
    }

    /**
     * Makes the user's carry-over item of the season match the amount (0 = no item). Without a round in the season
     * nothing can be booked yet; the first recalculation after the round was made does it.
     */
    public void book(User user, int seasonYear, int amount) {
        List<TransactionItem> items = itemRepository.findByUserAndSeasonYearAndType(user, seasonYear, TransactionType.CARRY_OVER);
        Optional<Round> round = amount > 0
                ? roundRepository.findActiveOfSeason(seasonYear, PageRequest.of(0, 1)).stream().findFirst()
                : Optional.empty();
        if (round.isEmpty()) {
            itemRepository.deleteAll(items);
            return;
        }
        if (items.size() > 1) {
            itemRepository.deleteAll(items.subList(1, items.size()));
        }
        TransactionItem item = items.isEmpty() ? newItem(user, seasonYear) : items.getFirst();
        boolean sameRound = item.getRound() != null && Objects.equals(item.getRound().getId(), round.get().getId());
        if (sameRound && Objects.equals(item.getCredit(), amount)) {
            return;
        }
        item.setRound(round.get());
        item.setCredit(amount);
        itemService.save(item);
    }

    private TransactionItem newItem(User user, int seasonYear) {
        TransactionItem item = new TransactionItem();
        item.setTransactionId(transactionOf(seasonYear).getId());
        item.setUser(user);
        // The app needs a creator on every item, and nobody books these by hand
        item.setCreateUser(user);
        item.setDescription(name(seasonYear));
        item.setTransactionDate(LocalDate.of(seasonYear, 1, 1));
        item.setTransactionType(TransactionType.CARRY_OVER);
        item.setAccount(Account.MYSHARE);
        return item;
    }

    /** The transaction all of a season's items belong to. Rounds are calculated in several threads. */
    private synchronized Transaction transactionOf(int seasonYear) {
        return transactionRepository.findFirstByTransactionTypeAndNameOrderById(TransactionType.CARRY_OVER, name(seasonYear))
                .orElseGet(() -> {
                    Transaction transaction = new Transaction();
                    transaction.setName(name(seasonYear));
                    transaction.setAccount(Account.MYSHARE);
                    transaction.setTransactionType(TransactionType.CARRY_OVER);
                    return transactionService.save(transaction);
                });
    }

    static String name(int seasonYear) {
        return "Áthozat " + fromYear(seasonYear - 1);
    }

    /** "2026-ból", "2027-ből". */
    static String fromYear(int year) {
        return year + "-" + fromSuffix(year);
    }

    /** The Hungarian ending follows the last spoken word of the year. */
    private static String fromSuffix(int year) {
        int lastDigit = year % 10;
        if (lastDigit != 0) {
            return List.of(3, 6, 8).contains(lastDigit) ? "ból" : "ből";
        }
        return List.of(20, 30, 60, 80, 0).contains(year % 100) ? "ból" : "ből";
    }
}
