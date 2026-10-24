package com.ktk.dukappservice.data.readingplan;

import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.ReadingPlanArticleDto;
import com.ktk.dukappservice.dto.ReadingPlanArticleEditDto;
import com.ktk.dukappservice.dto.ReadingPlanArticleTextEditDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class ReadingPlanArticleServiceTest {
    private static final String TEXT = "[{\"insert\":\"Hello\"},{\"insert\":\"\\n\"}]";

    private final ReadingPlanService plans = mock(ReadingPlanService.class);
    private final ReadingPlanArticleRepository articles = mock(ReadingPlanArticleRepository.class);
    private final ReadingPlanArticleReadRepository reads = mock(ReadingPlanArticleReadRepository.class);
    private final ReadingPlanArticleTextRepository texts = mock(ReadingPlanArticleTextRepository.class);
    private ReadingPlanArticleService service;
    private ReadingPlan plan;
    private User user;

    @BeforeEach
    void setUp() {
        service = new ReadingPlanArticleService(plans, articles, reads, texts);
        plan = new ReadingPlan();
        plan.setId(1L);
        plan.setStartDate(LocalDate.of(2026, 10, 21));
        plan.setEndDate(LocalDate.of(2026, 11, 13));
        when(plans.get(1L)).thenReturn(plan);
        when(plans.isOpen(plan)).thenReturn(true);
        when(articles.save(any(ReadingPlanArticle.class))).thenAnswer(i -> {
            ReadingPlanArticle a = i.getArgument(0);
            if (a.getId() == null) {
                a.setId(10L);
            }
            return a;
        });
        user = new User();
        user.setId(7L);
    }

    private ReadingPlanArticle article(long id, boolean published) {
        ReadingPlanArticle a = new ReadingPlanArticle();
        a.setId(id);
        a.setPlan(plan);
        a.setTitle("Title " + id);
        a.setBody(TEXT);
        a.setPoints(3);
        a.setPublished(published);
        return a;
    }

    private ReadingPlanArticleEditDto edit(String body, boolean published) {
        ReadingPlanArticleEditDto dto = new ReadingPlanArticleEditDto();
        dto.setTitle("  A title ");
        dto.setBody(body);
        dto.setPoints(4);
        dto.setPublished(published);
        return dto;
    }

    private static void assertStatus(Throwable e, HttpStatus status) {
        assertThat(e).isInstanceOfSatisfying(ResponseStatusException.class, r -> assertThat(r.getStatusCode()).isEqualTo(status));
    }

    @Test
    void readersOnlySeePublishedArticlesWithoutTheirTextAndWithTheirOwnReadFlag() {
        when(articles.findByPlanIdAndPublishedTrueOrderByIdDesc(1L)).thenReturn(List.of(article(2, true), article(1, true)));
        when(reads.findReadArticleIds(1L, 7L)).thenReturn(List.of(1L));

        List<ReadingPlanArticleDto> list = service.list(1L, user, false, null);

        assertThat(list).extracting(ReadingPlanArticleDto::id).containsExactly(2L, 1L);
        assertThat(list).extracting(ReadingPlanArticleDto::read).containsExactly(false, true);
        assertThat(list).allSatisfy(a -> assertThat(a.body()).isNull());
        verify(articles, never()).findByPlanIdOrderByIdDesc(anyLong());
    }

    @Test
    void managersAlsoSeeDrafts() {
        when(articles.findByPlanIdOrderByIdDesc(1L)).thenReturn(List.of(article(2, false), article(1, true)));

        assertThat(service.list(1L, user, true, null)).extracting(ReadingPlanArticleDto::published).containsExactly(false, true);
    }

    @Test
    void aDraftIsNotFoundForReadersButOpenForManagers() {
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article(5, false)));

        assertStatus(catchThrowable(() -> service.get(1L, 5L, user, false, null)), HttpStatus.NOT_FOUND);
        assertThat(service.get(1L, 5L, user, true, null).body()).isEqualTo(TEXT);
    }

    @Test
    void readingAnArticleStoresOneReadAndDoingItTwiceChangesNothing() {
        ReadingPlanArticle article = article(5, true);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article));

        assertThat(service.markRead(1L, 5L, user).read()).isTrue();
        verify(reads).save(argThat(r -> r.getArticle() == article && r.getUser() == user));

        when(reads.existsByArticleIdAndUserId(5L, 7L)).thenReturn(true);
        service.markRead(1L, 5L, user);
        verify(reads, times(1)).save(any());
    }

    @Test
    void takingTheMarkBackDeletesIt() {
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article(5, true)));

        assertThat(service.unmarkRead(1L, 5L, user).read()).isFalse();

        verify(reads).deleteByArticleIdAndUserId(5L, 7L);
    }

    @Test
    void nothingCanBeReadOutsideThePlanPeriodOrFromADraft() {
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article(5, true)));
        when(articles.findByIdAndPlanId(6L, 1L)).thenReturn(Optional.of(article(6, false)));
        when(plans.isOpen(plan)).thenReturn(false);

        assertStatus(catchThrowable(() -> service.markRead(1L, 5L, user)), HttpStatus.CONFLICT);
        assertStatus(catchThrowable(() -> service.unmarkRead(1L, 5L, user)), HttpStatus.CONFLICT);
        when(plans.isOpen(plan)).thenReturn(true);
        assertStatus(catchThrowable(() -> service.markRead(1L, 6L, user)), HttpStatus.NOT_FOUND);
        verify(reads, never()).save(any());
    }

    @Test
    void createStoresTheTrimmedTitlePointsAndDraftState() {
        ReadingPlanArticleDto created = service.create(1L, edit(TEXT, false));

        assertThat(created.title()).isEqualTo("A title");
        assertThat(created.points()).isEqualTo(4);
        assertThat(created.published()).isFalse();
        assertThat(created.createdDateTime()).isNotNull();
        verify(articles).save(argThat(a -> a.getPlan() == plan && TEXT.equals(a.getBody())));
    }

    @Test
    void aDraftMayBeEmptyButPublishingNeedsText() {
        assertThat(service.create(1L, edit(null, false)).published()).isFalse();
        assertStatus(catchThrowable(() -> service.create(1L, edit(null, true))), HttpStatus.BAD_REQUEST);
        assertStatus(catchThrowable(() -> service.create(1L, edit("[{\"insert\":\"  \\n\"}]", true))), HttpStatus.BAD_REQUEST);
        assertThat(service.create(1L, edit(TEXT, true)).published()).isTrue();
    }

    @Test
    void theBodyMustBeAQuillDeltaOfReasonableSize() {
        assertStatus(catchThrowable(() -> service.create(1L, edit("not json", false))), HttpStatus.BAD_REQUEST);
        assertStatus(catchThrowable(() -> service.create(1L, edit("{\"insert\":\"x\"}", false))), HttpStatus.BAD_REQUEST);
        assertStatus(catchThrowable(() -> service.create(1L, edit("[{\"retain\":3}]", false))), HttpStatus.BAD_REQUEST);
        assertStatus(catchThrowable(() -> service.create(1L, edit("[1,2]", false))), HttpStatus.BAD_REQUEST);
        String huge = "[{\"insert\":\"" + "x".repeat(ReadingPlanArticleService.MAX_BODY_LENGTH) + "\"}]";
        assertStatus(catchThrowable(() -> service.create(1L, edit(huge, false))), HttpStatus.BAD_REQUEST);
    }

    @Test
    void updateChangesTheArticleAndDeleteRemovesItsReadsFirst() {
        ReadingPlanArticle existing = article(5, false);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(existing));

        ReadingPlanArticleDto updated = service.update(1L, 5L, edit(TEXT, true));

        assertThat(updated.published()).isTrue();
        assertThat(existing.getPoints()).isEqualTo(4);

        service.delete(1L, 5L);
        var order = inOrder(reads, articles);
        order.verify(reads).deleteAllOfArticle(5L);
        order.verify(articles).delete(existing);
    }

    @Test
    void unknownArticleIsNotFound() {
        when(articles.findByIdAndPlanId(anyLong(), anyLong())).thenReturn(Optional.empty());

        assertStatus(catchThrowable(() -> service.update(1L, 99L, edit(TEXT, false))), HttpStatus.NOT_FOUND);
        assertStatus(catchThrowable(() -> service.delete(1L, 99L)), HttpStatus.NOT_FOUND);
    }

    // ---------------------------------------------------------------- translations

    private ReadingPlanArticleText english(ReadingPlanArticle article) {
        ReadingPlanArticleText t = new ReadingPlanArticleText();
        t.setArticle(article);
        t.setLanguageCode("en");
        t.setTitle("English title");
        t.setBody("[{\"insert\":\"English text\\n\"}]");
        return t;
    }

    @Test
    void anArticleComesInTheReadersLanguageWhenTranslated() {
        ReadingPlanArticle article = article(5, true);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article));
        when(texts.findByArticleIdAndLanguageCode(5L, "en")).thenReturn(Optional.of(english(article)));

        ReadingPlanArticleDto dto = service.get(1L, 5L, user, false, "en_US");

        assertThat(dto.title()).isEqualTo("English title");
        assertThat(dto.body()).contains("English text");
        assertThat(dto.language()).isEqualTo("en");
        assertThat(dto.points()).isEqualTo(3); // points are the article's, not the translation's
        assertThat(dto.languages()).isNull(); // only managers get the list of translations
    }

    @Test
    void withoutATranslationTheDefaultTextComesAndSaysWhichLanguageItIs() {
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article(5, true)));
        when(texts.findByArticleIdAndLanguageCode(anyLong(), any())).thenReturn(Optional.empty());

        ReadingPlanArticleDto german = service.get(1L, 5L, user, false, "de");
        ReadingPlanArticleDto none = service.get(1L, 5L, user, false, null);
        ReadingPlanArticleDto hungarian = service.get(1L, 5L, user, false, "hu");

        assertThat(german.language()).isEqualTo("hu");
        assertThat(german.body()).isEqualTo(TEXT);
        assertThat(none.language()).isEqualTo("hu");
        assertThat(hungarian.title()).isEqualTo("Title 5");
        verify(texts, never()).findByArticleIdAndLanguageCode(5L, "hu"); // the default language has no translation row
    }

    @Test
    void theListTitlesAreTranslatedWithOneQueryAndTheRestStayDefault() {
        ReadingPlanArticle one = article(1, true);
        ReadingPlanArticle two = article(2, true);
        when(articles.findByPlanIdAndPublishedTrueOrderByIdDesc(1L)).thenReturn(List.of(two, one));
        when(texts.findByArticlePlanIdAndLanguageCode(1L, "en")).thenReturn(List.of(english(one)));

        List<ReadingPlanArticleDto> list = service.list(1L, user, false, "en");

        assertThat(list).extracting(ReadingPlanArticleDto::title).containsExactly("Title 2", "English title");
        assertThat(list).extracting(ReadingPlanArticleDto::language).containsExactly("hu", "en");
        verify(texts, times(1)).findByArticlePlanIdAndLanguageCode(anyLong(), any());
    }

    @Test
    void managersSeeWhichLanguagesAnArticleHas() {
        ReadingPlanArticle article = article(5, true);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article));
        when(texts.findByArticleIdOrderByLanguageCode(5L)).thenReturn(List.of(english(article)));

        assertThat(service.get(1L, 5L, user, true, null).languages()).containsExactly("hu", "en");
    }

    @Test
    void savingATranslationCreatesItAndKeepsThePointsAndPublishing() {
        ReadingPlanArticle article = article(5, true);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article));
        when(texts.findByArticleIdAndLanguageCode(5L, "en")).thenReturn(Optional.empty());
        ReadingPlanArticleTextEditDto dto = new ReadingPlanArticleTextEditDto();
        dto.setTitle("  Hello ");
        dto.setBody(TEXT);

        ReadingPlanArticleDto saved = service.saveTranslation(1L, 5L, "EN", dto);

        assertThat(saved.title()).isEqualTo("Hello");
        assertThat(saved.language()).isEqualTo("en");
        verify(texts).save(argThat(t -> t.getArticle() == article && t.getLanguageCode().equals("en") && TEXT.equals(t.getBody())));
        assertThat(article.getPoints()).isEqualTo(3);
        assertThat(article.isPublished()).isTrue();
    }

    @Test
    void savingATranslationAgainReplacesTheExistingOne() {
        ReadingPlanArticle article = article(5, true);
        ReadingPlanArticleText existing = english(article);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article));
        when(texts.findByArticleIdAndLanguageCode(5L, "en")).thenReturn(Optional.of(existing));
        ReadingPlanArticleTextEditDto dto = new ReadingPlanArticleTextEditDto();
        dto.setTitle("New title");

        service.saveTranslation(1L, 5L, "en", dto);

        assertThat(existing.getTitle()).isEqualTo("New title");
        assertThat(existing.getBody()).isNull();
        verify(texts).save(existing);
    }

    @Test
    void theDefaultLanguageAndBadCodesAreNotTranslations() {
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article(5, true)));
        ReadingPlanArticleTextEditDto dto = new ReadingPlanArticleTextEditDto();
        dto.setTitle("T");

        assertStatus(catchThrowable(() -> service.saveTranslation(1L, 5L, "hu", dto)), HttpStatus.BAD_REQUEST);
        assertStatus(catchThrowable(() -> service.saveTranslation(1L, 5L, "english", dto)), HttpStatus.BAD_REQUEST);
        assertStatus(catchThrowable(() -> service.saveTranslation(1L, 5L, "1x", dto)), HttpStatus.BAD_REQUEST);
        verify(texts, never()).save(any());
    }

    @Test
    void aTranslationBodyIsValidatedLikeTheArticlesOwn() {
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article(5, true)));
        ReadingPlanArticleTextEditDto dto = new ReadingPlanArticleTextEditDto();
        dto.setTitle("T");
        dto.setBody("not json");

        assertStatus(catchThrowable(() -> service.saveTranslation(1L, 5L, "en", dto)), HttpStatus.BAD_REQUEST);
    }

    @Test
    void aMissingTranslationIsNotFoundAndATranslationCanBeDeleted() {
        ReadingPlanArticle article = article(5, true);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article));
        when(texts.findByArticleIdAndLanguageCode(5L, "de")).thenReturn(Optional.empty());
        ReadingPlanArticleText en = english(article);
        when(texts.findByArticleIdAndLanguageCode(5L, "en")).thenReturn(Optional.of(en));

        assertStatus(catchThrowable(() -> service.getTranslation(1L, 5L, "de")), HttpStatus.NOT_FOUND);
        assertStatus(catchThrowable(() -> service.deleteTranslation(1L, 5L, "de")), HttpStatus.NOT_FOUND);
        assertThat(service.getTranslation(1L, 5L, "en").body()).contains("English text");

        service.deleteTranslation(1L, 5L, "en");
        verify(texts).delete(en);
    }

    @Test
    void deletingAnArticleDeletesItsTranslationsToo() {
        ReadingPlanArticle article = article(5, true);
        when(articles.findByIdAndPlanId(5L, 1L)).thenReturn(Optional.of(article));

        service.delete(1L, 5L);

        var order = inOrder(reads, texts, articles);
        order.verify(reads).deleteAllOfArticle(5L);
        order.verify(texts).deleteAllOfArticle(5L);
        order.verify(articles).delete(article);
    }

    @Test
    void languageCodesAreNormalised() {
        assertThat(ReadingPlanArticleService.normalizeLanguage("en_US")).isEqualTo("en");
        assertThat(ReadingPlanArticleService.normalizeLanguage(" DE ")).isEqualTo("de");
        assertThat(ReadingPlanArticleService.normalizeLanguage(null)).isEqualTo("hu");
        assertThat(ReadingPlanArticleService.normalizeLanguage("")).isEqualTo("hu");
    }
}
