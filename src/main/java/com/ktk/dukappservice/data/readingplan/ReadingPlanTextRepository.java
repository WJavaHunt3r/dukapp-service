package com.ktk.dukappservice.data.readingplan;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ReadingPlanTextRepository extends JpaRepository<ReadingPlanText, Long> {

    Optional<ReadingPlanText> findByPlanIdAndLanguageCode(Long planId, String languageCode);
}
