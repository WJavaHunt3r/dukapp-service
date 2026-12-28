package com.ktk.dukappservice.data.camps;

import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.service.BaseService;
import org.springframework.data.domain.Pageable;
import com.ktk.dukappservice.data.usercamps.UserCampRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Optional;

@Service
public class CampService extends BaseService<Camp, Long> {

    private final CampRepository campRepository;
    private final SeasonService seasonService;
    private final UserCampRepository userCampRepository;

    public CampService(CampRepository campRepository, SeasonService seasonService, UserCampRepository userCampRepository) {
        this.campRepository = campRepository;
        this.seasonService = seasonService;
        this.userCampRepository = userCampRepository;
    }

    /** Creates a camp; its season is found by id or by year (a missing season of that year is created). */
    @Transactional
    public Camp create(Camp camp) {
        camp.setId(null);
        camp.setLeftover(false);
        return save(validated(camp));
    }

    @Transactional
    public Camp update(Long campId, Camp camp) {
        Camp existing = campId == null ? null : campRepository.findById(campId).orElse(null);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No camp with id: " + campId);
        }
        if (existing.isLeftover()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Last season's shortfall is booked automatically");
        }
        if (camp.getId() != null && !camp.getId().equals(campId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid campId");
        }
        camp.setId(campId);
        camp.setLeftover(false);
        return save(validated(camp));
    }

    /** Only camps without registrations can be deleted (409 otherwise). */
    @Transactional
    public void delete(Long campId) {
        Camp camp = campRepository.findById(campId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No camp with id: " + campId));
        if (userCampRepository.existsByCamp(camp)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The camp has registrations");
        }
        campRepository.delete(camp);
    }

    private Camp validated(Camp camp) {
        if (camp.getCampName() == null || camp.getCampName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Camp name is missing");
        }
        camp.setCampName(camp.getCampName().trim());
        if (camp.getCampDate() == null || camp.getFinanceCheckDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Camp date and finance check date are required");
        }
        for (Integer fee : new Integer[]{camp.getU18BrunstadFee(), camp.getU18LocalFee(), camp.getO18BrunstadFee(), camp.getO18LocalFee()}) {
            if (fee != null && fee < 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Fees can't be negative");
            }
        }
        camp.setU18BrunstadFee(orZero(camp.getU18BrunstadFee()));
        camp.setU18LocalFee(orZero(camp.getU18LocalFee()));
        camp.setO18BrunstadFee(orZero(camp.getO18BrunstadFee()));
        camp.setO18LocalFee(orZero(camp.getO18LocalFee()));
        camp.setSeason(resolveSeason(camp.getSeason()));
        return camp;
    }

    private Season resolveSeason(Season season) {
        if (season == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Season is missing");
        }
        if (season.getId() != null) {
            return seasonService.findById(season.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "No season with id: " + season.getId()));
        }
        if (season.getSeasonYear() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Season is missing");
        }
        return seasonService.createSeasonForYear(season.getSeasonYear());
    }

    private static int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    @Override
    protected JpaRepository<Camp, Long> getRepository() {
        return campRepository;
    }

    public Iterable<Camp> fetchByQuery(Integer seasonYear, Pageable pageable) {
        return campRepository.fetchByQuery(seasonYear, pageable);
    }

    @Override
    public Class<Camp> getEntityClass() {
        return Camp.class;
    }

    @Override
    public Camp createEntity() {
        return new Camp();
    }

    public Camp createPaskeCamp() {
        Optional<Camp> camp = campRepository.findByCampName("Påske Camp");
        if (camp.isPresent()) {
            return camp.get();
        }

        Camp paskeCamp = createEntity();
        paskeCamp.setCampDate(LocalDate.of(2025, 4, 12));
        paskeCamp.setCampName("Påske Camp");
        paskeCamp.setFinanceCheckDate(LocalDate.of(2025, 4, 1));
        paskeCamp.setO18BrunstadFee(100000);
        paskeCamp.setO18LocalFee(160000);
        paskeCamp.setU18BrunstadFee(60000);
        paskeCamp.setU18LocalFee(100000);
        Optional<Season> season = seasonService.findBySeasonYear(2025);
        if (season.isEmpty()) {
            paskeCamp.setSeason(seasonService.createSeasonForYear(LocalDate.now().getYear()+1));
        } else {
            season.ifPresent(paskeCamp::setSeason);
        }
        return save(paskeCamp);
    }
}
