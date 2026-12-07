package com.reviewbench.benchmark;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@io.swagger.v3.oas.annotations.tags.Tag(name = "History and run comparison")
@RestController
@RequestMapping("/api/v1")
@Validated
public class HistoryController {

    private final HistoryService history;

    public HistoryController(HistoryService history) {
        this.history = history;
    }

    @GetMapping("/analytics/history")
    public HistoryService.History history(
            @RequestParam(required = false) @Pattern(regexp = "[A-Za-z0-9._-]{1,64}") String provider,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return history.history(provider, limit);
    }

    @GetMapping("/analytics/providers")
    public java.util.List<HistoryService.ProviderAggregate> providers() {
        return history.providerAggregates();
    }

    @GetMapping("/benchmarks/compare")
    public HistoryService.Diff compare(@RequestParam @Min(1) Long base, @RequestParam @Min(1) Long other) {
        return history.diff(base, other);
    }
}
