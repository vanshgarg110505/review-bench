package com.reviewbench.benchmark;

import com.reviewbench.benchmark.dto.Dtos.*;
import com.reviewbench.configuration.ReviewBenchProperties;
import com.reviewbench.execution.BenchmarkConfiguration;
import com.reviewbench.evaluation.MatcherConfig;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@io.swagger.v3.oas.annotations.tags.Tag(name = "Benchmarks, datasets and providers")
@RestController
@RequestMapping("/api/v1")
@Validated
public class ApiController {

    private final QueryService queries;
    private final RunService runService;
    private final ReviewBenchProperties props;

    public ApiController(QueryService queries, RunService runService, ReviewBenchProperties props) {
        this.queries = queries;
        this.runService = runService;
        this.props = props;
    }

    @GetMapping("/providers")
    public List<ProviderDto> providers() {
        return queries.providers();
    }

    @GetMapping("/datasets")
    public List<DatasetDto> datasets() {
        return queries.datasets();
    }

    @GetMapping("/datasets/{id}/cases")
    public PageDto<CaseSummaryDto> cases(@PathVariable Long id, @RequestParam(required = false) String language,
                                         @RequestParam(required = false) String category,
                                         @RequestParam(required = false) String severity,
                                         @RequestParam(required = false) Boolean clean, Pageable pageable) {
        return queries.cases(id, language, category, severity, clean, pageable);
    }

    @GetMapping("/datasets/{id}/cases/{caseKey}")
    public CaseDetailDto caseDetail(@PathVariable Long id, @PathVariable String caseKey) {
        return queries.caseDetail(id, caseKey);
    }

    @GetMapping("/benchmarks")
    public PageDto<RunDto> runs(Pageable pageable) {
        return queries.runs(pageable);
    }

    @PostMapping("/benchmarks/run")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RunCreated start(@Valid @RequestBody RunRequest req, Authentication auth) {
        var ex = props.execution();
        int timeout = req.timeoutSeconds() == null ? ex.defaultTimeoutSeconds() : req.timeoutSeconds();
        if (timeout > ex.maxTimeoutSeconds()) {
            throw new IllegalArgumentException("timeoutSeconds must be at most " + ex.maxTimeoutSeconds());
        }
        int parallelism = Math.min(req.parallelism() == null ? 4 : req.parallelism(), ex.maxParallelism());
        var config = new BenchmarkConfiguration(req.providers(), req.categories(), req.languages(), req.caseIds(),
                req.repeats() == null ? 1 : req.repeats(), parallelism, Duration.ofSeconds(timeout),
                MatcherConfig.defaults());
        Long id = runService.start(config, auth == null ? null : auth.getName());
        return new RunCreated(id, "PENDING");
    }

    @GetMapping("/benchmarks/{id}")
    public RunDto run(@PathVariable Long id) {
        return queries.run(id);
    }

    @GetMapping("/benchmarks/{id}/results")
    public List<MetricsDto> results(@PathVariable Long id, @RequestParam(required = false) String scope) {
        return queries.metrics(id, scope);
    }

    @GetMapping("/benchmarks/{id}/executions")
    public PageDto<ExecutionDto> executions(@PathVariable Long id, @RequestParam(required = false) String provider,
                                            @RequestParam(required = false) String status, Pageable pageable) {
        return queries.executions(id, provider, status, pageable);
    }

    @GetMapping("/benchmarks/{id}/variance")
    public List<VarianceDto> variance(@PathVariable Long id) {
        return queries.variance(id);
    }

    @GetMapping("/benchmarks/{id}/comparison")
    public ComparisonDto comparison(@PathVariable Long id) {
        return queries.comparison(id);
    }

    @GetMapping("/analytics/overview")
    public OverviewDto overview() {
        return queries.overview();
    }
}
