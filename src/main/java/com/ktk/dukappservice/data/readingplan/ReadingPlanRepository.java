package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReadingPlanRepository extends JpaRepository<ReadingPlan, Long> {

    Optional<ReadingPlan> findFirstByActiveTrueOrderByStartDateDesc();

    List<ReadingPlan> findByActiveTrueOrderByStartDateDesc();
}
