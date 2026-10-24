package com.ktk.dukappservice.data.readingplan;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ReadingPlanSeederTest {
    private final ReadingPlanRepository plans = mock(ReadingPlanRepository.class);
    private final ReadingPlanWeekRepository weeks = mock(ReadingPlanWeekRepository.class);
    private final ReadingPlanTextRepository texts = mock(ReadingPlanTextRepository.class);

    @BeforeEach
    void setUp() {
        when(plans.save(any(ReadingPlan.class))).thenAnswer(i -> {
            ReadingPlan p = i.getArgument(0);
            p.setId(1L);
            return p;
        });
        when(texts.findByPlanIdAndLanguageCode(any(), any())).thenReturn(Optional.empty());
    }

    @Test
    void firstStartCreatesThePsalmsPlanWithFourWeeksAndAnEnglishText() {
        when(plans.count()).thenReturn(0L);
        when(plans.findAll()).thenAnswer(i -> {
            ReadingPlan p = new ReadingPlan();
            p.setId(1L);
            p.setTitle(ReadingPlanSeeder.PSALMS_TITLE);
            return List.of(p);
        });

        new ReadingPlanSeeder(plans, weeks, texts, true).seed();

        verify(weeks, times(4)).save(any());
        verify(texts).save(argThat(t -> t.getLanguageCode().equals("en") && t.getTitle().equals("Psalms reading plan")));
    }

    @Test
    void aPlanCreatedEarlierGetsItsMissingTranslationAndNothingElseChanges() {
        ReadingPlan existing = new ReadingPlan();
        existing.setId(5L);
        existing.setTitle(ReadingPlanSeeder.PSALMS_TITLE);
        when(plans.count()).thenReturn(1L);
        when(plans.findAll()).thenReturn(List.of(existing));

        new ReadingPlanSeeder(plans, weeks, texts, true).seed();

        verify(plans, never()).save(any());
        verify(weeks, never()).save(any());
        verify(texts).save(argThat(t -> t.getPlan() == existing && t.getLanguageCode().equals("en")));
    }

    @Test
    void anExistingTranslationIsNotOverwritten() {
        ReadingPlan existing = new ReadingPlan();
        existing.setId(5L);
        existing.setTitle(ReadingPlanSeeder.PSALMS_TITLE);
        when(plans.count()).thenReturn(1L);
        when(plans.findAll()).thenReturn(List.of(existing));
        when(texts.findByPlanIdAndLanguageCode(5L, "en")).thenReturn(Optional.of(new ReadingPlanText()));

        new ReadingPlanSeeder(plans, weeks, texts, true).seed();

        verify(texts, never()).save(any());
    }

    @Test
    void otherPlansAreLeftAlone() {
        ReadingPlan other = new ReadingPlan();
        other.setId(9L);
        other.setTitle("Some other plan");
        when(plans.count()).thenReturn(1L);
        when(plans.findAll()).thenReturn(List.of(other));

        new ReadingPlanSeeder(plans, weeks, texts, true).seed();

        verify(texts, never()).save(any());
    }

    @Test
    void switchedOffItDoesNothing() {
        new ReadingPlanSeeder(plans, weeks, texts, false).seed();

        verifyNoInteractions(plans, weeks, texts);
    }

    @Test
    void theSeededTitleIsWhatTheAppShowsInHungarian() {
        assertThat(ReadingPlanSeeder.PSALMS_TITLE).isEqualTo("Zsoltárok olvasási terv");
    }
}
