package com.ktk.dukappservice.data.users;

import com.ktk.dukappservice.data.church.Church;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The user list's church, member and name filters, against an in-memory H2 database (plain Hibernate). */
class UserRepositoryTest {
    private static EntityManagerFactory emf;

    private UserRepository users;
    private TransactionTemplate tx;
    private EntityManager em;

    @BeforeAll
    static void startDatabase() {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:users;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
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
        users = new JpaRepositoryFactory(em).getRepository(UserRepository.class);
        tx = new TransactionTemplate(new JpaTransactionManager(emf));
    }

    private Church church(String name) {
        Church church = new Church();
        church.setChurchName(name);
        church.setCountry("HU");
        em.persist(church);
        return church;
    }

    private User user(String last, Church church, boolean member) {
        User user = new User();
        user.setUsername(UUID.randomUUID().toString().substring(0, 20));
        user.setPassword("x");
        user.setRole(com.ktk.dukappservice.enums.Role.USER);
        user.setFirstname("Test");
        user.setLastname(last);
        user.setChurch(church);
        user.setMember(member);
        em.persist(user);
        return user;
    }

    private Page<User> find(Long churchId, boolean noChurch, Boolean member, String keyword, int size) {
        return users.fetchByQuery(null, null, null, churchId, noChurch, member != null, member != null && member, keyword,
                PageRequest.of(0, size));
    }

    @Test
    void filtersByChurchMembershipAndName() {
        String tag = "Zq" + UUID.randomUUID().toString().substring(0, 6);
        tx.executeWithoutResult(status -> {
            Church a = church("A");
            Church b = church("B");
            user(tag + "a1", a, true);
            user(tag + "a2", a, false);
            user(tag + "b1", b, true);
            user(tag + "n1", null, false);
            user(tag + "n2", null, true);
        });

        assertThat(find(null, false, null, tag, 2).getTotalElements()).isEqualTo(5);
        assertThat(find(null, true, null, tag, 1).getTotalElements()).isEqualTo(2);
        assertThat(find(null, false, true, tag, 2).getTotalElements()).isEqualTo(3);
        assertThat(find(null, false, false, tag, 2).getTotalElements()).isEqualTo(2);
        assertThat(find(null, true, true, tag, 5).getContent()).extracting(User::getLastname).containsExactly(tag + "n2");
        assertThat(find(null, false, null, tag + "A1", 5).getTotalElements()).isEqualTo(1);
        Long churchB = users.findAll().stream().filter(u -> u.getLastname().equals(tag + "b1")).findFirst().orElseThrow().getChurch().getId();
        assertThat(find(churchB, false, null, tag, 5).getTotalElements()).isEqualTo(1);
    }
}
