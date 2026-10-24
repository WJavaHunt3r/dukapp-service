package com.ktk.dukappservice.data.camps;

import com.ktk.dukappservice.data.seasons.Season;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The camps list query against an in-memory H2 database: its count query runs when there are more camps than fit on a page. */
class CampRepositoryTest {
    private static EntityManagerFactory emf;

    @BeforeAll
    static void startDatabase() {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource("jdbc:h2:mem:camps;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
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
    void campsAreCountedAndPagedAndFilteredBySeason() {
        EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        CampRepository camps = new JpaRepositoryFactory(em).getRepository(CampRepository.class);
        new TransactionTemplate(new JpaTransactionManager(emf)).executeWithoutResult(status -> {
            Season season = new Season();
            season.setSeasonYear(2040);
            season = em.merge(season);
            Season other = new Season();
            other.setSeasonYear(2041);
            other = em.merge(other);
            for (int n = 1; n <= 5; n++) {
                em.merge(camp(season, "Camp " + n));
            }
            em.merge(camp(other, "Elsewhere"));
            em.flush();

            var page = camps.fetchByQuery(2040, PageRequest.of(0, 2, Sort.by("campName")));
            var all = camps.fetchByQuery(null, PageRequest.of(0, 2));

            assertThat(page.getTotalElements()).isEqualTo(5);
            assertThat(page.getContent()).extracting(Camp::getCampName).containsExactly("Camp 1", "Camp 2");
            assertThat(all.getTotalElements()).isEqualTo(6);
        });
    }

    private static Camp camp(Season season, String name) {
        Camp camp = new Camp();
        camp.setSeason(season);
        camp.setCampName(name);
        camp.setCampDate(LocalDate.of(2040, 7, 1));
        camp.setFinanceCheckDate(LocalDate.of(2040, 6, 1));
        camp.setU18BrunstadFee(0);
        camp.setU18LocalFee(0);
        camp.setO18BrunstadFee(0);
        camp.setO18LocalFee(0);
        return camp;
    }
}
