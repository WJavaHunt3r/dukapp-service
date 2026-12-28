package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.goals.Goal;
import com.ktk.dukappservice.data.goals.GoalRepository;
import com.ktk.dukappservice.data.paceteam.PaceTeam;
import com.ktk.dukappservice.data.paceuserround.PaceUserRound;
import com.ktk.dukappservice.data.paceuserround.PaceUserRoundRepository;
import com.ktk.dukappservice.data.rounds.Round;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The camp registration, camp goal and round count queries against an in-memory H2 database (plain Hibernate,
 * no Spring context).
 */
class UserCampRepositoryTest {
    private static EntityManagerFactory emf;
    private static final AtomicInteger counter = new AtomicInteger();

    @BeforeAll
    static void startDatabase() {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:usercamps;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
        factory.setPackagesToScan("com.ktk.dukappservice");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop", "hibernate.dialect", "org.hibernate.dialect.H2Dialect"));
        factory.afterPropertiesSet();
        emf = factory.getObject();
    }

    @AfterAll
    static void stopDatabase() {
        emf.close();
    }

    @Test
    void registrationQueriesAndGoalSums() {
        EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        JpaRepositoryFactory repositories = new JpaRepositoryFactory(em);
        UserCampRepository userCamps = repositories.getRepository(UserCampRepository.class);
        GoalRepository goals = repositories.getRepository(GoalRepository.class);
        new TransactionTemplate(new JpaTransactionManager(emf)).executeWithoutResult(status -> {
            Season next = season(em, 2050);
            Season other = season(em, 2051);
            Camp summer = camp(em, next, "Summer");
            Camp easter = camp(em, next, "Easter");
            Camp later = camp(em, other, "Later");
            User anna = user(em);
            User bela = user(em);
            User cili = user(em);
            userCamp(em, anna, summer, 100, true);
            userCamp(em, anna, easter, 50, true);
            userCamp(em, anna, later, 1000, true);
            userCamp(em, bela, summer, 70, false);
            userCamp(em, cili, easter, 30, true);
            Goal goal = new Goal();
            goal.setUser(anna);
            goal.setSeason(next);
            goal.setGoal(10);
            em.merge(goal);
            em.flush();

            Map<Long, Long> sums = userCamps.sumPricesPerUser(2050).stream()
                    .collect(Collectors.toMap(r -> ((Number) r[0]).longValue(), r -> ((Number) r[1]).longValue()));
            assertThat(sums).containsOnly(Map.entry(anna.getId(), 150L), Map.entry(cili.getId(), 30L));

            List<String> pairs = userCamps.findUserAndCampIds(List.of(summer.getId())).stream()
                    .map(r -> r[0] + ":" + r[1]).toList();
            assertThat(pairs).containsExactlyInAnyOrder(anna.getId() + ":" + summer.getId(), bela.getId() + ":" + summer.getId());

            assertThat(userCamps.existsByUserAndCamp(cili, easter)).isTrue();
            assertThat(userCamps.existsByUserAndCamp(cili, summer)).isFalse();
            assertThat(userCamps.existsByCamp(later)).isTrue();

            // A user's registrations of some seasons; a season's camps in date order
            assertThat(userCamps.findByUserIdAndSeasonYears(anna.getId(), List.of(2050)))
                    .extracting(uc -> uc.getCamp().getCampName()).containsExactlyInAnyOrder("Summer", "Easter");
            assertThat(userCamps.findByUserIdAndSeasonYears(anna.getId(), List.of(2050, 2051))).hasSize(3);
            assertThat(userCamps.findByUserIdAndSeasonYears(bela.getId(), List.of(2051))).isEmpty();
            com.ktk.dukappservice.data.camps.CampRepository campRepository = repositories.getRepository(com.ktk.dukappservice.data.camps.CampRepository.class);
            easter.setCampDate(LocalDate.of(2050, 4, 1));
            em.merge(easter);
            em.flush();
            assertThat(campRepository.findBySeasonYear(2050)).extracting(Camp::getCampName).containsExactly("Easter", "Summer");

            assertThat(goals.findAllBySeasonYear(2050)).extracting(Goal::getGoal).containsExactly(10);
            assertThat(goals.existsByUserIdAndSeasonYear(anna.getId(), 2050)).isTrue();
            assertThat(goals.existsByUserIdAndSeasonYear(anna.getId(), 2051)).isFalse();
        });
    }

    @Test
    void theGoalPlanRunsOnTheRealQueries() {
        EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        JpaRepositoryFactory repositories = new JpaRepositoryFactory(em);
        UserCampRepository userCamps = repositories.getRepository(UserCampRepository.class);
        GoalRepository goals = repositories.getRepository(GoalRepository.class);
        com.ktk.dukappservice.data.users.UserRepository users = repositories.getRepository(com.ktk.dukappservice.data.users.UserRepository.class);
        com.ktk.dukappservice.data.seasons.SeasonService seasons = org.mockito.Mockito.mock(com.ktk.dukappservice.data.seasons.SeasonService.class);
        com.ktk.dukappservice.data.goals.CampGoalService service = new com.ktk.dukappservice.data.goals.CampGoalService(goals, userCamps, users,
                seasons, null, null, null);
        new TransactionTemplate(new JpaTransactionManager(emf)).executeWithoutResult(status -> {
            Season next = season(em, 2070);
            org.mockito.Mockito.when(seasons.findBySeasonYear(2070)).thenReturn(java.util.Optional.of(next));
            Camp summer = camp(em, next, "Summer");
            User anna = user(em);
            userCamp(em, anna, summer, 100, true);
            em.flush();

            var plan = service.plan(2070);

            assertThat(plan.changes()).singleElement().satisfies(c -> assertThat(c.newGoal()).isEqualTo(100));
        });
    }

    @Test
    void theRoundCountsCountEveryoneInTheRound() {
        EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        PaceUserRoundRepository rounds = new JpaRepositoryFactory(em).getRepository(PaceUserRoundRepository.class);
        new TransactionTemplate(new JpaTransactionManager(emf)).executeWithoutResult(status -> {
            Season season = season(em, 2060);
            PaceTeam team = new PaceTeam();
            team.setTeamName("Team");
            team = em.merge(team);
            Round round = new Round();
            round.setSeason(season);
            round.setRoundNumber(1);
            round.setMyShareGoal(50.0);
            round.setSamvirkGoal(0);
            round.setSamvirkChurchGoal(0);
            round = em.merge(round);
            for (boolean onTrack : new boolean[]{true, true, false}) {
                User user = user(em);
                user.setPaceTeam(team);
                user = em.merge(user);
                PaceUserRound pur = new PaceUserRound();
                pur.setUser(user);
                pur.setRound(round);
                pur.setRoundCredits(0);
                pur.setRoundCoins(0.0);
                pur.setOnTrack(onTrack);
                pur.setLocalOnTrack(onTrack);
                em.merge(pur);
            }
            em.flush();

            assertThat(rounds.countAllByRound(round)).isEqualTo(3);
            assertThat(rounds.countByRoundAndLocalOnTrack(round, true)).isEqualTo(2);
            assertThat(rounds.countOnTrackByTeamAndRound(team, round)).isEqualTo(2);
            assertThat(rounds.countByRoundAndTeam(round, team)).isEqualTo(3L);
            assertThat(rounds.calculatePaceTeamRoundCoins(team, round)).isZero();
        });
    }

    private static Season season(EntityManager em, int year) {
        Season season = new Season();
        season.setSeasonYear(year);
        return em.merge(season);
    }

    private static Camp camp(EntityManager em, Season season, String name) {
        Camp camp = new Camp();
        camp.setSeason(season);
        camp.setCampName(name);
        camp.setCampDate(LocalDate.of(season.getSeasonYear(), 7, 1));
        camp.setFinanceCheckDate(LocalDate.of(season.getSeasonYear(), 6, 1));
        camp.setU18BrunstadFee(0);
        camp.setU18LocalFee(0);
        camp.setO18BrunstadFee(0);
        camp.setO18LocalFee(0);
        return em.merge(camp);
    }

    private static User user(EntityManager em) {
        User user = new User();
        user.setFirstname("Anna");
        user.setLastname("Teszt" + counter.incrementAndGet());
        user.setUsername("uc" + counter.get());
        user.setPassword("x");
        user.setRole(com.ktk.dukappservice.enums.Role.USER);
        user.setMyShareID(400000L + counter.get());
        return em.merge(user);
    }

    private static void userCamp(EntityManager em, User user, Camp camp, int price, boolean participates) {
        UserCamp userCamp = new UserCamp();
        userCamp.setUser(user);
        userCamp.setCamp(camp);
        userCamp.setPrice(price);
        userCamp.setParticipates(participates);
        em.merge(userCamp);
    }
}
