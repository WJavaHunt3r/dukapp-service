package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.users.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The public note queries, and the statements that delete them with a user, against in-memory H2. */
class ReadingPlanPublicNoteRepositoryTest {
    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManagerFactory emf;
    private static final AtomicInteger counter = new AtomicInteger();
    private static final Instant T0 = Instant.parse("2026-10-24T12:00:00Z");

    private ReadingPlanPublicNoteRepository notes;
    private ReadingPlanPublicNoteReportRepository reports;
    private ReadingPlanRepository plans;
    private TransactionTemplate tx;
    private EntityManager em;

    @BeforeAll
    static void startDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:publicnotes;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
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
        JpaRepositoryFactory repositories = new JpaRepositoryFactory(em);
        notes = repositories.getRepository(ReadingPlanPublicNoteRepository.class);
        reports = repositories.getRepository(ReadingPlanPublicNoteReportRepository.class);
        plans = repositories.getRepository(ReadingPlanRepository.class);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
    }

    private ReadingPlan newPlan() {
        ReadingPlan plan = new ReadingPlan();
        plan.setTitle("Test");
        plan.setBookKey("Ps");
        plan.setItemCount(150);
        plan.setStartDate(LocalDate.of(2026, 10, 21));
        plan.setEndDate(LocalDate.of(2026, 11, 13));
        return plans.save(plan);
    }

    private User newUser() {
        User user = new User();
        user.setFirstname("Éva");
        user.setLastname("Kovács");
        user.setUsername("p" + counter.incrementAndGet());
        user.setPassword("x");
        user.setRole(com.ktk.dukappservice.enums.Role.USER);
        user.setMyShareID(300000L + counter.get());
        return em.merge(user);
    }

    private ReadingPlanPublicNote note(ReadingPlan plan, User user, int item, int verse, boolean hidden) {
        ReadingPlanPublicNote n = new ReadingPlanPublicNote();
        n.setPlan(plan);
        n.setUser(user);
        n.setItemNumber(item);
        n.setVerseStart(verse);
        n.setVerseEnd(verse);
        n.setTranslation("kar");
        n.setNumbering("heb");
        n.setText("jegyzet");
        n.setCreatedDateTime(T0.plusSeconds(verse));
        n.setUpdatedDateTime(T0);
        n.setHidden(hidden);
        return notes.save(n);
    }

    private ReadingPlanPublicNoteReport report(ReadingPlanPublicNote note, User user) {
        ReadingPlanPublicNoteReport r = new ReadingPlanPublicNoteReport();
        r.setNote(note);
        r.setUser(user);
        r.setCreatedDateTime(T0);
        return reports.save(r);
    }

    @Test
    void readersSeeVisibleNotesAndTheirOwnHiddenOnesManagersSeeAll() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            User eva = newUser();
            User bela = newUser();
            ReadingPlanPublicNote second = note(plan, eva, 23, 4, false);
            ReadingPlanPublicNote first = note(plan, bela, 23, 1, false);
            ReadingPlanPublicNote hidden = note(plan, eva, 23, 2, true);
            note(plan, bela, 1, 1, false);
            em.flush();

            assertThat(notes.findForItem(plan.getId(), 23, bela.getId(), false)).containsExactly(first, second);
            assertThat(notes.findForItem(plan.getId(), 23, eva.getId(), false)).containsExactly(first, hidden, second);
            assertThat(notes.findForItem(plan.getId(), 23, bela.getId(), true)).hasSize(3);
            assertThat(notes.countPerItem(plan.getId())).extracting(r -> List.of(((Number) r[0]).intValue(), ((Number) r[1]).longValue()))
                    .containsExactlyInAnyOrder(List.of(23, 2L), List.of(1, 1L));
            assertThat(notes.countByPlanIdAndUserId(plan.getId(), eva.getId())).isEqualTo(2);
            status.setRollbackOnly();
        });
    }

    @Test
    void reportQueries() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            User eva = newUser();
            User bela = newUser();
            User dora = newUser();
            ReadingPlanPublicNote n1 = note(plan, eva, 23, 1, false);
            ReadingPlanPublicNote n2 = note(plan, eva, 23, 2, false);
            report(n1, bela);
            report(n1, dora);
            report(n2, bela);
            em.flush();

            assertThat(reports.existsByNoteIdAndUserId(n1.getId(), dora.getId())).isTrue();
            assertThat(reports.existsByNoteIdAndUserId(n2.getId(), dora.getId())).isFalse();
            assertThat(reports.findReportedNoteIds(bela.getId(), List.of(n1.getId(), n2.getId()))).containsExactlyInAnyOrder(n1.getId(), n2.getId());
            assertThat(reports.countPerNote(List.of(n1.getId(), n2.getId())))
                    .extracting(r -> List.of(((Number) r[0]).longValue(), ((Number) r[1]).longValue()))
                    .containsExactlyInAnyOrder(List.of(n1.getId(), 2L), List.of(n2.getId(), 1L));
            assertThat(reports.findByPlan(plan.getId())).hasSize(3);
            assertThat(reports.deleteByNote(n1.getId())).isEqualTo(2);
            status.setRollbackOnly();
        });
    }

    @Test
    void deletingAUserTakesTheirNotesTheirReportsAndTheReportsOnTheirNotes() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            User eva = newUser();
            User bela = newUser();
            ReadingPlanPublicNote evasNote = note(plan, eva, 23, 1, false);
            ReadingPlanPublicNote belasNote = note(plan, bela, 23, 2, false);
            report(evasNote, bela);  // on Éva's note
            report(belasNote, eva);  // by Éva
            ReadingPlanPublicNoteReport stays = report(belasNote, newUser());
            em.flush();

            // the statements of UserAdminService.OWNED, in their order
            em.createQuery("DELETE FROM ReadingPlanPublicNoteReport x WHERE x.user.id = :id OR x.note.id IN "
                    + "(SELECT n.id FROM ReadingPlanPublicNote n WHERE n.user.id = :id)").setParameter("id", eva.getId()).executeUpdate();
            em.createQuery("DELETE FROM ReadingPlanPublicNote x WHERE x.user.id = :id").setParameter("id", eva.getId()).executeUpdate();
            em.clear();

            assertThat(notes.findAll()).extracting(ReadingPlanPublicNote::getId).containsExactly(belasNote.getId());
            assertThat(reports.findAll()).extracting(ReadingPlanPublicNoteReport::getId).containsExactly(stays.getId());
            status.setRollbackOnly();
        });
    }
}
