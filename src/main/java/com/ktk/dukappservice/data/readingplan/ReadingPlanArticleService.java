package com.ktk.dukappservice.data.readingplan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.dto.ReadingPlanArticleDto;
import com.ktk.dukappservice.dto.ReadingPlanArticleEditDto;
import com.ktk.dukappservice.dto.ReadingPlanArticleTextEditDto;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Articles to read for extra points. People who manage the plan write them (drafts first, published when ready); readers
 * tick "I have read it" while the plan is open and get the article's points in the ranking.
 */
@Service
public class ReadingPlanArticleService {
    /** A delta with long text and a few formatting runs is far smaller; this only stops absurd uploads. */
    static final int MAX_BODY_LENGTH = 300_000;
    /** The language of the article itself; translations are the other ones. */
    public static final String DEFAULT_LANGUAGE = "hu";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ReadingPlanService plans;
    private final ReadingPlanArticleRepository articles;
    private final ReadingPlanArticleReadRepository reads;
    private final ReadingPlanArticleTextRepository texts;

    public ReadingPlanArticleService(ReadingPlanService plans, ReadingPlanArticleRepository articles, ReadingPlanArticleReadRepository reads,
                                     ReadingPlanArticleTextRepository texts) {
        this.plans = plans;
        this.articles = articles;
        this.reads = reads;
        this.texts = texts;
    }

    /**
     * The articles of the plan, newest first, without their text, titled in {@code language} where a translation exists
     * (a code such as "en" or "en_US"; null or blank = the default language). {@code manage}: drafts too.
     */
    public List<ReadingPlanArticleDto> list(Long planId, User user, boolean manage, String language) {
        plans.get(planId);
        Set<Long> read = new HashSet<>(reads.findReadArticleIds(planId, user.getId()));
        List<ReadingPlanArticle> found = manage ? articles.findByPlanIdOrderByIdDesc(planId) : articles.findByPlanIdAndPublishedTrueOrderByIdDesc(planId);
        String code = normalizeLanguage(language);
        Map<Long, ReadingPlanArticleText> translated = new HashMap<>();
        if (!code.equals(DEFAULT_LANGUAGE)) {
            texts.findByArticlePlanIdAndLanguageCode(planId, code).forEach(t -> translated.put(t.getArticle().getId(), t));
        }
        return found.stream().map(a -> toDto(a, translated.get(a.getId()), read.contains(a.getId()), false, null)).toList();
    }

    /** One article with its text in {@code language} (else the default). Drafts are only for people who manage the plan. */
    public ReadingPlanArticleDto get(Long planId, Long articleId, User user, boolean manage, String language) {
        ReadingPlanArticle article = find(planId, articleId, manage);
        String code = normalizeLanguage(language);
        ReadingPlanArticleText text = code.equals(DEFAULT_LANGUAGE) ? null : texts.findByArticleIdAndLanguageCode(articleId, code).orElse(null);
        return toDto(article, text, reads.existsByArticleIdAndUserId(articleId, user.getId()), true, manage ? languagesOf(articleId) : null);
    }

    /** "en", "EN", "en_US" and "en-GB" are English; blank is the default language. */
    static String normalizeLanguage(String language) {
        String code = language == null ? "" : language.strip().toLowerCase();
        if (code.length() > 2 && (code.charAt(2) == '-' || code.charAt(2) == '_')) {
            code = code.substring(0, 2);
        }
        return code.isEmpty() ? DEFAULT_LANGUAGE : code;
    }

    /** The default language plus the languages the article has been translated into. */
    private List<String> languagesOf(Long articleId) {
        List<String> languages = new ArrayList<>();
        languages.add(DEFAULT_LANGUAGE);
        texts.findByArticleIdOrderByLanguageCode(articleId).forEach(t -> languages.add(t.getLanguageCode()));
        return languages;
    }

    /** Ticks an article as read (nothing changes when it already is). Only while the plan is open. */
    @Transactional
    public ReadingPlanArticleDto markRead(Long planId, Long articleId, User user) {
        ReadingPlanArticle article = requireReadable(planId, articleId);
        if (!reads.existsByArticleIdAndUserId(articleId, user.getId())) {
            ReadingPlanArticleRead read = new ReadingPlanArticleRead();
            read.setArticle(article);
            read.setUser(user);
            read.setReadDateTime(LocalDateTime.now());
            reads.save(read);
        }
        return toDto(article, null, true, false, null);
    }

    @Transactional
    public ReadingPlanArticleDto unmarkRead(Long planId, Long articleId, User user) {
        ReadingPlanArticle article = requireReadable(planId, articleId);
        reads.deleteByArticleIdAndUserId(articleId, user.getId());
        return toDto(article, null, false, false, null);
    }

    private ReadingPlanArticle requireReadable(Long planId, Long articleId) {
        ReadingPlan plan = plans.get(planId);
        ReadingPlanArticle article = find(planId, articleId, false);
        if (!plans.isOpen(plan)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The reading plan is not open: it runs from " + plan.getStartDate() + " to " + plan.getEndDate() + ".");
        }
        return article;
    }

    @Transactional
    public ReadingPlanArticleDto create(Long planId, ReadingPlanArticleEditDto dto) {
        ReadingPlan plan = plans.get(planId);
        ReadingPlanArticle article = new ReadingPlanArticle();
        article.setPlan(plan);
        article.setCreatedDateTime(LocalDateTime.now());
        apply(article, dto);
        return toDto(articles.save(article), null, false, true, null);
    }

    @Transactional
    public ReadingPlanArticleDto update(Long planId, Long articleId, ReadingPlanArticleEditDto dto) {
        ReadingPlanArticle article = find(planId, articleId, true);
        apply(article, dto);
        return toDto(articles.save(article), null, false, true, languagesOf(articleId));
    }

    /** Deletes an article and the reads of it (their points disappear from the ranking). */
    @Transactional
    public void delete(Long planId, Long articleId) {
        ReadingPlanArticle article = find(planId, articleId, true);
        reads.deleteAllOfArticle(articleId);
        texts.deleteAllOfArticle(articleId);
        articles.delete(article);
    }

    private ReadingPlanArticle find(Long planId, Long articleId, boolean manage) {
        ReadingPlanArticle article = articles.findByIdAndPlanId(articleId, planId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No article with id: " + articleId));
        if (!manage && !article.isPublished()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No article with id: " + articleId);
        }
        return article;
    }

    private void apply(ReadingPlanArticle article, ReadingPlanArticleEditDto dto) {
        String body = dto.getBody() == null || dto.getBody().isBlank() ? null : dto.getBody();
        validateBody(body);
        if (dto.isPublished() && !hasText(body)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An article needs text before it can be published.");
        }
        article.setTitle(dto.getTitle().strip());
        article.setBody(body);
        article.setPoints(dto.getPoints());
        article.setPublished(dto.isPublished());
    }

    /** The body must be a Quill delta: a JSON list of operations that each have an "insert". Size limited. */
    static void validateBody(String body) {
        if (body == null) {
            return;
        }
        if (body.length() > MAX_BODY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The article is too long.");
        }
        try {
            JsonNode root = MAPPER.readTree(body);
            if (!root.isArray()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The article text is not valid.");
            }
            for (JsonNode op : root) {
                if (!op.isObject() || !op.has("insert")) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The article text is not valid.");
                }
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The article text is not valid.");
        }
    }

    /** Whether the delta contains any text besides whitespace (images and embeds do not count). */
    static boolean hasText(String body) {
        if (body == null) {
            return false;
        }
        try {
            for (JsonNode op : MAPPER.readTree(body)) {
                JsonNode insert = op.get("insert");
                if (insert != null && insert.isTextual() && !insert.asText().isBlank()) {
                    return true;
                }
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return false;
        }
        return false;
    }

    // ---------------------------------------------------------------- translations

    /** The translation of an article into {@code language}, as an article with that language's title and text. */
    public ReadingPlanArticleDto getTranslation(Long planId, Long articleId, String language) {
        ReadingPlanArticle article = find(planId, articleId, true);
        String code = requireTranslationLanguage(language);
        ReadingPlanArticleText text = texts.findByArticleIdAndLanguageCode(articleId, code)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no " + code + " translation of this article."));
        return toDto(article, text, false, true, languagesOf(articleId));
    }

    /** Creates or replaces the translation into {@code language}. The article's points and publishing stay as they are. */
    @Transactional
    public ReadingPlanArticleDto saveTranslation(Long planId, Long articleId, String language, ReadingPlanArticleTextEditDto dto) {
        ReadingPlanArticle article = find(planId, articleId, true);
        String code = requireTranslationLanguage(language);
        String body = dto.getBody() == null || dto.getBody().isBlank() ? null : dto.getBody();
        validateBody(body);
        ReadingPlanArticleText text = texts.findByArticleIdAndLanguageCode(articleId, code).orElseGet(ReadingPlanArticleText::new);
        text.setArticle(article);
        text.setLanguageCode(code);
        text.setTitle(dto.getTitle().strip());
        text.setBody(body);
        texts.save(text);
        return toDto(article, text, false, true, languagesOf(articleId));
    }

    @Transactional
    public void deleteTranslation(Long planId, Long articleId, String language) {
        find(planId, articleId, true);
        ReadingPlanArticleText text = texts.findByArticleIdAndLanguageCode(articleId, requireTranslationLanguage(language))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no such translation."));
        texts.delete(text);
    }

    /** A translation language: two or three letters, and not the language of the article itself. */
    private static String requireTranslationLanguage(String language) {
        String code = normalizeLanguage(language);
        if (!code.matches("[a-z]{2,3}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid language: " + language);
        }
        if (code.equals(DEFAULT_LANGUAGE)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The " + DEFAULT_LANGUAGE + " text is the article itself, edit that instead.");
        }
        return code;
    }

    /** {@code text} (a translation) replaces the title and body when given; the DTO then says which language it is. */
    private static ReadingPlanArticleDto toDto(ReadingPlanArticle a, ReadingPlanArticleText text, boolean read, boolean withBody, List<String> languages) {
        String title = text != null ? text.getTitle() : a.getTitle();
        String body = text != null ? text.getBody() : a.getBody();
        return new ReadingPlanArticleDto(a.getId(), title, a.getPoints(), read, a.isPublished(), a.getCreatedDateTime(),
                withBody ? body : null, text != null ? text.getLanguageCode() : DEFAULT_LANGUAGE, languages);
    }
}
