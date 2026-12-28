package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampFees;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.enums.Permission;
import com.ktk.dukappservice.service.BaseService;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Camp registrations. A user may register themselves; {@code CAMP_MANAGE} registers anybody, sets a custom price,
 * moves a registration to another camp and deletes registrations. Without a price the camp's fee for the user's
 * age band is used ({@link CampFees}).
 */
@Service
public class UserCampService extends BaseService<UserCamp, Long> {

    private final UserCampRepository userCampRepository;
    private final CampRepository campRepository;

    public UserCampService(UserCampRepository userCampRepository, CampRepository campRepository) {
        this.userCampRepository = userCampRepository;
        this.campRepository = campRepository;
    }

    public List<UserCamp> fetchByQuery(User user, Camp camp, Season season, Boolean participates){
        return userCampRepository.fetchByQuery(user, camp, season, participates);
    }

    @Transactional
    public UserCamp register(User actor, User user, Long campId, Integer price, boolean participates) {
        boolean manager = actor.hasPermission(Permission.CAMP_MANAGE);
        if (!manager && !actor.getId().equals(user.getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission denied!");
        }
        Camp camp = findCamp(campId);
        if (userCampRepository.existsByUserAndCamp(user, camp)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The user is already registered for this camp");
        }
        UserCamp userCamp = new UserCamp();
        userCamp.setUser(user);
        userCamp.setCamp(camp);
        userCamp.setParticipates(participates);
        userCamp.setPrice(manager && price != null ? validPrice(price) : CampFees.priceFor(camp, user));
        return save(userCamp);
    }

    /** Only managers change the camp or the price; the user may change whether they take part. */
    @Transactional
    public UserCamp update(User actor, Long userCampId, Long campId, Integer price, boolean participates) {
        UserCamp userCamp = userCampRepository.findById(userCampId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No userCamp with id: " + userCampId));
        boolean manager = actor.hasPermission(Permission.CAMP_MANAGE);
        if (!manager && !actor.getId().equals(userCamp.getUser().getId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission denied!");
        }
        notLeftover(userCamp.getCamp());
        if (manager) {
            if (campId != null && !campId.equals(userCamp.getCamp().getId())) {
                Camp camp = findCamp(campId);
                if (userCampRepository.existsByUserAndCamp(userCamp.getUser(), camp)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "The user is already registered for this camp");
                }
                userCamp.setCamp(camp);
            }
            if (price != null) {
                userCamp.setPrice(validPrice(price));
            }
        }
        userCamp.setParticipates(participates);
        return save(userCamp);
    }

    @Transactional
    public void delete(User actor, Long userCampId) {
        if (!actor.hasPermission(Permission.CAMP_MANAGE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission denied!");
        }
        UserCamp userCamp = userCampRepository.findById(userCampId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No userCamp with id: " + userCampId));
        notLeftover(userCamp.getCamp());
        userCampRepository.delete(userCamp);
    }

    private Camp findCamp(Long campId) {
        if (campId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Camp is missing");
        }
        Camp camp = campRepository.findById(campId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No camp with id: " + campId));
        notLeftover(camp);
        return camp;
    }

    /** The goal contains the price of these registrations, so only {@code ShortfallService} may change them. */
    private static void notLeftover(Camp camp) {
        if (camp.isLeftover()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Last season's shortfall is booked automatically");
        }
    }

    private static int validPrice(int price) {
        if (price < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The price can't be negative");
        }
        return price;
    }

    @Override
    protected JpaRepository<UserCamp, Long> getRepository() {
        return userCampRepository;
    }

    @Override
    public Class<UserCamp> getEntityClass() {
        return UserCamp.class;
    }

    @Override
    public UserCamp createEntity() {
        return new UserCamp();
    }

    public List<UserCamp> findAllByUser(User user){
        return userCampRepository.findAllByUser(user);
    }
}
