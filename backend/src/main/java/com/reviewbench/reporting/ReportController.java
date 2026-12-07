package com.reviewbench.reporting;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The report id is the benchmark run id (one report per completed run). */
@io.swagger.v3.oas.annotations.tags.Tag(name = "Reports")
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/{runId}")
    public ResponseEntity<String> json(@PathVariable Long runId, @RequestParam(defaultValue = "false") boolean download) {
        var stored = service.get(runId);
        return file(stored, MediaType.APPLICATION_JSON, "reviewbench-run-" + runId + ".json", download, stored.json());
    }

    @GetMapping(value = "/{runId}/findings.csv", produces = "text/csv")
    public ResponseEntity<String> findingsCsv(@PathVariable Long runId) {
        var stored = service.get(runId);
        return file(stored, MediaType.parseMediaType("text/csv"), "reviewbench-run-" + runId + "-findings.csv", true,
                service.findingsCsv(stored.report()));
    }

    @GetMapping(value = "/{runId}/metrics.csv", produces = "text/csv")
    public ResponseEntity<String> metricsCsv(@PathVariable Long runId) {
        var stored = service.get(runId);
        return file(stored, MediaType.parseMediaType("text/csv"), "reviewbench-run-" + runId + "-metrics.csv", true,
                service.metricsCsv(stored.report()));
    }

    private static ResponseEntity<String> file(ReportService.StoredReport stored, MediaType type, String name,
                                               boolean attachment, String body) {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(type);
        h.set("X-Report-Checksum", stored.checksum());
        if (attachment) {
            h.setContentDisposition(ContentDisposition.attachment().filename(name).build());
        }
        return ResponseEntity.ok().headers(h).body(body);
    }
}
