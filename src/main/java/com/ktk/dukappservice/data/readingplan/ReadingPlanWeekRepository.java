package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReadingPlanWeekRepository extends JpaRepository<ReadingPlanWeek, Long> {

    List<ReadingPlanWeek> findByPlanIdOrderByWeekNumber(Long planId);
}
