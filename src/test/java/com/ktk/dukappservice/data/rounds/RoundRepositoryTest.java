package com.ktk.dukappservice.data.rounds;

import com.ktk.dukappservice.data.seasons.Season;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The rounds list query with and without its filters, against an in-memory H2 database (plain Hibernate). */
class RoundRepositoryTest {
    private static EntityManagerFactory emf;

    private RoundRepository rounds;
    private TransactionTemplate tx;
    private EntityManager em;

    @BeforeAll
    static void startDatabase() {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:rounds;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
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

    @BeforeEach
    void setUp() {
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        rounds = new JpaRepositoryFactory(em).getRepository(RoundRepository.class);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
    }

    private Season season(int year) {
        Season season = new Season();
        season.setSeasonYear(year);
        season.setStartDate(java.time.LocalDate.of(year, 1, 1));
        season.setEndDate(java.time.LocalDate.of(year, 12, 31));
        return em.merge(season);
    }

    private Round round(Season season, int number, Boolean active) {
        Round round = new Round();
        round.setSeason(season);
        round.setRoundNumber(number);
        round.setStartDateTime(LocalDateTime.of(season.getSeasonYear(), number, 1, 0, 0));
        round.setEndDateTime(LocalDateTime.of(season.getSeasonYear(), number, 28, 23, 59));
        round.setMyShareGoal(11.0 * number);
        round.setSamvirkGoal(0);
        round.setSamvirkChurchGoal(0);
        round.setActiveRound(active);
        return em.merge(round);
    }

    @Test
    void withoutFiltersAllRoundsAreListedIncludingOldOnesAndInactiveOnes() {
        tx.executeWithoutResult(status -> {
            long before = rounds.count(); // the database is shared with the other test
            Season old = season(2024);
            Season current = season(2026);
            round(old, 1, true);
            round(old, 2, null); // a legacy row without the flag
            round(current, 1, true);
            round(current, 2, false);
            em.flush();

            var page = rounds.fetchByQuery(null, null, PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, "startDateTime")));

            assertThat(page.getContent()).hasSize((int) before + 4);
        });
    }

    @Test
    void theFiltersStillNarrowTheList() {
        tx.executeWithoutResult(status -> {
            Season s2025 = season(2025);
            Season s2027 = season(2027);
            round(s2025, 1, true);
            round(s2025, 2, false);
            round(s2027, 1, true);
            em.flush();
            PageRequest first = PageRequest.of(0, 50);

            assertThat(rounds.fetchByQuery(2025, null, first).getContent()).hasSize(2);
            assertThat(rounds.fetchByQuery(2025, true, first).getContent()).hasSize(1);
            assertThat(rounds.fetchByQuery(null, false, first).getContent()).extracting(Round::getRoundNumber).contains(2);
        });
    }

    @Test
    void oldRoundsWithAWinnerAndSparseDataLoadAndSerializeAsJson() throws Exception {
        tx.executeWithoutResult(status -> {
            Season old = season(2019);
            old.setStartDate(null); // an old season without dates
            old.setEndDate(null);
            em.merge(old);
            com.ktk.dukappservice.data.paceteam.PaceTeam winner = new com.ktk.dukappservice.data.paceteam.PaceTeam();
            winner.setTeamName("Blue"); // no leader, no colours: only the required columns
            winner = em.merge(winner);
            Round round = round(old, 5, null);
            round.setWinnerTeam(winner);
            round.setLocalMyShareGoal(null);
            round.setFreezeDateTime(null);
            em.merge(round);
            em.flush();
            em.clear();
        });

        var page = rounds.fetchByQuery(null, null, PageRequest.of(0, 500, Sort.by(Sort.Direction.DESC, "startDateTime")));

        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        String json = mapper.writeValueAsString(page.getContent());
        assertThat(json).contains("\"winnerTeam\"").contains("Blue").contains("\"localMyShareGoal\":null");
    }

    @Test
    void moreRoundsThanFitOnAPageAreCountedAndPaged() {
        tx.executeWithoutResult(status -> {
            // The count query only runs when the first page is full, so use a page smaller than the number of rounds
            Season season = season(2031);
            for (int n = 1; n <= 5; n++) {
                round(season, n, true);
            }
            em.flush();

            var first = rounds.fetchByQuery(2031, null, PageRequest.of(0, 2, Sort.by("roundNumber")));
            var last = rounds.fetchByQuery(2031, null, PageRequest.of(2, 2, Sort.by("roundNumber")));
            var everything = rounds.fetchByQuery(null, null, PageRequest.of(0, 2));

            assertThat(first.getTotalElements()).isEqualTo(5);
            assertThat(first.getTotalPages()).isEqualTo(3);
            assertThat(first.getContent()).extracting(Round::getRoundNumber).containsExactly(1, 2);
            assertThat(last.getContent()).extracting(Round::getRoundNumber).containsExactly(5);
            assertThat(everything.getTotalElements()).isGreaterThanOrEqualTo(5); // also without any filter
        });
    }
}
