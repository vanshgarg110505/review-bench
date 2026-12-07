package com.reviewbench.benchmark;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@io.swagger.v3.oas.annotations.tags.Tag(name = "Human ratings (qualitative)")
@RestController
@RequestMapping("/api/v1")
@Validated
public class HumanRatingController {

    public record RatingRequest(
            @NotBlank @Size(max = 64) @Pattern(regexp = "^[\\p{L}\\p{N} ._'-]+$") String reviewer,
            @Min(0) @Max(3) int specificity,
            @Min(0) @Max(3) int location,
            @Min(0) @Max(3) int explanation,
            @Min(0) @Max(3) int remediation,
            @Size(max = 1000) @Pattern(regexp = "^[^\\p{Cntrl}]*$") String notes) {}

    private final HumanRatingService service;

    public HumanRatingController(HumanRatingService service) {
        this.service = service;
    }

    @GetMapping("/benchmarks/{runId}/rating-queue")
    public HumanRatingService.Page queue(@PathVariable Long runId,
                                         @RequestParam(required = false) @Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String provider,
                                         @RequestParam(required = false) Boolean unratedOnly,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.queue(runId, provider, unratedOnly, page, size);
    }

    @GetMapping("/benchmarks/{runId}/human-ratings")
    public HumanRatingService.RunSummary summary(@PathVariable Long runId) {
        return service.summary(runId);
    }

    @PutMapping("/findings/{findingId}/rating")
    public HumanRatingService.Rating rate(@PathVariable Long findingId, @Valid @RequestBody RatingRequest body,
                                          Authentication auth) {
        return service.rate(findingId, new HumanRatingService.Rating(body.reviewer(), body.specificity(), body.location(),
                body.explanation(), body.remediation(), body.notes()), auth == null ? null : auth.getName());
    }
}
