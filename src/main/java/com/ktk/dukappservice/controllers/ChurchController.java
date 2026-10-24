package com.ktk.dukappservice.controllers;

import com.ktk.dukappservice.data.church.Church;
import com.ktk.dukappservice.data.church.ChurchService;
import com.ktk.dukappservice.dto.ChurchDto;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.stream.StreamSupport;

@RestController
@RequestMapping("/api/church")
public class ChurchController {

    private final ChurchService churchService;

    public ChurchController(ChurchService churchService) {
        this.churchService = churchService;
    }

    /** All churches, for the user list's filter and the church picker in the user details. */
    @GetMapping
    public ResponseEntity<?> getChurches() {
        return ResponseEntity.ok(StreamSupport.stream(churchService.findAll().spliterator(), false)
                .sorted(Comparator.comparing(Church::getChurchName, String.CASE_INSENSITIVE_ORDER))
                .map(c -> new ChurchDto(c.getId(), c.getChurchName(), c.getCountry()))
                .toList());
    }
}
