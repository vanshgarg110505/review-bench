package com.reviewbench.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.reviewbench.common.model.BugCategory;
import com.reviewbench.common.model.CodeChange;
import com.reviewbench.common.model.ReviewResult;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs the real sandboxed container. Skipped unless Docker and the reviewbench/semgrep:1 image are available. */
class SemgrepContainerTest {

    private static final String IMAGE = "reviewbench/semgrep:1";

    @TempDir
    Path tmp;

    @BeforeAll
    static void requireImage() throws Exception {
        boolean present;
        try {
            present = new ProcessRunner.Default()
                    .run(java.util.List.of("docker", "image", "inspect", IMAGE), Duration.ofSeconds(20)).exitCode() == 0;
        } catch (Exception e) {
            present = false;
        }
        Assumptions.assumeTrue(present, "Docker image " + IMAGE + " not available");
    }

    private LocalStaticAnalysisProvider provider() {
        var settings = new LocalStaticAnalysisProvider.Settings("docker", IMAGE,
                Path.of("..", "providers", "semgrep-rules").toAbsolutePath().normalize(),
                tmp, Duration.ofSeconds(120), "512m", "1");
        return new LocalStaticAnalysisProvider(settings, new ProcessRunner.Default());
    }

    private static final String VULNERABLE = """
            import java.sql.*;

            class UserDao {
                User find(Connection c, String name) throws SQLException {
                    Statement st = c.createStatement();
                    ResultSet rs = st.executeQuery("SELECT * FROM users WHERE name = '" + name + "'");
                    return map(rs);
                }
            }
            """;

    private static final String SAFE = """
            import java.sql.*;

            class UserDao {
                User find(Connection c, String name) throws SQLException {
                    PreparedStatement st = c.prepareStatement("SELECT * FROM users WHERE name = ?");
                    st.setString(1, name);
                    return map(st.executeQuery());
                }
            }
            """;

    @Test
    void flagsConcatenatedSqlInsideTheSandbox() {
        ReviewResult r = provider().review(new CodeChange("T1", "java", "src/UserDao.java", "", VULNERABLE, ""));
        assertThat(r.findings()).hasSize(1);
        var f = r.findings().get(0);
        assertThat(f.category()).isEqualTo(BugCategory.SQL_INJECTION);
        assertThat(f.lineStart()).isEqualTo(6);
        assertThat(f.filePath()).isEqualTo("src/UserDao.java");
    }

    @Test
    void parameterizedQueryIsClean() {
        ReviewResult r = provider().review(new CodeChange("T2", "java", "src/UserDao.java", "", SAFE, ""));
        assertThat(r.findings()).isEmpty();
    }
}
