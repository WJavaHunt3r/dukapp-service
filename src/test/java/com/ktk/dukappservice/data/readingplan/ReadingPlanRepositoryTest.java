package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Permission;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the real queries of the reading plan against an in-memory H2 database (plain Hibernate, no Spring context), so a
 * mistake in the HQL shows up here and not when the service starts.
 */
class ReadingPlanRepositoryTest {
    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManagerFactory emf;
    private static final AtomicInteger counter = new AtomicInteger();

    private ReadingPlanReadingRepository readings;
    private ReadingPlanRepository plans;
    private TransactionTemplate tx;
    private EntityManager em;

    @BeforeAll
    static void startDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:readingplan;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        readings = repositories.getRepository(ReadingPlanReadingRepository.class);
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

    private User newUser(String lastname, String firstname) {
        User user = new User();
        user.setFirstname(firstname);
        user.setLastname(lastname);
        user.setUsername("u" + counter.incrementAndGet());
        user.setPassword("x");
        user.setRole(com.ktk.dukappservice.enums.Role.USER);
        user.setMyShareID(100000L + counter.get());
        return em.merge(user);
    }

    private void read(ReadingPlan plan, User user, int... items) {
        for (int item : items) {
            ReadingPlanReading r = new ReadingPlanReading();
            r.setPlan(plan);
            r.setUser(user);
            r.setItemNumber(item);
            r.setReadDateTime(LocalDateTime.now());
            readings.save(r);
        }
    }

    @Test
    void itemsAreCountedPerUserAndOnlyForPeopleWithAReading() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            User kovacs = newUser("Kovács", "Éva");
            User nagy = newUser("Nagy", "Béla");
            newUser("Tóth", "Dóra"); // has read nothing
            read(plan, nagy, 1, 2, 3, 4, 5);
            read(plan, kovacs, 10, 11);
            em.flush();

            List<Object[]> rows = readings.countPerUser(plan.getId());

            assertThat(rows).hasSize(2);
            assertThat(rows).anySatisfy(r -> {
                assertThat(r[2]).isEqualTo("Nagy");
                assertThat(((Number) r[3]).intValue()).isEqualTo(5);
            });
            assertThat(readings.countParticipants(plan.getId())).isEqualTo(2);
            assertThat(readings.countByPlanId(plan.getId())).isEqualTo(7);
        });
    }

    @Test
    void membersAreTheUsersWhoseRolesHoldMemberArea() {
        tx.executeWithoutResult(status -> {
            AppRole memberRole = AppRole.of("USER" + counter.incrementAndGet(), "Member", EnumSet.of(Permission.MEMBER_AREA));
            AppRole guestRole = AppRole.of("GUEST" + counter.incrementAndGet(), "Guest", EnumSet.of(Permission.READING_PLAN));
            AppRole adminRole = AppRole.of("ADMIN" + counter.incrementAndGet(), "Admin", EnumSet.of(Permission.MEMBER_AREA, Permission.USER_MANAGE));
            em.persist(memberRole);
            em.persist(guestRole);
            em.persist(adminRole);
            User member = newUser("Kovács", "Éva");
            member.setRoles(new HashSet<>(Set.of(memberRole)));
            User guest = newUser("Nagy", "Béla");
            guest.setRoles(new HashSet<>(Set.of(guestRole)));
            User both = newUser("Tóth", "Dóra"); // two roles that both hold it: listed once
            both.setRoles(new HashSet<>(Set.of(memberRole, adminRole)));
            newUser("Szabó", "Cili"); // no role at all
            em.flush();

            List<Long> ids = readings.userIdsWithPermission(Permission.MEMBER_AREA);

            assertThat(ids).contains(member.getId(), both.getId()).doesNotContain(guest.getId());
            assertThat(ids).doesNotHaveDuplicates();
        });
    }

    @Test
    void articlePointsAreSummedPerUserAndDeletedWithTheirArticle() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            ReadingPlanArticleRepository articles = new JpaRepositoryFactory(em).getRepository(ReadingPlanArticleRepository.class);
            ReadingPlanArticleReadRepository reads = new JpaRepositoryFactory(em).getRepository(ReadingPlanArticleReadRepository.class);
            ReadingPlanArticle first = article(articles, plan, "First", 3, true);
            ReadingPlanArticle second = article(articles, plan, "Second", 5, true);
            ReadingPlanArticle draft = article(articles, plan, "Draft", 9, false);
            User user = newUser("Test", "User");
            User other = newUser("Other", "Person");
            readArticle(reads, first, user);
            readArticle(reads, second, user);
            readArticle(reads, first, other);
            em.flush();

            List<Object[]> points = reads.pointsPerUser(plan.getId());

            assertThat(points).hasSize(2);
            assertThat(points).anySatisfy(r -> {
                assertThat(r[2]).isEqualTo("Test");
                assertThat(((Number) r[3]).intValue()).isEqualTo(8);
            });
            assertThat(reads.findReadArticleIds(plan.getId(), user.getId())).containsExactlyInAnyOrder(first.getId(), second.getId());
            assertThat(articles.findByPlanIdAndPublishedTrueOrderByIdDesc(plan.getId())).extracting(ReadingPlanArticle::getTitle).containsExactly("Second", "First");
            assertThat(articles.findByPlanIdOrderByIdDesc(plan.getId())).hasSize(3);
            assertThat(articles.findByIdAndPlanId(draft.getId(), plan.getId())).isPresent();

            assertThat(reads.deleteAllOfArticle(first.getId())).isEqualTo(2);
            em.flush();
            em.clear();
            assertThat(reads.pointsPerUser(plan.getId())).hasSize(1);
        });
    }

    private ReadingPlanArticle article(ReadingPlanArticleRepository articles, ReadingPlan plan, String title, int points, boolean published) {
        ReadingPlanArticle a = new ReadingPlanArticle();
        a.setPlan(plan);
        a.setTitle(title);
        a.setBody("[{\"insert\":\"Text\\n\"}]");
        a.setPoints(points);
        a.setPublished(published);
        a.setCreatedDateTime(LocalDateTime.now());
        return articles.save(a);
    }

    private void readArticle(ReadingPlanArticleReadRepository reads, ReadingPlanArticle article, User user) {
        ReadingPlanArticleRead r = new ReadingPlanArticleRead();
        r.setArticle(article);
        r.setUser(user);
        r.setReadDateTime(LocalDateTime.now());
        reads.save(r);
    }

    @Test
    void itemsOfOneUserAreListedInOrderAndCanBeTakenBack() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            User user = newUser("Test", "User");
            read(plan, user, 7, 2, 40);
            em.flush();

            assertThat(readings.findItemNumbers(plan.getId(), user.getId())).containsExactly(2, 7, 40);
            assertThat(readings.existsByPlanIdAndUserIdAndItemNumber(plan.getId(), user.getId(), 7)).isTrue();

            assertThat(readings.deleteByPlanIdAndUserIdAndItemNumber(plan.getId(), user.getId(), 7)).isEqualTo(1);
            assertThat(readings.findItemNumbers(plan.getId(), user.getId())).containsExactly(2, 40);
        });
    }

    @Test
    void theNewestActivePlanIsTheCurrentOne() {
        tx.executeWithoutResult(status -> {
            ReadingPlan old = newPlan();
            old.setStartDate(LocalDate.of(2025, 1, 1));
            old.setEndDate(LocalDate.of(2025, 2, 1));
            plans.save(old);
            ReadingPlan inactive = newPlan();
            inactive.setStartDate(LocalDate.of(2030, 1, 1));
            inactive.setEndDate(LocalDate.of(2030, 2, 1));
            inactive.setActive(false);
            plans.save(inactive);
            ReadingPlan current = newPlan();
            // later than the plans other tests leave in the shared database, earlier than the inactive one
            current.setStartDate(LocalDate.of(2028, 6, 1));
            current.setEndDate(LocalDate.of(2028, 7, 1));
            plans.save(current);
            em.flush();

            assertThat(plans.findFirstByActiveTrueOrderByStartDateDesc()).get().extracting(ReadingPlan::getId).isEqualTo(current.getId());
        });
    }

    @Test
    void textsAreFoundByPlanAndLanguage() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            ReadingPlanTextRepository texts = new JpaRepositoryFactory(em).getRepository(ReadingPlanTextRepository.class);
            ReadingPlanText en = new ReadingPlanText();
            en.setPlan(plan);
            en.setLanguageCode("en");
            en.setTitle("Psalms reading plan");
            texts.save(en);
            em.flush();

            assertThat(texts.findByPlanIdAndLanguageCode(plan.getId(), "en")).get().extracting(ReadingPlanText::getTitle).isEqualTo("Psalms reading plan");
            assertThat(texts.findByPlanIdAndLanguageCode(plan.getId(), "de")).isEmpty();
        });
    }

    @Test
    void articleTranslationsAreFoundByArticleAndByPlanAndLanguage() {
        tx.executeWithoutResult(status -> {
            ReadingPlan plan = newPlan();
            JpaRepositoryFactory factory = new JpaRepositoryFactory(em);
            ReadingPlanArticleRepository articles = factory.getRepository(ReadingPlanArticleRepository.class);
            ReadingPlanArticleTextRepository texts = factory.getRepository(ReadingPlanArticleTextRepository.class);
            ReadingPlanArticle first = article(articles, plan, "Első", 1, true);
            ReadingPlanArticle second = article(articles, plan, "Második", 1, true);
            text(texts, first, "en", "First");
            text(texts, first, "de", "Erster");
            text(texts, second, "en", "Second");
            em.flush();

            assertThat(texts.findByArticleIdAndLanguageCode(first.getId(), "de")).get().extracting(ReadingPlanArticleText::getTitle).isEqualTo("Erster");
            assertThat(texts.findByArticleIdAndLanguageCode(first.getId(), "nb")).isEmpty();
            assertThat(texts.findByArticleIdOrderByLanguageCode(first.getId())).extracting(ReadingPlanArticleText::getLanguageCode).containsExactly("de", "en");
            assertThat(texts.findByArticlePlanIdAndLanguageCode(plan.getId(), "en")).extracting(ReadingPlanArticleText::getTitle).containsExactlyInAnyOrder("First", "Second");

            assertThat(texts.deleteAllOfArticle(first.getId())).isEqualTo(2);
            em.flush();
            em.clear();
            assertThat(texts.findByArticlePlanIdAndLanguageCode(plan.getId(), "en")).hasSize(1);
        });
    }

    private void text(ReadingPlanArticleTextRepository texts, ReadingPlanArticle article, String language, String title) {
        ReadingPlanArticleText t = new ReadingPlanArticleText();
        t.setArticle(article);
        t.setLanguageCode(language);
        t.setTitle(title);
        t.setBody("[{\"insert\":\"x\\n\"}]");
        texts.save(t);
    }
}
