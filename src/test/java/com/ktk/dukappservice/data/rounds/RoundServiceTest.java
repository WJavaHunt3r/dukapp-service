package com.ktk.dukappservice.data.rounds;

import com.ktk.dukappservice.data.seasons.Season;
import com.ktk.dukappservice.data.seasons.SeasonService;
import com.ktk.dukappservice.dto.RoundEditDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class RoundServiceTest {
    private final RoundRepository repository = mock(RoundRepository.class);
    private final SeasonService seasonService = mock(SeasonService.class);
    private RoundService service;
    private Season season;

    @BeforeEach
    void setUp() {
        service = new RoundService(repository, seasonService);
        season = new Season();
        season.setId(3L);
        when(seasonService.findById(3L)).thenReturn(Optional.of(season));
        when(repository.save(any(Round.class))).thenAnswer(i -> i.getArgument(0));
    }

    private RoundEditDto dto() {
        RoundEditDto dto = new RoundEditDto();
        dto.setSeasonId(3L);
        dto.setRoundNumber(10);
        dto.setStartDateTime(LocalDateTime.of(2026, 10, 1, 0, 0));
        dto.setEndDateTime(LocalDateTime.of(2026, 10, 31, 23, 59));
        dto.setMyShareGoal(110.0);
        return dto;
    }

    private static void assertStatus(Throwable e, HttpStatus status) {
        assertThat(e).isInstanceOfSatisfying(ResponseStatusException.class, r -> assertThat(r.getStatusCode()).isEqualTo(status));
    }

    @Test
    void aNewRoundIsActiveWithDefaultsAndTheFreezeADayBeforeTheEnd() {
        Round round = service.create(dto());

        assertThat(round.getActiveRound()).isTrue();
        assertThat(round.getUserRoundsCreated()).isFalse();
        assertThat(round.getFreezeDateTime()).isEqualTo(LocalDateTime.of(2026, 10, 30, 23, 59));
        assertThat(round.getLocalMyShareGoal()).isEqualTo(110.0);
        assertThat(round.getSamvirkGoal()).isZero();
    }

    @Test
    void aRoundMustEndAfterItStarts() {
        RoundEditDto dto = dto();
        dto.setEndDateTime(dto.getStartDateTime());

        assertStatus(catchThrowable(() -> service.create(dto)), HttpStatus.BAD_REQUEST);
    }

    @Test
    void overlappingRoundsAreRefused() {
        when(repository.countOverlapping(any(), any(), eq(-1L))).thenReturn(1L);

        assertStatus(catchThrowable(() -> service.create(dto())), HttpStatus.CONFLICT);
        verify(repository, never()).save(any());
    }

    @Test
    void aSeasonCannotHaveTheSameRoundNumberTwice() {
        when(repository.countWithNumber(3L, 10, -1L)).thenReturn(1L);

        assertStatus(catchThrowable(() -> service.create(dto())), HttpStatus.CONFLICT);
    }

    @Test
    void anUnknownSeasonIsABadRequest() {
        RoundEditDto dto = dto();
        dto.setSeasonId(99L);
        when(seasonService.findById(99L)).thenReturn(Optional.empty());

        assertStatus(catchThrowable(() -> service.create(dto)), HttpStatus.BAD_REQUEST);
    }

    @Test
    void updateKeepsWhatTheFormDoesNotEdit() {
        Round existing = new Round();
        existing.setId(8L);
        existing.setSeason(season);
        existing.setRoundNumber(10);
        existing.setChurchGoal(80);
        existing.setSamvirkChurchStatus(72.2);
        existing.setUserRoundsCreated(true);
        when(repository.findById(8L)).thenReturn(Optional.of(existing));
        RoundEditDto dto = dto();
        dto.setMyShareGoal(120.0);
        dto.setActiveRound(false);

        Round updated = service.update(8L, dto);

        assertThat(updated.getMyShareGoal()).isEqualTo(120.0);
        assertThat(updated.getActiveRound()).isFalse();
        assertThat(updated.getChurchGoal()).isEqualTo(80);
        assertThat(updated.getUserRoundsCreated()).isTrue();
        // an unchanged number is not checked against itself or old duplicates
        verify(repository, never()).countWithNumber(any(), any(), any());
    }

    @Test
    void updatingAnUnknownRoundIsNotFound() {
        when(repository.findById(8L)).thenReturn(Optional.empty());

        assertStatus(catchThrowable(() -> service.update(8L, dto())), HttpStatus.NOT_FOUND);
    }

    @Test
    void aNewRoundStartsWithAChurchStatusOfZeroUnlessOneIsGiven() {
        assertThat(service.create(dto()).getSamvirkChurchStatus()).isEqualTo(0.0);

        RoundEditDto withStatus = dto();
        withStatus.setSamvirkChurchStatus(72.2);
        assertThat(service.create(withStatus).getSamvirkChurchStatus()).isEqualTo(72.2);
    }

    @Test
    void updateChangesTheChurchStatusAndLeavesItWhenNotSent() {
        Round existing = new Round();
        existing.setId(8L);
        existing.setSeason(season);
        existing.setRoundNumber(10);
        existing.setSamvirkChurchStatus(72.2);
        when(repository.findById(8L)).thenReturn(Optional.of(existing));

        assertThat(service.update(8L, dto()).getSamvirkChurchStatus()).isEqualTo(72.2); // not sent: kept

        RoundEditDto changed = dto();
        changed.setSamvirkChurchStatus(81.5);
        assertThat(service.update(8L, changed).getSamvirkChurchStatus()).isEqualTo(81.5);

        RoundEditDto zero = dto();
        zero.setSamvirkChurchStatus(0.0);
        assertThat(service.update(8L, zero).getSamvirkChurchStatus()).isEqualTo(0.0); // zero is a value, not "not sent"
    }
}
