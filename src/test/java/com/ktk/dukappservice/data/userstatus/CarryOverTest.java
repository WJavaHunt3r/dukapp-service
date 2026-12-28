package com.ktk.dukappservice.data.userstatus;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.goals.Goal;
import com.ktk.dukappservice.data.goals.GoalRepository;
import com.ktk.dukappservice.data.goals.GoalService;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundRepository;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonRepository;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.data.transactionitems.TransactionItem;
import com.ktk.dukappservice.data.transactionitems.TransactionItemRepository;
import com.ktk.dukappservice.data.transactionitems.TransactionItemService;
import com.ktk.dukappservice.data.transactions.TransactionRepository;
import com.ktk.dukappservice.data.transactions.TransactionService;
import com.ktk.dukappservice.data.usercamps.UserCamp;
import com.ktk.dukappservice.data.usercamps.UserCampRepository;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Account;
import com.ktk.dukappservice.enums.Role;
import com.ktk.dukappservice.enums.TransactionType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The leftover of a season as a transaction of the next one, with the real queries on H2 (no Spring context). */
class CarryOverTest {
    private EntityManagerFactory emf;
    private EntityManager em;
    private TransactionTemplate tx;
    private TransactionItemRepository items;
    private TransactionItemService itemService;
    private TransactionRepository transactions;
    private GoalRepository goals;
    private CampRepository camps;
    private UserCampRepository registrations;
    private int today = 2027;
    private UserStatusService service;
    private User user;
    private Season s2025;
    private Season s2026;
    private Season s2027;
    private Season s2028;
    private Round round2026;

    @BeforeEach
    void setUp() {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:carryover;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
        factory.setPackagesToScan("com.ktk.dukappservice");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop", "hibernate.dialect", "org.hibernate.dialect.H2Dialect"));
        factory.afterPropertiesSet();
        emf = factory.getObject();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
        JpaRepositoryFactory repositories = new JpaRepositoryFactory(em);
        items = repositories.getRepository(TransactionItemRepository.class);
        transactions = repositories.getRepository(TransactionRepository.class);
        goals = repositories.getRepository(GoalRepository.class);
        camps = repositories.getRepository(CampRepository.class);
        registrations = repositories.getRepository(UserCampRepository.class);
        itemService = new TransactionItemService(items);
        service = new UserStatusService(repositories.getRepository(UserStatusRepository.class),
                new GoalService(repositories.getRepository(GoalRepository.class)), itemService,
                new SeasonService(repositories.getRepository(SeasonRepository.class)),
                new CarryOverService(items, itemService, transactions, new TransactionService(transactions),
                        repositories.getRepository(RoundRepository.class)),
                new ShortfallService(goals, camps, registrations, "Europe/Budapest") {
                    @Override
                    int currentYear() {
                        return today;
                    }
                });
        tx.executeWithoutResult(t -> {
            s2025 = season(2025);
            s2026 = season(2026);
            s2027 = season(2027);
            s2028 = season(2028);
            round2026 = round(s2026, 12);
            User u = new User();
            u.setFirstname("Anna");
            u.setLastname("Teszt");
            u.setUsername("anna");
            u.setPassword("x");
            u.setRole(Role.USER);
            u.setMyShareID(500001L);
            u.setBaseMyShareCredit(1000);
            user = em.merge(u);
        });
    }

    @AfterEach
    void tearDown() {
        emf.close();
    }

    @Test
    void theLeftoverIsBookedOnceAndFollowsLateBookings() {
        tx.executeWithoutResult(t -> {
            Round second = round(s2027, 2);
            Round first = round(s2027, 1);
            goal(s2026, 100_000);
            goal(s2027, 200_000);
            credit(round2026, 119_000); // + 1000 base credit, as there is no 2025 status
            credit(first, 5_000);
            service.createUserStatus(user, 100_000, s2026);
            service.createUserStatus(user, 200_000, s2027);

            assertThat(status(2027).getTransactions()).isEqualTo(25_000);
            TransactionItem item = carryOver(2027).getFirst();
            assertThat(item.getCredit()).isEqualTo(20_000);
            assertThat(item.getRound().getId()).isEqualTo(first.getId());
            assertThat(item.getDescription()).isEqualTo("Áthozat 2026-ból");
            assertThat(item.getPoints()).isZero();
            // Not credit of the round, which only has the payment
            assertThat(itemService.sumCreditsByUserAndRound(user, first)).isEqualTo(5_000);
            assertThat(itemService.sumCreditsByUserAndRound(user, second)).isNull();

            // Repeating changes nothing, a late 2026 booking changes the same item and the 2027 status
            service.calculateUserStatus(user, s2027);
            credit(round2026, 7_000);
            service.calculateUserStatus(user, s2026);
            assertThat(carryOver(2027)).singleElement().satisfies(i -> {
                assertThat(i.getId()).isEqualTo(item.getId());
                assertThat(i.getCredit()).isEqualTo(27_000);
            });
            assertThat(status(2027).getTransactions()).isEqualTo(32_000);
            assertThat(transactions.count()).isEqualTo(1);
        });
    }

    @Test
    void nothingIsLeftWhenTheGoalWasNotReached() {
        tx.executeWithoutResult(t -> {
            round(s2027, 1);
            goal(s2026, 100_000);
            goal(s2027, 200_000);
            credit(round2026, 50_000);
            service.createUserStatus(user, 200_000, s2027);

            assertThat(status(2027).getTransactions()).isZero();
            assertThat(carryOver(2027)).isEmpty();
            assertThat(goalOf(2027)).isEqualTo(249_000);
        });
    }

    @Test
    void aGoalIn2025AndAgainIn2027IsCountedFromTheTransactions() {
        tx.executeWithoutResult(t -> {
            // An out of date 2025 status: the transactions say 30 000 is left, not 1
            UserStatus old = new UserStatus();
            old.setUser(user);
            old.setSeason(s2025);
            old.setGoal(100_000);
            old.setTransactions(100_001);
            old.setTransition(1);
            old.setStatus(1.0);
            em.merge(old);
            goal(s2025, 100_000);
            credit(round(s2025, 12), 129_000); // + 1000 base credit
            round(s2027, 1);
            goal(s2027, 200_000);
            credit(round2026, 10_000);
            service.createUserStatus(user, 200_000, s2027);

            assertThat(status(2027).getTransactions()).isEqualTo(40_000);
            assertThat(carryOver(2027).getFirst().getCredit()).isEqualTo(40_000);
            assertThat(goalOf(2027)).isEqualTo(200_000);
        });
    }

    @Test
    void theShortfallRaisesTheNextGoalAndFollowsLateBookings() {
        tx.executeWithoutResult(t -> {
            round(s2027, 1);
            goal(s2026, 100_000);
            goal(s2027, 200_000);
            credit(round2026, 69_000); // + 1000 base credit
            service.createUserStatus(user, 100_000, s2026);
            service.createUserStatus(user, 200_000, s2027);

            assertThat(goalOf(2027)).isEqualTo(230_000);
            assertThat(status(2027).getGoal()).isEqualTo(230_000);
            assertThat(status(2027).getTransactions()).isZero();
            UserCamp owed = registrations.findLeftover(user.getId(), 2027).orElseThrow();
            assertThat(owed.getPrice()).isEqualTo(30_000);
            assertThat(owed.isParticipates()).isTrue();
            assertThat(owed.getCamp().getCampName()).isEqualTo("Hátralék 2026-ból");
            // Not offered as a camp
            assertThat(camps.fetchByQuery(2027, org.springframework.data.domain.Pageable.unpaged())).isEmpty();

            service.calculateUserStatus(user, s2027);
            assertThat(goalOf(2027)).isEqualTo(230_000);

            credit(round2026, 10_000);
            service.calculateUserStatus(user, s2026);
            assertThat(goalOf(2027)).isEqualTo(220_000);

            // Paid in full, and more
            credit(round2026, 25_000);
            service.calculateUserStatus(user, s2026);
            em.flush();
            assertThat(goalOf(2027)).isEqualTo(200_000);
            assertThat(registrations.findLeftover(user.getId(), 2027)).isEmpty();
            assertThat(status(2027).getTransactions()).isEqualTo(5_000);
        });
    }

    @Test
    void nothingIsOwedWhileTheSeasonIsStillRunning() {
        today = 2026;
        tx.executeWithoutResult(t -> {
            goal(s2026, 100_000);
            goal(s2027, 200_000);
            service.createUserStatus(user, 200_000, s2027);
            assertThat(goalOf(2027)).isEqualTo(200_000);

            today = 2027;
            service.calculateUserStatus(user, s2027);
            assertThat(goalOf(2027)).isEqualTo(299_000);
        });
    }

    @Test
    void theShortfallPassesASeasonWithoutAGoalAndIsNotCountedTwice() {
        today = 2028;
        tx.executeWithoutResult(t -> {
            goal(s2026, 100_000);
            goal(s2028, 50_000);
            credit(round2026, 69_000);
            credit(round(s2027, 1), 10_000);
            service.createUserStatus(user, 50_000, s2028);
            // 30 000 short in 2026, 10 000 of it paid in 2027
            assertThat(goalOf(2028)).isEqualTo(70_000);

            // With a 2027 goal the 30 000 is part of that goal: 40 000 + 30 000 - 10 000 is owed
            goal(s2027, 40_000);
            service.createUserStatus(user, 40_000, s2027);
            assertThat(goalOf(2027)).isEqualTo(70_000);
            assertThat(goalOf(2028)).isEqualTo(110_000);
        });
    }

    @Test
    void goalsFromCampsContainTheShortfallOnce() {
        tx.executeWithoutResult(t -> {
            goal(s2026, 100_000);
            goal(s2027, 60_000);
            credit(round2026, 69_000);
            Camp summer = new Camp();
            summer.setSeason(s2027);
            summer.setCampName("Summer");
            summer.setCampDate(LocalDate.of(2027, 7, 1));
            summer.setFinanceCheckDate(LocalDate.of(2027, 6, 1));
            summer.setU18BrunstadFee(0);
            summer.setU18LocalFee(0);
            summer.setO18BrunstadFee(0);
            summer.setO18LocalFee(0);
            UserCamp registration = new UserCamp();
            registration.setUser(user);
            registration.setCamp(em.merge(summer));
            registration.setPrice(60_000);
            registration.setParticipates(true);
            em.merge(registration);
            service.createUserStatus(user, 60_000, s2027);
            em.flush();

            Object[] row = registrations.sumPricesPerUser(2027).getFirst();
            assertThat(((Number) row[1]).intValue()).isEqualTo(90_000).isEqualTo(goalOf(2027));
            assertThat(((Number) row[2]).intValue()).isEqualTo(1);
        });
    }

    @Test
    void withoutARoundTheStatusHasTheLeftoverAndItIsBookedLater() {
        tx.executeWithoutResult(t -> {
            goal(s2026, 100_000);
            goal(s2027, 200_000);
            credit(round2026, 109_000);
            service.createUserStatus(user, 200_000, s2027);
            assertThat(status(2027).getTransactions()).isEqualTo(10_000);
            assertThat(carryOver(2027)).isEmpty();

            round(s2027, 1);
            service.calculateUserStatus(user, s2027);
            assertThat(status(2027).getTransactions()).isEqualTo(10_000);
            assertThat(carryOver(2027)).hasSize(1);
        });
    }

    @Test
    void theLeftoverRunsThroughSeveralSeasonsAndGoesWithTheStatus() {
        tx.executeWithoutResult(t -> {
            round(s2027, 1);
            round(s2028, 1);
            goal(s2026, 100_000);
            Goal goal2027 = goal(s2027, 15_000);
            goal(s2028, 50_000);
            credit(round2026, 119_000);
            service.createUserStatus(user, 15_000, s2027);
            service.createUserStatus(user, 50_000, s2028);
            assertThat(status(2028).getTransactions()).isEqualTo(5_000);

            // Deleting 2027's goal, as GoalController does it
            em.remove(em.contains(goal2027) ? goal2027 : em.merge(goal2027));
            service.deleteById(status(2027).getId());
            em.flush();
            service.calculateUserStatus(user, s2027);
            assertThat(carryOver(2027)).isEmpty();
            assertThat(status(2028).getTransactions()).isEqualTo(20_000);
        });
    }

    @Test
    void seasonsBefore2027KeepTheOldRule() {
        tx.executeWithoutResult(t -> {
            goal(s2026, 100_000);
            credit(round2026, 50_000);
            service.createUserStatus(user, 100_000, s2026);

            assertThat(status(2026).getTransactions()).isEqualTo(51_000);
            assertThat(carryOver(2026)).isEmpty();
        });
    }

    @Test
    void clientsGetATypeTheyKnow() {
        assertThat(TransactionType.forClients(TransactionType.CARRY_OVER)).isEqualTo(TransactionType.CREDIT);
        assertThat(TransactionType.forClients(TransactionType.HOURS)).isEqualTo(TransactionType.HOURS);
        assertThat(TransactionType.forClients(null)).isNull();
    }

    private UserStatus status(int year) {
        em.flush();
        return service.findByUserIdAndSeason(user.getId(), year).orElseThrow();
    }

    private int goalOf(int year) {
        em.flush();
        return goals.findByUserAndSeasonSeasonYearOrUserSpouse(user, year).orElseThrow().getGoal();
    }

    private List<TransactionItem> carryOver(int year) {
        return items.findByUserAndSeasonYearAndType(user, year, TransactionType.CARRY_OVER);
    }

    private Season season(int year) {
        Season season = new Season();
        season.setSeasonYear(year);
        return em.merge(season);
    }

    private Round round(Season season, int number) {
        Round round = new Round();
        round.setSeason(season);
        round.setRoundNumber(number);
        round.setMyShareGoal(50.0);
        round.setSamvirkGoal(0);
        round.setSamvirkChurchGoal(0);
        return em.merge(round);
    }

    private Goal goal(Season season, int amount) {
        Goal goal = new Goal();
        goal.setUser(user);
        goal.setSeason(season);
        goal.setGoal(amount);
        return em.merge(goal);
    }

    private void credit(Round round, int amount) {
        TransactionItem item = new TransactionItem();
        item.setTransactionId(1L);
        item.setUser(user);
        item.setCreateUser(user);
        item.setRound(round);
        item.setDescription("Payment");
        item.setTransactionDate(LocalDate.of(2026, 12, 1));
        item.setTransactionType(TransactionType.CREDIT);
        item.setAccount(Account.MYSHARE);
        item.setCredit(amount);
        itemService.save(item);
        em.flush();
    }
}
