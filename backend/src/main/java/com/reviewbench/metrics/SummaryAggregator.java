package com.reviewbench.metrics;

import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.Severity;
import com.reviewbench.evaluation.EvaluationOutcome;
import com.reviewbench.execution.CaseExecution;
import com.reviewbench.execution.ExecutionStatus;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * Builds a {@link ProviderSummary} from a provider's executions.
 *
 * <p>Scoring policy for failed executions (ERROR/TIMEOUT/UNAVAILABLE/MALFORMED): the provider delivered
 * nothing, so every ground-truth defect of that case counts as a false negative. Failures are never dropped,
 * and the failure rate is reported separately. Failed executions on clean cases are NOT counted as true negatives. SKIPPED executions (unsupported language) are excluded
 * from scoring entirely and counted separately.
 */
public class SummaryAggregator {

    private final MetricCalculator calculator;

    public SummaryAggregator(MetricCalculator calculator) {
        this.calculator = calculator;
    }

    /** {@code truthByCase} supplies ground truth so failed executions can be scored as misses. */
    public ProviderSummary summarize(String provider, boolean synthetic, List<CaseExecution> executions,
                                     Map<String, List<Finding>> truthByCase) {
        long tp = 0, fp = 0, fn = 0, clean = 0, cleanFlagged = 0;
        long duplicates = 0, providerFindings = 0;
        double totalWeight = 0, foundWeight = 0, criticalTotal = 0, criticalFound = 0;
        long latencySum = 0, latencyCount = 0, failed = 0, skipped = 0, scored = 0;
        double costSum = 0;
        long costCount = 0;
        double actAll = 0;
        long actAllN = 0;
        double actTp = 0;
        long actTpN = 0;

        for (CaseExecution e : executions) {
            if (e.status() == ExecutionStatus.SKIPPED) {
                skipped++;
                continue;
            }
            scored++;
            List<Finding> truth = truthByCase.getOrDefault(e.caseKey(), List.of());
            for (Finding t : truth) {
                totalWeight += weight(t.severity());
                if (t.severity() == Severity.CRITICAL) {
                    criticalTotal++;
                }
            }
            latencySum += e.latencyMs();
            latencyCount++;

            if (e.status().isFailure()) {
                failed++;
                fn += truth.size();
                continue;
            }
            // A negative opportunity only exists when the provider actually looked: a failed, timed-out or
            // not-analyzed run on a clean case is not a true negative.
            if (truth.isEmpty()) {
                clean++;
            }
            EvaluationOutcome o = e.outcome();
            tp += o.tp();
            fp += o.fp();
            fn += o.fn();
            duplicates += o.duplicates().size();
            providerFindings += o.totalProviderFindings();
            if (o.cleanCaseFlagged()) {
                cleanFlagged++;
            }
            for (EvaluationOutcome.Match m : o.matched()) {
                double s = ActionabilityScorer.forTruePositive(m.provided(), m.expected()).total();
                actAll += s;
                actAllN++;
                actTp += s;
                actTpN++;
                foundWeight += weight(m.expected().severity());
                if (m.expected().severity() == Severity.CRITICAL) {
                    criticalFound++;
                }
            }
            for (Finding falsePositive : o.falsePositives()) {
                actAll += ActionabilityScorer.forFalsePositive(falsePositive).total();
                actAllN++;
            }
            if (e.result() != null && e.result().costUsd() != null && !synthetic) {
                costSum += e.result().costUsd();
                costCount++;
            }
        }

        ConfusionCounts counts = new ConfusionCounts(tp, fp, fn, clean, cleanFlagged);
        OptionalDouble costPerReview = costCount == 0 ? OptionalDouble.empty() : OptionalDouble.of(costSum / costCount);
        OptionalDouble costPerTp = (costCount == 0 || tp == 0) ? OptionalDouble.empty() : OptionalDouble.of(costSum / tp);
        return new ProviderSummary(provider, synthetic, counts,
                calculator.calculatePrecision(counts),
                calculator.calculateRecall(counts),
                calculator.calculateF1Score(counts),
                calculator.calculateFalsePositiveRate(counts),
                StandardMetricCalculator.ratio(foundWeight, totalWeight),
                StandardMetricCalculator.ratio(criticalFound, criticalTotal),
                StandardMetricCalculator.ratio(duplicates, providerFindings),
                latencyCount == 0 ? OptionalDouble.empty() : OptionalDouble.of((double) latencySum / latencyCount),
                StandardMetricCalculator.ratio(failed, scored),
                costPerReview, costPerTp,
                actAllN == 0 ? OptionalDouble.empty() : OptionalDouble.of(actAll / actAllN),
                actTpN == 0 ? OptionalDouble.empty() : OptionalDouble.of(actTp / actTpN),
                executions.size(), failed, skipped);
    }

    private static double weight(Severity s) {
        return s == null ? Severity.MEDIUM.weight() : s.weight();
    }
}
