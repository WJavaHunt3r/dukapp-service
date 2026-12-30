package com.ktk.dukappservice.data.join;

import com.ktk.dukappservice.data.church.Church;
import com.ktk.dukappservice.data.goals.Goal;
import com.ktk.dukappservice.data.paceuserround.PaceUserRound;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.rounds.RoundRepository;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.transactionitems.TransactionItem;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.JoinDto;
import com.ktk.dukappservice.dto.JoinResultDto;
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
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The competition with the real queries on H2 (no Spring context). */
class JoinServiceTest {
    private static final LocalDate U18 = LocalDate.of(2010, 5, 5);
    private static final LocalDate UNG = LocalDate.of(2000, 5, 5);

    private EntityManagerFactory emf;
    private EntityManager em;
    private TransactionTemplate tx;
    private JoinService service;
    private LocalDateTime now = LocalDateTime.of(2027, 1, 15, 12, 0);
    private Church church;
    private Church otherChurch;
    private Season season;
    private Round january;
    private int userNumber;

    @BeforeEach
    void setUp() {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:join;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
        factory.setPackagesToScan("com.ktk.dukappservice");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop", "hibernate.dialect", "org.hibernate.dialect.H2Dialect"));
        factory.afterPropertiesSet();
        emf = factory.getObject();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
        JpaRepositoryFactory repositories = new JpaRepositoryFactory(em);
        service = new JoinService(repositories.getRepository(JoinCompetitionRepository.class),
                repositories.getRepository(JoinMonthRepository.class), repositories.getRepository(RoundRepository.class), "Europe/Budapest") {
            @Override
            LocalDateTime now() {
                return now;
            }
        };
        tx.executeWithoutResult(t -> {
            church = church("Budapest"); // the first one, id 1
            otherChurch = church("Oslo");
            season = season(2027);
            january = round(1, 11);
        });
        assertThat(church.getId()).isEqualTo(JoinRules.CHURCH_ID);
    }

    @AfterEach
    void tearDown() {
        emf.close();
    }

    @Test
    void theRunningMonthIsCountedLive() {
        run(() -> {
            group(U18, 10, 9);
            group(UNG, 10, 9);
        });
        run(service::detectWinner);
        JoinDto.Month month = month(1);
        assertThat(month.state()).isEqualTo(JoinDto.State.RUNNING);
        assertThat(month.localGoal()).isEqualTo(11.0);
        assertThat(month.u18()).isEqualTo(new JoinDto.Group(10, 9, 90, 9, true, true, now));
        assertThat(month.winner()).isEqualTo(JoinWinner.U18);
        // Samvirk starts red
        assertThat(month.samvirkGreen()).isFalse();
        assertThat(month.ung()).isEqualTo(new JoinDto.Group(10, 9, 90, 9, true, false, null));
        assertThat(month.storedAt()).isNull();

        // Per month: February is still red
        assertThat(month(2).samvirkGreen()).isFalse();
        assertThat(month(2).state()).isEqualTo(JoinDto.State.UPCOMING);
        assertThat(month(2).u18()).isNull();
        assertThat(get().months()).hasSize(6);
    }

    @Test
    void u18WinsWhenItIsThereFirst() {
        List<User> u18 = new ArrayList<>();
        List<User> ung = new ArrayList<>();
        run(() -> {
            u18.addAll(group(U18, 10, 8));
            ung.addAll(group(UNG, 10, 8));
            service.setSamvirk(1, true);
        });
        run(service::detectWinner);
        assertThat(month(1).winner()).isNull();

        LocalDateTime first = now = LocalDateTime.of(2027, 1, 16, 9, 0);
        onTrack(u18.get(9), true);
        run(service::detectWinner);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.U18);

        now = LocalDateTime.of(2027, 1, 16, 9, 1);
        onTrack(ung.get(9), true);
        run(service::detectWinner);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.U18);
        assertThat(month(1).u18()).isEqualTo(new JoinDto.Group(10, 9, 90, 9, true, true, first));
        assertThat(month(1).ung()).isEqualTo(new JoinDto.Group(10, 9, 90, 9, true, false, now));

        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.U18);
        assertThat(month(1).ung().won()).isFalse();
    }

    @Test
    void ungWinsWhenItIsThereFirstWhicheverConditionComesLast() {
        List<User> u18 = new ArrayList<>();
        List<User> february = new ArrayList<>();
        run(() -> {
            u18.addAll(group(U18, 10, 8));
            group(UNG, 10, 9);
        });
        run(service::detectWinner);
        assertThat(month(1).winner()).isNull(); // 90 %, but red
        run(() -> service.setSamvirk(1, true)); // decides at once
        assertThat(month(1).winner()).isEqualTo(JoinWinner.UNG);
        onTrack(u18.get(9), true);
        run(service::detectWinner);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.UNG);

        // February: green first, the payment last
        run(() -> {
            round(2, 22);
            em.createQuery("SELECT u FROM User u ORDER BY u.id", User.class).getResultList().forEach(u -> {
                row(u, em.createQuery("SELECT r FROM Round r WHERE r.roundNumber = 2", Round.class).getSingleResult(), false);
                february.add(u);
            });
        });
        now = LocalDateTime.of(2027, 2, 5, 12, 0);
        run(() -> service.setSamvirk(2, true));
        assertThat(month(2).winner()).isNull();
        for (User user : february.subList(10, 19)) {
            assertThat(month(2).winner()).isNull();
            onTrack(user, true);
            run(service::detectWinner);
        }
        assertThat(month(2).winner()).isEqualTo(JoinWinner.UNG);
    }

    @Test
    void aGreenSamvirkAfterU18HasWonChangesNothingAndCantBeTakenBack() {
        run(() -> {
            group(U18, 10, 9);
            group(UNG, 10, 10);
        });
        // Nobody had looked yet: U18 was there before the switch, so this is no tie
        run(() -> service.setSamvirk(1, true));
        assertThat(month(1).winner()).isEqualTo(JoinWinner.U18);
        assertThat(month(1).ung().reachedAt()).isEqualTo(now);
        assertThat(month(1).ung().won()).isFalse();

        assertStatus(409, () -> service.setSamvirk(1, false));
        assertThat(month(1).samvirkGreen()).isTrue();
        assertStatus(409, () -> service.setSamvirk(2, true)); // not started
        now = LocalDateTime.of(2027, 2, 5, 12, 0);
        assertThat(month(2).samvirkGreen()).isFalse();
        run(() -> service.setSamvirk(2, false)); // red already
        assertStatus(409, () -> service.setSamvirk(1, false)); // nor when it is over
    }

    @Test
    void theWinnerStaysWhenItDropsBelowNinetyPercent() {
        List<User> u18 = new ArrayList<>();
        run(() -> {
            u18.addAll(group(U18, 10, 9));
            group(UNG, 10, 8);
            service.setSamvirk(1, true);
        });
        LocalDateTime first = now;
        now = now.plusDays(1);
        onTrack(u18.get(0), false);
        run(service::detectWinner);
        // The real figure, and still the winner
        assertThat(month(1).u18()).isEqualTo(new JoinDto.Group(10, 8, 80, 9, false, true, first));
        now = now.plusDays(1);
        onTrack(u18.get(0), true);
        run(service::detectWinner);
        assertThat(month(1).u18().reachedAt()).isEqualTo(first);

        onTrack(u18.get(0), false);
        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        assertThat(month(1).u18().percentage()).isEqualTo(80);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.U18);
    }

    @Test
    void bothAtOnceIsATieForTheAdmin() {
        List<User> last = new ArrayList<>();
        run(() -> {
            last.add(group(U18, 10, 8).get(9));
            last.add(group(UNG, 10, 8).get(9));
            service.setSamvirk(1, true);
        });
        assertStatus(409, () -> service.setWinner(1, JoinWinner.U18)); // nobody is there yet
        last.forEach(u -> onTrack(u, true)); // one recalculation
        run(service::detectWinner);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.TIE);
        assertThat(month(1).u18().won()).isFalse();
        assertThat(month(1).ung().won()).isFalse();

        assertStatus(409, () -> service.setWinner(1, JoinWinner.NOBODY)); // still running
        run(() -> service.setWinner(1, JoinWinner.UNG));
        run(service::detectWinner);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.UNG);
        assertThat(month(1).winnerByAdmin()).isTrue();
        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.UNG);
    }

    @Test
    void anUndecidedTieOutlivesTheMonth() {
        run(() -> {
            group(U18, 1, 0);
            group(UNG, 1, 0);
            service.setSamvirk(1, true);
        });
        run(() -> em.createQuery("UPDATE PaceUserRound p SET p.localOnTrack = true").executeUpdate());
        run(service::detectWinner);
        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.TIE);
        run(() -> service.setWinner(1, JoinWinner.U18));
        assertThat(month(1).winner()).isEqualTo(JoinWinner.U18);
    }

    @Test
    void nobodyWinsWhenNeitherGotThereAndLateBookingsDontChangeThat() {
        run(() -> {
            group(U18, 10, 8);
            group(UNG, 10, 10); // but red
        });
        run(service::detectWinner);
        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        run(() -> em.createQuery("UPDATE PaceUserRound p SET p.localOnTrack = true").executeUpdate());
        run(service::detectWinner);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.NOBODY);
        assertThat(month(1).u18().reachedAt()).isNull();
    }

    @Test
    void onlyTheChurchsPeopleWithAGoalCompete() {
        run(() -> {
            person(U18, church, 100_000, true);
            person(UNG, church, 100_000, false);
            person(U18, otherChurch, 100_000, true);
            person(U18, null, 100_000, true);
            person(U18, church, null, true);
            person(U18, church, 0, true);
            person(null, church, 100_000, true);
            person(LocalDate.of(1980, 1, 1), church, 100_000, true);
            person(LocalDate.of(2016, 1, 1), church, 100_000, true);
        });
        assertThat(month(1).u18()).isEqualTo(new JoinDto.Group(1, 1, 100, 1, true, false, null)); // not looked for a winner yet
        assertThat(month(1).ung()).isEqualTo(new JoinDto.Group(1, 0, 0, 1, false, false, null));
        var admin = tx.execute(t -> service.getForAdmin());
        assertThat(admin.withoutBirthDate()).isEqualTo(1);
        assertThat(admin.otherAges()).isEqualTo(2);
        assertThat(admin.join().u18Competitors()).isEqualTo(1);
    }

    @Test
    void withoutARoundOrPeopleNothingIsWon() {
        now = LocalDateTime.of(2026, 12, 30, 12, 0);
        assertThat(get().months()).allSatisfy(m -> assertThat(m.state()).isEqualTo(JoinDto.State.UPCOMING));

        now = LocalDateTime.of(2027, 1, 5, 12, 0);
        assertThat(month(1).u18()).isEqualTo(new JoinDto.Group(0, 0, 0, 0, false, false, null));

        // February has no round
        now = LocalDateTime.of(2027, 2, 5, 12, 0);
        run(() -> person(U18, church, 100_000, true));
        assertThat(month(2).measured()).isFalse();
        assertThat(month(2).u18()).isEqualTo(new JoinDto.Group(1, 0, 0, 1, false, false, null));
        now = LocalDateTime.of(2027, 3, 5, 12, 0);
        run(service::storeFinishedMonths);
        assertThat(month(2).state()).isEqualTo(JoinDto.State.FINISHED);
        assertThat(month(2).u18()).isNull();
        assertStatus(409, () -> service.recalculate(2));
    }

    @Test
    void aFinishedMonthIsStoredAndLaterChangesDontTouchIt() {
        List<User> u18 = new ArrayList<>();
        run(() -> {
            u18.addAll(group(U18, 10, 8));
            group(UNG, 10, 10);
        });
        run(service::storeFinishedMonths);
        assertThat(month(1).storedAt()).isNull(); // not over yet

        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        JoinDto.Month stored = month(1);
        assertThat(stored.state()).isEqualTo(JoinDto.State.FINISHED);
        assertThat(stored.storedAt()).isEqualTo(now);
        assertThat(stored.u18()).isEqualTo(new JoinDto.Group(10, 8, 80, 9, false, false, null));
        assertThat(stored.ung().won()).isFalse(); // red: neither won

        // The rows are recalculated with February's money, somebody new gets a goal
        run(() -> {
            em.createQuery("UPDATE PaceUserRound p SET p.localOnTrack = true").executeUpdate();
            person(U18, church, 100_000, true);
        });
        now = LocalDateTime.of(2027, 2, 10, 12, 0);
        run(service::storeFinishedMonths);
        assertThat(month(1)).isEqualTo(stored);

        // Neither does the Samvirk make a winner once the month is over; the admin does
        run(() -> service.setSamvirk(1, true));
        assertThat(month(1).winner()).isEqualTo(JoinWinner.NOBODY);
        run(() -> service.setWinner(1, JoinWinner.UNG));
        assertThat(month(1).winner()).isEqualTo(JoinWinner.UNG);
        assertThat(month(1).winnerByAdmin()).isTrue();
        assertThat(month(1).ung().won()).isTrue();
        assertThat(month(1).ung().onTrack()).isEqualTo(10);
        assertThat(month(1).u18()).isEqualTo(stored.u18());
    }

    @Test
    void recalculatingCountsLatePaymentsButNotTheNextMonthsMoney() {
        User late = tx.execute(t -> person(U18, church, 100_000, false));
        User next = tx.execute(t -> person(U18, church, 100_000, false));
        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        assertThat(month(1).u18().onTrack()).isZero();
        assertStatus(409, () -> service.recalculate(2)); // running

        run(() -> {
            Round february = round(2, 22);
            credit(late, january, 11_000);
            credit(next, february, 50_000);
            // As the recalculated rows look: February's money counted into January
            em.createQuery("UPDATE PaceUserRound p SET p.localOnTrack = true").executeUpdate();
        });
        now = LocalDateTime.of(2027, 2, 10, 12, 0);
        run(() -> service.recalculate(1));
        assertThat(month(1).u18().onTrack()).isEqualTo(1);
        assertThat(month(1).winner()).isEqualTo(JoinWinner.NOBODY);
    }

    @Test
    void couplesCountTogetherAndGoalsAboveAHundredPercentNeedANextGoal() {
        run(() -> {
            User husband = person(UNG, church, 100_000, false);
            User wife = person(UNG, church, 100_000, false);
            husband.setSpouseId(wife.getId());
            wife.setSpouseId(husband.getId());
            credit(husband, january, 22_000); // 11 % of both goals
            Round february = round(2, 110);
            credit(husband, february, 178_000); // 100 %
            Goal next = new Goal();
            next.setSeason(season(2028));
            next.setUser(wife);
            next.setGoal(100_000);
            em.persist(next);
        });
        now = LocalDateTime.of(2027, 3, 10, 12, 0);
        run(service::storeFinishedMonths); // days late, so from the bookings
        assertThat(month(1).ung().onTrack()).isEqualTo(2);
        assertThat(month(2).ung().onTrack()).isEqualTo(1); // the wife needs 110 %
    }

    @Test
    void anAdminCorrectsAFinishedMonth() {
        run(() -> group(U18, 10, 8));
        assertStatus(409, () -> service.correct(1, new JoinResultDto(10, 9, 0, 0)));
        now = LocalDateTime.of(2027, 2, 1, 0, 1);
        run(service::storeFinishedMonths);
        assertStatus(400, () -> service.correct(1, new JoinResultDto(10, 11, 0, 0)));
        run(() -> service.correct(1, new JoinResultDto(10, 9, 5, 5)));
        assertThat(month(1).corrected()).isTrue();
        run(service::storeFinishedMonths);
        assertThat(month(1).u18().onTrack()).isEqualTo(9);
        // The counts don't choose the winner
        assertThat(month(1).winner()).isEqualTo(JoinWinner.NOBODY);
        assertStatus(400, () -> service.setWinner(1, JoinWinner.TIE));
        run(() -> service.setWinner(1, JoinWinner.U18));
        assertThat(month(1).u18().won()).isTrue();
        run(() -> service.setWinner(1, JoinWinner.NOBODY));
        assertThat(month(1).u18().won()).isFalse();
    }

    @Test
    void theEndDateDecidesTheMonths() {
        run(() -> {
            round(6, 66);
            service.setEndDate(LocalDate.of(2027, 6, 15));
            person(U18, church, 100_000, true);
        });
        now = LocalDateTime.of(2027, 6, 15, 23, 0);
        assertThat(month(6).state()).isEqualTo(JoinDto.State.RUNNING);
        now = LocalDateTime.of(2027, 6, 16, 0, 1);
        run(service::storeFinishedMonths);
        assertThat(month(6).storedAt()).isEqualTo(now);

        // Moved on: June goes on, and is stored again when it is really over
        assertThat(month(6).winner()).isEqualTo(JoinWinner.NOBODY);
        run(() -> service.setEndDate(LocalDate.of(2027, 7, 31)));
        assertThat(month(6).winner()).isNull();
        run(service::detectWinner);
        assertThat(month(6).winner()).isEqualTo(JoinWinner.U18);
        assertThat(get().months()).hasSize(7);
        assertThat(month(6).state()).isEqualTo(JoinDto.State.RUNNING);
        assertThat(month(6).storedAt()).isNull();
        now = LocalDateTime.of(2027, 7, 1, 0, 1);
        run(service::storeFinishedMonths);
        assertThat(month(6).storedAt()).isEqualTo(now);

        assertStatus(400, () -> service.setEndDate(LocalDate.of(2028, 1, 1)));
        assertStatus(404, () -> service.setSamvirk(8, true));
    }

    private JoinDto get() {
        return tx.execute(t -> service.get());
    }

    private JoinDto.Month month(int number) {
        return get().months().get(number - 1);
    }

    private void run(Runnable action) {
        tx.executeWithoutResult(t -> action.run());
    }

    private void assertStatus(int status, Runnable action) {
        assertThatThrownBy(() -> run(action)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    private List<User> group(LocalDate birthDate, int count, int onTrack) {
        List<User> users = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            users.add(person(birthDate, church, 100_000, i < onTrack));
        }
        return users;
    }

    private User person(LocalDate birthDate, Church church, Integer goal, boolean onTrack) {
        User user = new User();
        user.setFirstname("Anna");
        user.setLastname("Teszt");
        user.setUsername("user" + ++userNumber);
        user.setPassword("x");
        user.setRole(Role.USER);
        user.setMyShareID(500000L + userNumber);
        user.setBirthDate(birthDate);
        user.setChurch(church);
        em.persist(user);
        if (goal != null) {
            Goal g = new Goal();
            g.setSeason(season);
            g.setUser(user);
            g.setGoal(goal);
            em.persist(g);
        }
        for (Round round : em.createQuery("SELECT r FROM Round r", Round.class).getResultList()) {
            row(user, round, onTrack);
        }
        return user;
    }

    private void row(User user, Round round, boolean onTrack) {
        PaceUserRound row = new PaceUserRound();
        row.setRound(round);
        row.setUser(user);
        row.setLocalOnTrack(onTrack);
        em.persist(row);
    }

    private void onTrack(User user, boolean onTrack) {
        run(() -> em.createQuery("UPDATE PaceUserRound p SET p.localOnTrack = ?1 WHERE p.user.id = ?2")
                .setParameter(1, onTrack).setParameter(2, user.getId()).executeUpdate());
    }

    private void credit(User user, Round round, int credit) {
        TransactionItem item = new TransactionItem();
        item.setTransactionId(1L);
        item.setDescription("x");
        item.setUser(user);
        item.setRound(round);
        item.setCredit(credit);
        item.setTransactionType(TransactionType.CREDIT);
        item.setAccount(Account.MYSHARE);
        em.persist(item);
    }

    private Church church(String name) {
        return persist(() -> {
            Church c = new Church();
            c.setChurchName(name);
            c.setCountry("x");
            return c;
        });
    }

    private Season season(int year) {
        return persist(() -> {
            Season s = new Season();
            s.setSeasonYear(year);
            s.setStartDate(LocalDate.of(year, 1, 1));
            s.setEndDate(LocalDate.of(year, 12, 31));
            return s;
        });
    }

    private Round round(int month, double localGoal) {
        return persist(() -> {
            Round r = new Round();
            r.setSeason(season);
            r.setRoundNumber(month);
            r.setStartDateTime(LocalDateTime.of(2027, month, 1, 0, 0));
            r.setEndDateTime(LocalDate.of(2027, month, 1).plusMonths(1).atStartOfDay().minusMinutes(1));
            r.setMyShareGoal(localGoal);
            r.setLocalMyShareGoal(localGoal);
            r.setSamvirkGoal(0);
            r.setSamvirkChurchGoal(0);
            r.setActiveRound(true);
            return r;
        });
    }

    private <T> T persist(Supplier<T> entity) {
        T created = entity.get();
        em.persist(created);
        return created;
    }
}
