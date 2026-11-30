package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.readingplan.ReadingPlan;
import com.ktk.dukappservice.data.readingplan.ReadingPlanArticleService;
import com.ktk.dukappservice.data.readingplan.ReadingPlanService;
import com.ktk.dukappservice.data.users.User;
import com.ktk.dukappservice.data.users.UserService;
import com.ktk.dukappservice.dto.ReadingPlanArticleEditDto;
import com.ktk.dukappservice.dto.ReadingPlanArticleTextEditDto;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;

/**
 * The community reading challenge (e.g. the 150 psalms): the current plan with the caller's progress, marking items as
 * read, and the ranking. Only for users with the READING_PLAN permission (or READING_PLAN_MANAGE, who write the articles and must see the plan). Errors are plain-text bodies.
 */
@RestController
@RequestMapping("/api/reading-plan")
@PreAuthorize("hasAnyAuthority('READING_PLAN', 'READING_PLAN_MANAGE')")
public class ReadingPlanController {
    private final ReadingPlanService service;
    private final ReadingPlanArticleService articleService;
    private final UserService userService;

    public ReadingPlanController(ReadingPlanService service, ReadingPlanArticleService articleService, UserService userService) {
        this.service = service;
        this.articleService = articleService;
        this.userService = userService;
    }

    /**
     * The plan to show, with the caller's progress; 204 when there is none. {@code lang} (e.g. "en") picks the language of
     * the title and description, the default language when missing or without a translation. {@code books=all} comes from
     * apps that read any book of the Bible; without it only Psalms plans are offered (older apps show every plan as psalms).
     */
    @GetMapping("/current")
    public ResponseEntity<?> getCurrent(@RequestParam(value = "lang", required = false) String lang,
                                        @RequestParam(value = "books", required = false) String books,
                                        @AuthenticationPrincipal UserDetails userDetails) {
        Optional<ReadingPlan> plan = service.current("all".equals(books));
        if (plan.isEmpty()) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(service.describe(plan.get(), userService.getCurrentUser(userDetails), lang));
    }

    /** Marks an item read; answers the caller's items. */
    @PutMapping("/{planId}/items/{item}")
    public ResponseEntity<?> mark(@PathVariable Long planId, @PathVariable int item, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(Map.of("myItems", service.mark(planId, userService.getCurrentUser(userDetails), item)));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @DeleteMapping("/{planId}/items/{item}")
    public ResponseEntity<?> unmark(@PathVariable Long planId, @PathVariable int item, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(Map.of("myItems", service.unmark(planId, userService.getCurrentUser(userDetails), item)));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @GetMapping("/{planId}/leaderboard")
    public ResponseEntity<?> leaderboard(@PathVariable Long planId, @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "50") int size, @RequestParam(required = false) String group,
                                         @AuthenticationPrincipal UserDetails userDetails) {
        try {
            User user = userService.getCurrentUser(userDetails);
            // Members and guests are ranked apart; without ?group= the caller's own, the other one only for managers
            boolean manager = userDetails.getAuthorities().stream().anyMatch(a -> "READING_PLAN_MANAGE".equals(a.getAuthority()));
            return ResponseEntity.ok(service.leaderboard(planId, user, ReadingPlanService.Group.parse(group), manager, page, size));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    // ---------------------------------------------------------------- articles (extra points)

    /**
     * The published articles of a plan, newest first, without their text; {@code read} says which ones the caller has read.
     * {@code lang} picks the language of the titles where an article has been translated.
     */
    @GetMapping("/{planId}/articles")
    public ResponseEntity<?> getArticles(@PathVariable Long planId, @RequestParam(value = "lang", required = false) String lang,
                                         @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(articleService.list(planId, userService.getCurrentUser(userDetails), false, lang));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    /** One published article with its text (a Quill delta). */
    @GetMapping("/{planId}/articles/{articleId}")
    public ResponseEntity<?> getArticle(@PathVariable Long planId, @PathVariable Long articleId,
                                        @RequestParam(value = "lang", required = false) String lang, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(articleService.get(planId, articleId, userService.getCurrentUser(userDetails), false, lang));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    /** Ticks an article as read: its points are added to the caller's total. */
    @PutMapping("/{planId}/articles/{articleId}/read")
    public ResponseEntity<?> markArticleRead(@PathVariable Long planId, @PathVariable Long articleId, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(articleService.markRead(planId, articleId, userService.getCurrentUser(userDetails)));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @DeleteMapping("/{planId}/articles/{articleId}/read")
    public ResponseEntity<?> unmarkArticleRead(@PathVariable Long planId, @PathVariable Long articleId, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(articleService.unmarkRead(planId, articleId, userService.getCurrentUser(userDetails)));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    // Managing articles needs READING_PLAN_MANAGE (instead of the class-level READING_PLAN)

    /** All articles of a plan including drafts. */
    @GetMapping("/{planId}/admin/articles")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> getAllArticles(@PathVariable Long planId, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(articleService.list(planId, userService.getCurrentUser(userDetails), true, null));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @GetMapping("/{planId}/admin/articles/{articleId}")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> getAnyArticle(@PathVariable Long planId, @PathVariable Long articleId, @AuthenticationPrincipal UserDetails userDetails) {
        try {
            return ResponseEntity.ok(articleService.get(planId, articleId, userService.getCurrentUser(userDetails), true, null));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @PostMapping("/{planId}/admin/articles")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> createArticle(@PathVariable Long planId, @Valid @RequestBody ReadingPlanArticleEditDto dto) {
        try {
            return ResponseEntity.ok(articleService.create(planId, dto));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @PutMapping("/{planId}/admin/articles/{articleId}")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> updateArticle(@PathVariable Long planId, @PathVariable Long articleId, @Valid @RequestBody ReadingPlanArticleEditDto dto) {
        try {
            return ResponseEntity.ok(articleService.update(planId, articleId, dto));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    /** Deletes an article; the points readers got from it disappear from the ranking. */
    @DeleteMapping("/{planId}/admin/articles/{articleId}")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> deleteArticle(@PathVariable Long planId, @PathVariable Long articleId) {
        try {
            articleService.delete(planId, articleId);
            return ResponseEntity.ok("Deleted");
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    // Translations of an article (READING_PLAN_MANAGE)

    /** The translation into {@code lang}; 404 when there is none. */
    @GetMapping("/{planId}/admin/articles/{articleId}/translations/{lang}")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> getTranslation(@PathVariable Long planId, @PathVariable Long articleId, @PathVariable String lang) {
        try {
            return ResponseEntity.ok(articleService.getTranslation(planId, articleId, lang));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    /** Creates or replaces the translation into {@code lang}. */
    @PutMapping("/{planId}/admin/articles/{articleId}/translations/{lang}")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> saveTranslation(@PathVariable Long planId, @PathVariable Long articleId, @PathVariable String lang,
                                             @Valid @RequestBody ReadingPlanArticleTextEditDto dto) {
        try {
            return ResponseEntity.ok(articleService.saveTranslation(planId, articleId, lang, dto));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }

    @DeleteMapping("/{planId}/admin/articles/{articleId}/translations/{lang}")
    @PreAuthorize("hasAuthority('READING_PLAN_MANAGE')")
    public ResponseEntity<?> deleteTranslation(@PathVariable Long planId, @PathVariable Long articleId, @PathVariable String lang) {
        try {
            articleService.deleteTranslation(planId, articleId, lang);
            return ResponseEntity.ok("Deleted");
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        }
    }
}
