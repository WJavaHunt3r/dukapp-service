package com.ktk.dukappservice.data.bible;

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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The annotation queries against an in-memory H2 database (plain Hibernate, no Spring context). */
class BibleAnnotationRepositoryTest {
    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManagerFactory emf;
    private static final AtomicInteger counter = new AtomicInteger();
    private static final Instant T0 = Instant.parse("2026-10-24T12:00:00Z");

    private BibleAnnotationRepository annotations;
    private TransactionTemplate tx;
    private EntityManager em;

    @BeforeAll
    static void startDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:bibleannotations;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        annotations = new JpaRepositoryFactory(em).getRepository(BibleAnnotationRepository.class);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
    }

    private User newUser() {
        User user = new User();
        user.setFirstname("Éva");
        user.setLastname("Kovács");
        user.setUsername("b" + counter.incrementAndGet());
        user.setPassword("x");
        user.setRole(com.ktk.dukappservice.enums.Role.USER);
        user.setMyShareID(200000L + counter.get());
        return em.merge(user);
    }

    private BibleAnnotation add(User user, String uuid, Instant updated, boolean deleted) {
        BibleAnnotation a = new BibleAnnotation();
        a.setUuid(uuid);
        a.setUser(user);
        a.setType(BibleAnnotation.Type.NOTE);
        a.setTranslation("kar");
        a.setNumbering("kjv");
        a.setBook("John");
        a.setChapter(3);
        a.setVerseStart(16);
        a.setVerseEnd(16);
        a.setNote(deleted ? null : "jegyzet");
        a.setCreatedDateTime(updated);
        a.setUpdatedDateTime(updated);
        a.setDeleted(deleted);
        return annotations.save(a);
    }

    @Test
    void changesSinceIncludeDeletionsAndOnlyTheUsersOwn() {
        tx.executeWithoutResult(status -> {
            User eva = newUser();
            User bela = newUser();
            add(eva, UUID.randomUUID().toString(), T0.minusSeconds(3600), false);
            BibleAnnotation recent = add(eva, UUID.randomUUID().toString(), T0, false);
            BibleAnnotation gone = add(eva, UUID.randomUUID().toString(), T0.plusSeconds(5), true);
            add(bela, UUID.randomUUID().toString(), T0, false);
            em.flush();

            assertThat(annotations.findByUserIdAndUpdatedDateTimeGreaterThanEqual(eva.getId(), T0))
                    .containsExactlyInAnyOrder(recent, gone);
            assertThat(annotations.findByUserIdAndDeletedFalse(eva.getId())).hasSize(2).doesNotContain(gone);
            assertThat(annotations.countByUserIdAndDeletedFalse(eva.getId())).isEqualTo(2);
            assertThat(annotations.findByUserIdAndUuid(eva.getId(), recent.getUuid())).contains(recent);
            assertThat(annotations.findByUserIdAndUuid(bela.getId(), recent.getUuid())).isEmpty();
            status.setRollbackOnly();
        });
    }

    @Test
    void purgeRemovesOnlyOldTombstones() {
        tx.executeWithoutResult(status -> {
            User eva = newUser();
            add(eva, UUID.randomUUID().toString(), T0.minusSeconds(100 * 86400), true);
            BibleAnnotation newTombstone = add(eva, UUID.randomUUID().toString(), T0.minusSeconds(10 * 86400), true);
            BibleAnnotation oldButAlive = add(eva, UUID.randomUUID().toString(), T0.minusSeconds(100 * 86400), false);
            em.flush();

            assertThat(annotations.purgeDeleted(T0.minusSeconds(90 * 86400))).isEqualTo(1);
            em.clear();
            assertThat(annotations.findAll()).extracting(BibleAnnotation::getId)
                    .contains(newTombstone.getId(), oldButAlive.getId()).hasSize(2);
            status.setRollbackOnly();
        });
    }

    @Test
    void anIdIsUniquePerUser() {
        String uuid = UUID.randomUUID().toString();
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            User eva = newUser();
            add(eva, uuid, T0, false);
            add(eva, uuid, T0, false);
            em.flush();
        })).isNotNull();
        tx.executeWithoutResult(status -> {
            add(newUser(), uuid, T0, false);
            add(newUser(), uuid, T0, false);
            em.flush();
            status.setRollbackOnly();
        });
    }
}
