package com.ktk.dukappservice.data.usercamps;

import com.ktk.dukappservice.data.camps.Camp;
import com.ktk.dukappservice.data.camps.CampFees;
import com.ktk.dukappservice.data.camps.CampRepository;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

/**
 * Creates camp registrations from a CSV of {@code myShareId, campId} rows (comma, semicolon or tab separated,
 * an optional header line). Users are matched by {@code User.myShareID}. Rows whose user or camp doesn't exist,
 * invalid rows and registrations that already exist (or repeat in the file) are reported and skipped, so running
 * it twice creates nothing the second time. The price is the camp's fee for the user's age band ({@link CampFees}),
 * {@code participates} is true. With {@code dryRun} nothing is written. The created rows are audit logged like
 * other entities.
 */
@Service
public class CampRegistrationImportService {

    public static final int MAX_ROWS = 5000;

    public enum RowStatus { CREATE, DUPLICATE, UNKNOWN_USER, UNKNOWN_CAMP, INVALID }

    public record Row(int line, String text, Long myShareId, Long campId, Long userId, String name, String campName,
                      Integer price, boolean under18, boolean noBirthDate, RowStatus status) {
    }

    public record Result(boolean dryRun, int created, Map<RowStatus, Integer> counts, List<Row> rows) {
    }

    private final UserRepository userRepository;
    private final CampRepository campRepository;
    private final UserCampRepository userCampRepository;

    public CampRegistrationImportService(UserRepository userRepository, CampRepository campRepository,
                                         UserCampRepository userCampRepository) {
        this.userRepository = userRepository;
        this.campRepository = campRepository;
        this.userCampRepository = userCampRepository;
    }

    @Transactional
    public Result importCsv(String csv, boolean dryRun) {
        if (csv == null || csv.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The file is empty");
        }
        List<String> lines = csv.strip().lines().toList();
        if (lines.size() > MAX_ROWS + 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At most " + MAX_ROWS + " rows");
        }
        Map<Long, Optional<User>> users = new HashMap<>();
        Map<Long, Optional<Camp>> camps = new HashMap<>();
        Set<String> existing = null;
        Set<String> seen = new HashSet<>();
        List<Row> rows = new ArrayList<>();
        List<UserCamp> toCreate = new ArrayList<>();

        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i).replace("﻿", "").trim();
            if (text.isEmpty()) {
                continue;
            }
            String[] parts = text.split("\\s*[,;\\t]\\s*");
            Long myShareId = parts.length >= 2 ? parseId(parts[0]) : null;
            Long campId = parts.length >= 2 ? parseId(parts[1]) : null;
            if (myShareId == null || campId == null) {
                if (i == 0 && rows.isEmpty()) {
                    continue; // header
                }
                rows.add(new Row(i + 1, text, myShareId, campId, null, null, null, null, false, false, RowStatus.INVALID));
                continue;
            }
            Optional<Camp> camp = camps.computeIfAbsent(campId, id -> campRepository.findById(id).filter(c -> !c.isLeftover()));
            Optional<User> user = users.computeIfAbsent(myShareId, userRepository::findByMyShareID);
            if (user.isEmpty()) {
                rows.add(new Row(i + 1, text, myShareId, campId, null, null, camp.map(Camp::getCampName).orElse(null),
                        null, false, false, RowStatus.UNKNOWN_USER));
                continue;
            }
            User u = user.get();
            if (camp.isEmpty()) {
                rows.add(new Row(i + 1, text, myShareId, campId, u.getId(), u.getFullName(), null, null, false, false,
                        RowStatus.UNKNOWN_CAMP));
                continue;
            }
            Camp c = camp.get();
            if (existing == null) {
                existing = existingPairs(lines);
            }
            String key = u.getId() + ":" + c.getId();
            boolean under18 = CampFees.isUnder18(c, u);
            int price = CampFees.priceFor(c, u);
            if (existing.contains(key) || !seen.add(key)) {
                rows.add(new Row(i + 1, text, myShareId, campId, u.getId(), u.getFullName(), c.getCampName(), null,
                        under18, u.getBirthDate() == null, RowStatus.DUPLICATE));
                continue;
            }
            rows.add(new Row(i + 1, text, myShareId, campId, u.getId(), u.getFullName(), c.getCampName(), price,
                    under18, u.getBirthDate() == null, RowStatus.CREATE));
            UserCamp userCamp = new UserCamp();
            userCamp.setUser(u);
            userCamp.setCamp(c);
            userCamp.setPrice(price);
            userCamp.setParticipates(true);
            toCreate.add(userCamp);
        }
        if (!dryRun && !toCreate.isEmpty()) {
            userCampRepository.saveAll(toCreate);
        }
        Map<RowStatus, Integer> counts = new EnumMap<>(RowStatus.class);
        for (RowStatus status : RowStatus.values()) {
            counts.put(status, 0);
        }
        rows.forEach(r -> counts.merge(r.status(), 1, Integer::sum));
        return new Result(dryRun, dryRun ? 0 : toCreate.size(), counts, rows);
    }

    /** The {@code userId:campId} registrations that already exist for the camps named in the file. */
    private Set<String> existingPairs(List<String> lines) {
        Set<Long> campIds = new HashSet<>();
        for (String line : lines) {
            String[] parts = line.replace("﻿", "").trim().split("\\s*[,;\\t]\\s*");
            Long campId = parts.length >= 2 ? parseId(parts[1]) : null;
            if (campId != null) {
                campIds.add(campId);
            }
        }
        Set<String> pairs = new HashSet<>();
        for (Object[] pair : userCampRepository.findUserAndCampIds(campIds)) {
            pairs.add(pair[0] + ":" + pair[1]);
        }
        return pairs;
    }

    static Long parseId(String text) {
        String value = text.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1).trim();
        }
        if (value.isEmpty() || value.length() > 18 || !value.chars().allMatch(Character::isDigit)) {
            return null;
        }
        return Long.parseLong(value);
    }
}
