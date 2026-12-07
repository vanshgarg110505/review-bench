package com.reviewbench.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.Finding;
import com.reviewbench.common.model.Severity;
import java.util.List;
import org.junit.jupiter.api.Test;

class FindingMatcherTest {

    private final FindingMatcher matcher = new FindingMatcher(MatcherConfig.defaults());

    private static Finding f(String path, int start, int end, BugCategory cat, Severity sev, String msg) {
        return new Finding(path, start, end, cat, sev, msg, null, null);
    }

    private static final Finding SQLI = f("src/UserDao.java", 20, 22, BugCategory.SQL_INJECTION, Severity.CRITICAL,
            "User input concatenated into SQL query allows injection");

    @Test
    void exactMatchIsTruePositive() {
        var out = matcher.match(List.of(SQLI), List.of(SQLI));
        assertThat(out.matches()).hasSize(1);
        assertThat(out.unmatchedProvider()).isEmpty();
        assertThat(out.unmatchedTruth()).isEmpty();
    }

    @Test
    void zeroProviderFindingsLeavesAllTruthUnmatched() {
        var out = matcher.match(List.of(), List.of(SQLI));
        assertThat(out.matches()).isEmpty();
        assertThat(out.unmatchedTruth()).containsExactly(0);
    }

    @Test
    void noGroundTruthMakesEveryProviderFindingUnmatched() {
        var out = matcher.match(List.of(SQLI), List.of());
        assertThat(out.unmatchedProvider()).containsExactly(0);
    }

    @Test
    void differentFileNeverMatches() {
        Finding other = f("src/Other.java", 20, 22, BugCategory.SQL_INJECTION, Severity.CRITICAL, SQLI.message());
        assertThat(matcher.match(List.of(other), List.of(SQLI)).matches()).isEmpty();
    }

    @Test
    void pathNormalizationIgnoresSlashStyleAndLeadingDotSlash() {
        Finding p = f(".\\src\\UserDao.java", 20, 22, BugCategory.SQL_INJECTION, Severity.CRITICAL, SQLI.message());
        assertThat(matcher.match(List.of(p), List.of(SQLI)).matches()).hasSize(1);
    }

    @Test
    void slightlyOffLineNumbersStillMatchButFarOnesDoNot() {
        Finding near = f("src/UserDao.java", 24, 24, BugCategory.SQL_INJECTION, Severity.CRITICAL, SQLI.message());
        Finding far = f("src/UserDao.java", 90, 90, BugCategory.SQL_INJECTION, Severity.CRITICAL, SQLI.message());
        assertThat(matcher.match(List.of(near), List.of(SQLI)).matches()).hasSize(1);
        assertThat(matcher.match(List.of(far), List.of(SQLI)).matches()).isEmpty();
    }

    @Test
    void wrongCategoryWithUnrelatedTextDoesNotMatch() {
        Finding p = f("src/UserDao.java", 21, 21, BugCategory.PERFORMANCE, Severity.LOW, "slow loop allocation");
        assertThat(matcher.match(List.of(p), List.of(SQLI)).matches()).isEmpty();
    }

    @Test
    void multipleFindingsForOneDefectMatchOnlyOnce() {
        Finding dup = f("src/UserDao.java", 21, 21, BugCategory.SQL_INJECTION, Severity.HIGH,
                "SQL injection through string concatenation");
        var out = matcher.match(List.of(dup, SQLI), List.of(SQLI));
        assertThat(out.matches()).hasSize(1);
        assertThat(out.matches().get(0).providerIndex()).isEqualTo(1);
        assertThat(out.unmatchedProvider()).containsExactly(0);
    }

    @Test
    void oneProviderFindingCannotMatchTwoDefects() {
        Finding t2 = f("src/UserDao.java", 23, 23, BugCategory.SQL_INJECTION, Severity.CRITICAL,
                "User input concatenated into SQL query allows injection");
        var out = matcher.match(List.of(SQLI), List.of(SQLI, t2));
        assertThat(out.matches()).hasSize(1);
        assertThat(out.unmatchedTruth()).hasSize(1);
    }

    @Test
    void matchingIsDeterministic() {
        List<Finding> provider = List.of(SQLI, SQLI);
        List<Finding> truth = List.of(SQLI, SQLI);
        assertThat(matcher.match(provider, truth)).isEqualTo(matcher.match(provider, truth));
    }

    @Test
    void weightsMustSumToOne() {
        assertThatThrownBy(() -> new MatcherConfig(0.5, 0.5, 0.5, 0.5, 5, 0.5))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
