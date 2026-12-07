import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

class Tests {
    static final Map<String, String> UNBOUNDED = new HashMap<>();
    static final Map<String, String> EVICTED = new HashMap<>();
    private final Map<String, String> shared = new ConcurrentHashMap<>();
    private final Map<String, String> plain = new HashMap<>();
    private int hits;
    private volatile int volatileHits;

    // ---- resource-not-closed
    void leak() throws Exception {
        // ruleid: rb.java.resource-not-closed
        InputStream in = new FileInputStream("x");
        in.read();
    }

    void closedExplicitly() throws Exception {
        // ok: rb.java.resource-not-closed
        InputStream in = new FileInputStream("x");
        try { in.read(); } finally { in.close(); }
    }

    void tryWithResources(javax.sql.DataSource ds) throws Exception {
        // ok: rb.java.resource-not-closed
        try (Connection c = ds.getConnection(); PreparedStatement ps = c.prepareStatement("select 1")) {
            ps.execute();
        }
    }

    // ---- sql
    void sqlConcat(Statement st, String name) throws Exception {
        // ruleid: rb.java.sql-string-concat
        st.executeQuery("SELECT * FROM u WHERE n = '" + name + "'");
    }

    void sqlSafe(Connection c, String name) throws Exception {
        // ok: rb.java.sql-string-concat
        PreparedStatement ps = c.prepareStatement("SELECT * FROM u WHERE n = ?");
        ps.setString(1, name);
    }

    void sqlBuiltThenPrepared(Connection c, String status) throws Exception {
        // ruleid: rb.java.sql-built-from-parameter-then-executed
        String sql = "SELECT id FROM t WHERE s = '" + status + "'";
        c.prepareStatement(sql);
    }

    void sqlAllowListed(Connection c, String sortBy) throws Exception {
        String column = "id";
        // ok: rb.java.sql-built-from-parameter-then-executed
        String sql = "SELECT id FROM t ORDER BY " + column;
        c.prepareStatement(sql);
    }

    // ---- deserialization
    Object deser(byte[] data) throws Exception {
        // ruleid: rb.java.insecure-deserialization
        return new ObjectInputStream(new ByteArrayInputStream(data)).readObject();
    }

    Object deserFiltered(byte[] data) throws Exception {
        ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(data));
        in.setObjectInputFilter(null);
        // ok: rb.java.insecure-deserialization
        return in.readObject();
    }

    // ---- path
    byte[] readFile(Path baseDir, String name) throws IOException {
        // ruleid: rb.java.path-built-from-input
        return Files.readAllBytes(baseDir.resolve(name));
    }

    byte[] readFileChecked(Path baseDir, String name) throws IOException {
        if (name.contains("..")) {
            throw new IllegalArgumentException("bad");
        }
        // ok: rb.java.path-built-from-input
        return Files.readAllBytes(baseDir.resolve(name));
    }

    // ---- exception handling
    void swallow() {
        // ruleid: rb.java.empty-catch
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
        }
    }

    void handled() {
        // ok: rb.java.empty-catch
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void printOnly() {
        // ruleid: rb.java.catch-throwable-or-generic-ignored
        try {
            Thread.sleep(1);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    void rethrown() {
        // ok: rb.java.catch-throwable-or-generic-ignored
        try {
            Thread.sleep(1);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Object yamlLoad(String text) {
        // ruleid: rb.java.xml-or-yaml-unsafe-load
        return new Yaml().load(text);
    }

    Object yamlSafe(String text) {
        // ok: rb.java.xml-or-yaml-unsafe-load
        return new Yaml(new SafeConstructor(null)).load(text);
    }

    // ---- sensitive logging
    void logSecret(org.slf4j.Logger log, String password, String email) {
        // ruleid: rb.java.logging-sensitive-value
        log.info("login {}", password);
        // ok: rb.java.logging-sensitive-value
        log.info("login {}", mask(password));
        // ok: rb.java.logging-sensitive-value
        log.info("email {}", email);
    }

    String mask(String s) { return "***"; }

    // ---- memory leak
    void grows(String k) {
        // ruleid: rb.java.mutable-static-collection-grows
        UNBOUNDED.put(k, k);
    }

    void evicts(String k) {
        // ok: rb.java.mutable-static-collection-grows
        EVICTED.put(k, k);
    }

    void evict(String k) {
        EVICTED.remove(k);
    }

    // ---- performance
    void nPlusOne(List<Long> ids, Repo repo) {
        for (Long id : ids) {
            // ruleid: rb.java.query-inside-loop
            repo.findById(id);
        }
        // ok: rb.java.query-inside-loop
        repo.findById(1L);
    }

    // ---- race conditions
    String checkThenAct(String k) {
        // ruleid: rb.java.check-then-act-on-concurrent-map
        if (shared.get(k) == null) {
            shared.put(k, "v");
        }
        return shared.get(k);
    }

    String plainMapCheckThenAct(String k) {
        // ok: rb.java.check-then-act-on-concurrent-map
        if (plain.get(k) == null) {
            plain.put(k, "v");
        }
        return plain.get(k);
    }

    void counter() {
        // ruleid: rb.java.non-atomic-counter-on-shared-field
        hits++;
    }

    void counterVolatileOrSync() {
        synchronized (this) {
            // ok: rb.java.non-atomic-counter-on-shared-field
            hits++;
        }
    }

    // ---- null pointer
    int nullable(Map<String, String> m, String k) {
        // ruleid: rb.java.nullable-lookup-dereferenced
        return m.get(k).length();
    }

    int nullableChecked(Map<String, String> m, String k) {
        if (m.get(k) != null) {
            // ok: rb.java.nullable-lookup-dereferenced
            return m.get(k).length();
        }
        return 0;
    }

    String optionalGet(Optional<String> o) {
        Optional<String> value = o;
        // ruleid: rb.java.optional-get-without-check
        return value.get();
    }

    String optionalGuarded(Optional<String> o) {
        Optional<String> value = o;
        if (value.isEmpty()) {
            return "";
        }
        // ok: rb.java.optional-get-without-check
        return value.get();
    }

    interface Repo { Object findById(Long id); }
}
