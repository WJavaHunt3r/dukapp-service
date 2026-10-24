package com.ktk.dukappservice.data.rounds;

import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.dto.RoundEditDto;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.ktk.dukappservice.service.BaseService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class RoundService extends BaseService<Round, Long> {

    private final RoundRepository roundRepository;

    private final SeasonService seasonService;

    public RoundService(RoundRepository roundRepository, SeasonService seasonService) {
        this.roundRepository = roundRepository;
        this.seasonService = seasonService;
    }

    /**
     * Creates a round from the admin's form. Rounds can't be deleted (their points and statistics hang on them); one
     * that is no longer wanted is set inactive instead.
     */
    @Transactional
    public Round create(RoundEditDto dto) {
        Round round = new Round();
        round.setActiveRound(true);
        round.setUserRoundsCreated(false);
        round.setChurchGoal(0);
        round.setSamvirkChurchStatus(0.0);
        return apply(round, dto, -1L, true);
    }

    @Transactional
    public Round update(Long id, RoundEditDto dto) {
        Round round = findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No round with id: " + id));
        boolean numberChanged = !round.getRoundNumber().equals(dto.getRoundNumber())
                || round.getSeason() == null || !round.getSeason().getId().equals(dto.getSeasonId());
        return apply(round, dto, id, numberChanged);
    }

    private Round apply(Round round, RoundEditDto dto, Long exceptId, boolean checkNumber) {
        if (!dto.getEndDateTime().isAfter(dto.getStartDateTime())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The round must end after it starts.");
        }
        LocalDateTime freeze = dto.getFreezeDateTime() != null ? dto.getFreezeDateTime() : dto.getEndDateTime().minusDays(1);
        if (freeze.isBefore(dto.getStartDateTime()) || freeze.isAfter(dto.getEndDateTime())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The freeze date must be within the round.");
        }
        Season season = seasonService.findById(dto.getSeasonId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No season with id: " + dto.getSeasonId()));
        // The current round is found by date, so two rounds must never cover the same moment
        if (roundRepository.countOverlapping(dto.getStartDateTime(), dto.getEndDateTime(), exceptId) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Another round overlaps this period.");
        }
        if (checkNumber && roundRepository.countWithNumber(season.getId(), dto.getRoundNumber(), exceptId) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This season already has a round " + dto.getRoundNumber() + ".");
        }
        round.setSeason(season);
        round.setRoundNumber(dto.getRoundNumber());
        round.setStartDateTime(dto.getStartDateTime());
        round.setEndDateTime(dto.getEndDateTime());
        round.setFreezeDateTime(freeze);
        round.setMyShareGoal(dto.getMyShareGoal());
        round.setLocalMyShareGoal(dto.getLocalMyShareGoal() != null ? dto.getLocalMyShareGoal() : dto.getMyShareGoal());
        round.setSamvirkGoal(dto.getSamvirkGoal() != null ? dto.getSamvirkGoal() : 0);
        round.setSamvirkChurchGoal(dto.getSamvirkChurchGoal() != null ? dto.getSamvirkChurchGoal() : 0);
        if (dto.getActiveRound() != null) {
            round.setActiveRound(dto.getActiveRound());
        }
        if (dto.getSamvirkChurchStatus() != null) {
            round.setSamvirkChurchStatus(dto.getSamvirkChurchStatus());
        }
        return save(round);
    }

    public Iterable<Round> findAllByRoundYear(int year) {
        return fetchByQuery(year, true, null);
    }

    public Iterable<Round> fetchByQuery(Integer year, Boolean isActive, Pageable pageable) {
        return roundRepository.fetchByQuery(year, isActive, pageable);
    }

    public Optional<Round> findRoundByDate(LocalDateTime dateTime) {
        return roundRepository.findRoundByDate(dateTime);
    }

    public Round getCurrentRound() {
        return roundRepository.getLastRound();
    }

    @Override
    protected JpaRepository<Round, Long> getRepository() {
        return roundRepository;
    }

    @Override
    public Class<Round> getEntityClass() {
        return Round.class;
    }

    @Override
    public Round createEntity() {
        return new Round();
    }

    public Round createNextRound(Season season) {

        Optional<Round> round = findRoundByDate(LocalDateTime.now());
        if (round.isEmpty()) {

            LocalDate date = LocalDate.now();
            Optional<Round> previousRound = findRoundByDate(LocalDateTime.now().minusDays(3));
            Round r = new Round();
            int monthNumber = date.getMonthValue();
            r.setStartDateTime(LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), 0, 0));
            LocalDateTime sat = r.getStartDateTime().plusDays(6);
            r.setEndDateTime(LocalDateTime.of(date.getYear(), date.getMonth(), date.getMonth().maxLength(), 23, 59));

            r.setFreezeDateTime(r.getEndDateTime().minusDays(1));
            r.setSamvirkChurchGoal(0);
            r.setActiveRound(true);
            r.setSamvirkOnTrackPoints(0);
            r.setSamvirkMaxPoints(0);

            r.setChurchGoal(80);
            r.setSamvirkChurchStatus(72.2);
            r.setMyShareGoal((double) (monthNumber * 11));
            r.setLocalMyShareGoal((double) (monthNumber * 11));
            r.setRoundNumber(LocalDate.now().getMonthValue());
            r.setSeason(season);
            r.setUserRoundsCreated(false);
            r.setSamvirkGoal(0);

            return save(r);
        }
        return round.get();
    }
}
