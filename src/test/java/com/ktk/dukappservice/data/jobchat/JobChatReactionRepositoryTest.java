package com.ktk.dukappservice.data.jobchat;

import java.util.Set;
import java.util.HashSet;
import java.util.EnumSet;
import org.junit.jupiter.api.Timeout;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.data.roles.AppRole;
import com.ktk.dukappservice.data.jobs.Job;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Account;
import com.ktk.dukappservice.enums.TransactionType;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The reaction queries against an in-memory H2 database (plain Hibernate, no Spring context). */
class JobChatReactionRepositoryTest {
    private static LocalContainerEntityManagerFactoryBean factory;
    private static EntityManagerFactory emf;
    private static final AtomicInteger counter = new AtomicInteger();
    private static final LocalDateTime T0 = LocalDateTime.of(2026, 10, 30, 12, 0);

    private JobChatReactionRepository reactions;
    private JobChatMessageRepository messages;
    private TransactionTemplate tx;
    private EntityManager em;

    @BeforeAll
    static void startDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource("jdbc:h2:mem:jobchatreactions;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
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
        reactions = repositories.getRepository(JobChatReactionRepository.class);
        messages = repositories.getRepository(JobChatMessageRepository.class);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
    }

    private User newUser() {
        User user = new User();
        user.setFirstname("Éva");
        user.setLastname("Kovács");
        user.setUsername("r" + counter.incrementAndGet());
        user.setPassword("x");
        user.setRole(com.ktk.dukappservice.enums.Role.USER);
        user.setMyShareID(300000L + counter.get());
        return em.merge(user);
    }

    private Job newJob(User owner) {
        Job job = new Job();
        job.setCreateUser(owner);
        job.setEmployer(owner);
        job.setResponsible(owner);
        job.setDescription("Takarítás");
        job.setJobDateTime(T0.plusDays(1));
        job.setAccount(Account.SAMVIRK);
        job.setTransactionType(TransactionType.HOURS);
        return em.merge(job);
    }

    private JobChatMessage newMessage(Job job, User sender) {
        JobChatMessage m = new JobChatMessage();
        m.setJob(job);
        m.setSender(sender);
        m.setText("Szia");
        m.setCreateDateTime(T0);
        return messages.save(m);
    }

    private JobChatReaction react(JobChatMessage message, User user, JobChatReaction.Type type) {
        JobChatReaction r = new JobChatReaction();
        r.setMessage(message);
        r.setUser(user);
        r.setType(type);
        r.setCreateDateTime(T0);
        return reactions.save(r);
    }

    @Test
    void countsPerMessageAndTypeAndTheUsersOwn() {
        tx.executeWithoutResult(status -> {
            User eva = newUser(), bela = newUser(), anna = newUser();
            Job job = newJob(eva);
            JobChatMessage first = newMessage(job, eva), second = newMessage(job, bela), third = newMessage(job, bela);
            react(first, eva, JobChatReaction.Type.LIKE);
            react(first, bela, JobChatReaction.Type.LIKE);
            react(first, anna, JobChatReaction.Type.DISLIKE);
            react(second, eva, JobChatReaction.Type.DISLIKE);
            react(third, anna, JobChatReaction.Type.LIKE);
            em.flush();

            assertThat(reactions.countByMessages(List.of(first.getId(), second.getId())))
                    .extracting(row -> List.of(row[0], row[1], ((Number) row[2]).longValue()))
                    .containsExactlyInAnyOrder(
                            List.of(first.getId(), JobChatReaction.Type.LIKE, 2L),
                            List.of(first.getId(), JobChatReaction.Type.DISLIKE, 1L),
                            List.of(second.getId(), JobChatReaction.Type.DISLIKE, 1L));
            assertThat(reactions.findByUserIdAndMessageIdIn(eva.getId(), List.of(first.getId(), second.getId(), third.getId())))
                    .extracting(JobChatReaction::getType)
                    .containsExactlyInAnyOrder(JobChatReaction.Type.LIKE, JobChatReaction.Type.DISLIKE);
            assertThat(reactions.findByMessageIdAndUserId(third.getId(), anna.getId())).isPresent();
            assertThat(reactions.findByMessageIdAndUserId(third.getId(), eva.getId())).isEmpty();
            status.setRollbackOnly();
        });
    }

    /**
     * A message whose sender and job people each hold a role with every permission: findById used to join all their
     * roles and permissions into one query, whose rows multiplied into the millions and never came back.
     */
    @Test
    @Timeout(10)
    void loadingAMessageDoesNotMultiplyItsUsersRolesAndPermissions() {
        tx.executeWithoutResult(status -> {
            AppRole everything = AppRole.of("ALL" + counter.incrementAndGet(), "", EnumSet.allOf(Permission.class));
            AppRole member = AppRole.of("MEM" + counter.incrementAndGet(), "", EnumSet.of(Permission.MEMBER_AREA, Permission.READING_PLAN));
            em.persist(everything);
            em.persist(member);
            // four different people, each with 28 role permissions: joined, that was 28^4 (over 600 000) rows
            User sender = newUser(), creator = newUser(), employer = newUser(), responsible = newUser();
            for (User u : List.of(sender, creator, employer, responsible)) {
                u.setRoles(new HashSet<>(Set.of(everything, member)));
            }
            Job job = newJob(creator);
            job.setEmployer(employer);
            job.setResponsible(responsible);
            JobChatMessage message = newMessage(job, sender);
            em.flush();
            em.clear();

            JobChatMessage loaded = messages.findById(message.getId()).orElseThrow();

            assertThat(loaded.getSender().getPermissions()).hasSize(Permission.values().length);
            assertThat(messages.existsByIdAndJobId(message.getId(), job.getId())).isTrue();
            assertThat(messages.existsByIdAndJobId(message.getId(), job.getId() + 1000)).isFalse();
            status.setRollbackOnly();
        });
    }

    @Test
    void theImageOfAMessageIsFoundWithoutLoadingIt() {
        tx.executeWithoutResult(status -> {
            User eva = newUser();
            Job job = newJob(eva);
            JobChatMessage text = newMessage(job, eva), image = newMessage(job, eva);
            image.setImageFile("a.jpg");
            image.setImageContentType("image/jpeg");
            em.flush();

            assertThat(messages.findImage(image.getId(), job.getId()))
                    .contains(new JobChatMessageRepository.ImageRef("a.jpg", "image/jpeg"));
            assertThat(messages.findImage(text.getId(), job.getId())).isEmpty();
            assertThat(messages.findImage(image.getId(), job.getId() + 1000)).isEmpty();
            status.setRollbackOnly();
        });
    }

    @Test
    void whoReactedComesOldestFirstWithTheirUsers() {
        tx.executeWithoutResult(status -> {
            User eva = newUser(), bela = newUser(), anna = newUser();
            Job job = newJob(eva);
            JobChatMessage message = newMessage(job, eva), other = newMessage(job, eva);
            react(message, bela, JobChatReaction.Type.LIKE).setCreateDateTime(T0.plusMinutes(5));
            react(message, anna, JobChatReaction.Type.DISLIKE).setCreateDateTime(T0.plusMinutes(1));
            react(other, eva, JobChatReaction.Type.LIKE);
            em.flush();
            em.clear();

            List<JobChatReaction> found = reactions.findWithUsersByMessageId(message.getId());

            assertThat(found).extracting(r -> r.getUser().getId()).containsExactly(anna.getId(), bela.getId());
            assertThat(found).extracting(JobChatReaction::getType)
                    .containsExactly(JobChatReaction.Type.DISLIKE, JobChatReaction.Type.LIKE);
            status.setRollbackOnly();
        });
    }

    @Test
    void messagesWithChangedReactionsAreFoundBySince() {
        tx.executeWithoutResult(status -> {
            User eva = newUser();
            Job job = newJob(eva), otherJob = newJob(eva);
            JobChatMessage old = newMessage(job, eva), recent = newMessage(job, eva), untouched = newMessage(job, eva);
            JobChatMessage elsewhere = newMessage(otherJob, eva);
            em.flush();
            messages.markReactionsChanged(old.getId(), T0.minusHours(1));
            messages.markReactionsChanged(recent.getId(), T0);
            messages.markReactionsChanged(elsewhere.getId(), T0);
            em.clear();

            assertThat(messages.findTop200ByJobIdAndReactionsChangedDateTimeGreaterThanEqualOrderByIdAsc(job.getId(), T0))
                    .extracting(JobChatMessage::getId).containsExactly(recent.getId());
            assertThat(messages.findTop200ByJobIdAndReactionsChangedDateTimeGreaterThanEqualOrderByIdAsc(job.getId(), T0.minusDays(1)))
                    .extracting(JobChatMessage::getId).containsExactly(old.getId(), recent.getId()).doesNotContain(untouched.getId());
            status.setRollbackOnly();
        });
    }

    @Test
    void oneReactionPerUserAndMessage() {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            User eva = newUser();
            JobChatMessage message = newMessage(newJob(eva), eva);
            react(message, eva, JobChatReaction.Type.LIKE);
            react(message, eva, JobChatReaction.Type.DISLIKE);
            em.flush();
        })).isInstanceOf(Exception.class);
    }

    @Test
    void reactionsGoWithTheMessageAndWithTheUser() {
        tx.executeWithoutResult(status -> {
            User eva = newUser(), bela = newUser();
            Job job = newJob(eva);
            JobChatMessage message = newMessage(job, eva), kept = newMessage(job, eva);
            react(message, bela, JobChatReaction.Type.LIKE);
            react(kept, eva, JobChatReaction.Type.LIKE);
            react(kept, bela, JobChatReaction.Type.DISLIKE);
            em.flush();

            // the foreign key deletes the reactions with the message
            em.createQuery("DELETE FROM JobChatMessage m WHERE m.id = :id").setParameter("id", message.getId()).executeUpdate();
            em.clear();
            assertThat(reactions.countByMessages(List.of(message.getId()))).isEmpty();

            // the statement of UserAdminService.OWNED
            em.createQuery("DELETE FROM JobChatReaction x WHERE x.user.id = :id").setParameter("id", bela.getId()).executeUpdate();
            assertThat(reactions.findAll()).extracting(r -> r.getUser().getId()).containsExactly(eva.getId());
            status.setRollbackOnly();
        });
    }
}
