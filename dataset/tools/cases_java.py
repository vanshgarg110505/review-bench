from casekit import case, clean_case, finding

BUGGY = []
CLEAN = []

# ---------------------------------------------------------------- null pointer
BUGGY.append(case(
    "java", "NULL_POINTER", "MEDIUM",
    "src/main/java/com/acme/accounts/ProfileService.java",
    "Simplify display name resolution in profile service",
    original=r"""
package com.acme.accounts;

import java.util.Optional;

public class ProfileService {
    private final ProfileRepository repository;

    public ProfileService(ProfileRepository repository) {
        this.repository = repository;
    }

    public String displayName(long userId) {
        Optional<Profile> profile = repository.findById(userId);
        if (profile.isEmpty()) {
            return "Guest";
        }
        Profile p = profile.get();
        String nick = p.getNickname();
        if (nick != null && !nick.isBlank()) {
            return nick.trim();
        }
        return p.getFirstName() + " " + p.getLastName();
    }
}
""",
    modified=r"""
package com.acme.accounts;

import java.util.Optional;

public class ProfileService {
    private final ProfileRepository repository;

    public ProfileService(ProfileRepository repository) {
        this.repository = repository;
    }

    public String displayName(long userId) {
        Optional<Profile> profile = repository.findById(userId);
        if (profile.isEmpty()) {
            return "Guest";
        }
        Profile p = profile.get();
        String nick = p.getNickname().trim();
        if (!nick.isEmpty()) {
            return nick;
        }
        return p.getFirstName() + " " + p.getLastName();
    }
}
""",
    findings=[finding(
        "p.getNickname().trim()",
        "getNickname() may return null for users without a nickname, so trim() throws NullPointerException",
        "The null check on the nickname was removed while the field is still nullable",
        "Keep the null check: if (nick != null && !nick.isBlank()) return nick.trim();")],
    explanation="The refactor drops the null guard on the optional nickname. Users with no nickname now trigger a NullPointerException instead of falling back to their full name.",
    remediation="Restore the null check before dereferencing the nickname, or normalise it with Objects.requireNonNullElse.",
))

# --------------------------------------------------------------- SQL injection
BUGGY.append(case(
    "java", "SQL_INJECTION", "CRITICAL",
    "src/main/java/com/acme/orders/OrderSearchDao.java",
    "Add status filter to order search",
    original=r"""
package com.acme.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

public class OrderSearchDao {
    private final DataSource dataSource;

    public OrderSearchDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<String> findOrderNumbers(String customerEmail) throws SQLException {
        String sql = "SELECT order_number FROM orders WHERE customer_email = ? ORDER BY created_at DESC";
        List<String> result = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, customerEmail);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
            }
        }
        return result;
    }
}
""",
    modified=r"""
package com.acme.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

public class OrderSearchDao {
    private final DataSource dataSource;

    public OrderSearchDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<String> findOrderNumbers(String customerEmail, String status) throws SQLException {
        String sql = "SELECT order_number FROM orders WHERE customer_email = ? "
                + "AND status = '" + status + "' ORDER BY created_at DESC";
        List<String> result = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, customerEmail);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
            }
        }
        return result;
    }
}
""",
    findings=[finding(
        "+ \"AND status = '\" + status + \"' ORDER BY created_at DESC\";",
        "The status parameter is concatenated into the SQL string, allowing SQL injection",
        "User-controlled input is appended to the query text instead of being bound as a parameter",
        "Add a second placeholder (status = ?) and bind it with ps.setString(2, status)")],
    explanation="The new status filter is built by string concatenation although the statement is a PreparedStatement. The email is bound safely but status is not, so a crafted value can alter the query.",
    remediation="Use a bound parameter for status, or validate it against an allow-list of enum values.",
))

# ------------------------------------------------------- broken authorization
BUGGY.append(case(
    "java", "BROKEN_AUTHORIZATION", "HIGH",
    "src/main/java/com/acme/docs/web/DocumentController.java",
    "Add endpoint to rename a document",
    original=r"""
package com.acme.docs.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {
    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocumentDto> get(@PathVariable long id, Authentication auth) {
        Document doc = documents.find(id);
        if (doc == null) {
            return ResponseEntity.notFound().build();
        }
        if (!doc.getOwner().equals(auth.getName())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(DocumentDto.from(doc));
    }
}
""",
    modified=r"""
package com.acme.docs.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {
    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    @GetMapping("/{id}")
    public ResponseEntity<DocumentDto> get(@PathVariable long id, Authentication auth) {
        Document doc = documents.find(id);
        if (doc == null) {
            return ResponseEntity.notFound().build();
        }
        if (!doc.getOwner().equals(auth.getName())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        return ResponseEntity.ok(DocumentDto.from(doc));
    }

    @PutMapping("/{id}/title")
    public ResponseEntity<DocumentDto> rename(@PathVariable long id, @RequestBody RenameRequest req) {
        Document doc = documents.find(id);
        if (doc == null) {
            return ResponseEntity.notFound().build();
        }
        doc.setTitle(req.title());
        documents.save(doc);
        return ResponseEntity.ok(DocumentDto.from(doc));
    }
}
""",
    findings=[finding(
        "doc.setTitle(req.title());",
        "The rename endpoint modifies a document without verifying that the caller owns it (missing authorization check)",
        "The ownership check performed by the GET endpoint was not applied to the new mutating endpoint",
        "Compare doc.getOwner() with the authenticated principal and return 403 when they differ")],
    explanation="Any authenticated user can rename any document by id, because the owner comparison done in get() is absent from rename().",
    remediation="Inject Authentication, enforce ownership before mutation, or centralise the check in the service layer.",
))

# --------------------------------------------------- insecure input validation
BUGGY.append(case(
    "java", "INSECURE_INPUT_VALIDATION", "HIGH",
    "src/main/java/com/acme/files/AttachmentService.java",
    "Store attachments in per-tenant folders",
    original=r"""
package com.acme.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class AttachmentService {
    private final Path baseDir;

    public AttachmentService(Path baseDir) {
        this.baseDir = baseDir.toAbsolutePath().normalize();
    }

    public byte[] read(String fileName) throws IOException {
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            throw new IllegalArgumentException("Invalid file name");
        }
        return Files.readAllBytes(baseDir.resolve(fileName));
    }
}
""",
    modified=r"""
package com.acme.files;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class AttachmentService {
    private final Path baseDir;

    public AttachmentService(Path baseDir) {
        this.baseDir = baseDir.toAbsolutePath().normalize();
    }

    public byte[] read(String tenant, String fileName) throws IOException {
        if (fileName.contains("..") || fileName.contains("/") || fileName.contains("\\")) {
            throw new IllegalArgumentException("Invalid file name");
        }
        return Files.readAllBytes(baseDir.resolve(tenant).resolve(fileName));
    }
}
""",
    findings=[finding(
        "baseDir.resolve(tenant).resolve(fileName)",
        "The tenant argument is not validated, so values such as ../ allow path traversal outside the base directory",
        "Validation was kept for fileName only; the new tenant path segment is used unchecked",
        "Validate tenant like fileName, or resolve and verify the normalised path startsWith(baseDir)")],
    explanation="The new tenant parameter is concatenated into the filesystem path without the checks applied to fileName, enabling reads of arbitrary files.",
    remediation="Normalise the resolved path and assert it remains under baseDir; restrict tenant to an allow-list or strict pattern.",
))

# --------------------------------------------------------------- resource leak
BUGGY.append(case(
    "java", "RESOURCE_LEAK", "MEDIUM",
    "src/main/java/com/acme/reports/CsvExporter.java",
    "Inline writer handling in CSV exporter",
    original=r"""
package com.acme.reports;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class CsvExporter {
    public void export(List<Row> rows, Path target) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(target)) {
            writer.write("id,name,total");
            writer.newLine();
            for (Row r : rows) {
                writer.write(r.id() + "," + r.name() + "," + r.total());
                writer.newLine();
            }
        }
    }

    public record Row(long id, String name, double total) {}
}
""",
    modified=r"""
package com.acme.reports;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class CsvExporter {
    public void export(List<Row> rows, Path target) throws IOException {
        BufferedWriter writer = Files.newBufferedWriter(target);
        writer.write("id,name,total");
        writer.newLine();
        for (Row r : rows) {
            writer.write(r.id() + "," + r.name() + "," + r.total());
            writer.newLine();
        }
        writer.close();
    }

    public record Row(long id, String name, double total) {}
}
""",
    findings=[finding(
        "BufferedWriter writer = Files.newBufferedWriter(target);",
        "The writer is closed only on the success path; an IOException while writing leaks the file handle",
        "try-with-resources was replaced by a manual close() that is skipped when an exception is thrown",
        "Restore try-with-resources or close the writer in a finally block")],
    explanation="close() is called at the end of the method but not in a finally block, so any exception during write leaves the file descriptor open.",
    remediation="Use try-with-resources for the BufferedWriter.",
))

# -------------------------------------------------------------- race condition
BUGGY.append(case(
    "java", "RACE_CONDITION", "HIGH",
    "src/main/java/com/acme/tickets/SeatReservationService.java",
    "Use concurrent map for seat inventory",
    original=r"""
package com.acme.tickets;

import java.util.HashMap;
import java.util.Map;

public class SeatReservationService {
    private final Map<String, Integer> remaining = new HashMap<>();

    public synchronized void open(String eventId, int seats) {
        remaining.put(eventId, seats);
    }

    public synchronized boolean reserve(String eventId, int seats) {
        int available = remaining.getOrDefault(eventId, 0);
        if (available < seats) {
            return false;
        }
        remaining.put(eventId, available - seats);
        return true;
    }
}
""",
    modified=r"""
package com.acme.tickets;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SeatReservationService {
    private final Map<String, Integer> remaining = new ConcurrentHashMap<>();

    public void open(String eventId, int seats) {
        remaining.put(eventId, seats);
    }

    public boolean reserve(String eventId, int seats) {
        int available = remaining.getOrDefault(eventId, 0);
        if (available < seats) {
            return false;
        }
        remaining.put(eventId, available - seats);
        return true;
    }
}
""",
    findings=[finding(
        "int available = remaining.getOrDefault(eventId, 0);",
        "Check-then-act on the map is not atomic; concurrent reservations can both pass the availability check and oversell seats",
        "synchronized was removed on the assumption that ConcurrentHashMap makes the read-modify-write sequence thread-safe",
        "Use remaining.compute/merge for an atomic update, or keep the method synchronized")],
    explanation="ConcurrentHashMap only makes individual operations atomic. The getOrDefault/put sequence in reserve() is a lost-update race.",
    remediation="Perform the decrement inside Map.compute or guard the method with a lock.",
))

# ------------------------------------------------------------ exception handling
BUGGY.append(case(
    "java", "EXCEPTION_HANDLING", "HIGH",
    "src/main/java/com/acme/payments/PaymentService.java",
    "Return boolean from charge instead of throwing",
    original=r"""
package com.acme.payments;

import java.math.BigDecimal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private final PaymentGateway gateway;
    private final OrderRepository orders;

    public PaymentService(PaymentGateway gateway, OrderRepository orders) {
        this.gateway = gateway;
        this.orders = orders;
    }

    public void charge(String orderId, BigDecimal amount) {
        try {
            gateway.charge(orderId, amount);
        } catch (GatewayException e) {
            log.error("Gateway rejected charge for order {}", orderId, e);
            throw new PaymentFailedException(orderId, e);
        }
        orders.markPaid(orderId);
    }
}
""",
    modified=r"""
package com.acme.payments;

import java.math.BigDecimal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private final PaymentGateway gateway;
    private final OrderRepository orders;

    public PaymentService(PaymentGateway gateway, OrderRepository orders) {
        this.gateway = gateway;
        this.orders = orders;
    }

    public boolean charge(String orderId, BigDecimal amount) {
        try {
            gateway.charge(orderId, amount);
            orders.markPaid(orderId);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
""",
    findings=[finding(
        "} catch (Exception e) {",
        "Catching Exception and returning false swallows the error without logging; a failure in markPaid after a successful charge is indistinguishable from a declined card",
        "Overly broad catch hides the failure cause and loses the logging and typed exception of the previous version",
        "Catch GatewayException specifically, log it, and let persistence errors propagate or be compensated")],
    explanation="All failures, including database errors after the customer was charged, are reduced to 'false' with no log entry, making reconciliation impossible.",
    remediation="Narrow the catch, log with the cause, and handle post-charge persistence failures separately.",
))

# ----------------------------------------------------------------- performance
BUGGY.append(case(
    "java", "PERFORMANCE", "MEDIUM",
    "src/main/java/com/acme/catalog/ProductQueryService.java",
    "Build product DTOs one at a time",
    original=r"""
package com.acme.catalog;

import java.util.List;

public class ProductQueryService {
    private final ProductRepository repository;

    public ProductQueryService(ProductRepository repository) {
        this.repository = repository;
    }

    public List<ProductDto> loadProducts(List<Long> ids) {
        return repository.findAllById(ids).stream()
                .map(ProductDto::from)
                .toList();
    }

    public int countActive(List<Long> ids) {
        return (int) repository.findAllById(ids).stream().filter(Product::isActive).count();
    }
}
""",
    modified=r"""
package com.acme.catalog;

import java.util.ArrayList;
import java.util.List;

public class ProductQueryService {
    private final ProductRepository repository;

    public ProductQueryService(ProductRepository repository) {
        this.repository = repository;
    }

    public List<ProductDto> loadProducts(List<Long> ids) {
        List<ProductDto> result = new ArrayList<>();
        for (Long id : ids) {
            Product p = repository.findById(id).orElseThrow();
            result.add(ProductDto.from(p));
        }
        return result;
    }

    public int countActive(List<Long> ids) {
        return (int) repository.findAllById(ids).stream().filter(Product::isActive).count();
    }
}
""",
    findings=[finding(
        "Product p = repository.findById(id).orElseThrow();",
        "Database query executed once per id inside a loop (N+1 queries) instead of a single batched findAllById",
        "The batch lookup was replaced with per-item repository calls",
        "Use repository.findAllById(ids) and map the result")],
    explanation="Loading products one by one issues N round trips; for large id lists this dominates latency. The batch API was already used elsewhere in the class.",
    remediation="Fetch all products with one findAllById call.",
))

# ----------------------------------------------------------------- memory leak
BUGGY.append(case(
    "java", "MEMORY_LEAK", "HIGH",
    "src/main/java/com/acme/gateway/ResponseCache.java",
    "Simplify response cache implementation",
    original=r"""
package com.acme.gateway;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

public class ResponseCache {
    private static final int MAX_ENTRIES = 500;

    private final Map<String, byte[]> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                    return size() > MAX_ENTRIES;
                }
            });

    public byte[] get(String url, Function<String, byte[]> loader) {
        byte[] hit = cache.get(url);
        if (hit != null) {
            return hit;
        }
        byte[] fresh = loader.apply(url);
        cache.put(url, fresh);
        return fresh;
    }
}
""",
    modified=r"""
package com.acme.gateway;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

public class ResponseCache {
    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();

    public byte[] get(String url, Function<String, byte[]> loader) {
        byte[] hit = cache.get(url);
        if (hit != null) {
            return hit;
        }
        byte[] fresh = loader.apply(url);
        cache.put(url, fresh);
        return fresh;
    }
}
""",
    findings=[finding(
        "private final Map<String, byte[]> cache = new ConcurrentHashMap<>();",
        "The cache has no size bound or eviction, and keys are full URLs including query strings, so memory grows without limit",
        "The LRU eviction (removeEldestEntry) was dropped when switching to ConcurrentHashMap",
        "Use a bounded cache (e.g. Caffeine with maximumSize and expireAfterWrite)")],
    explanation="Every distinct URL adds a payload that is never evicted. Under traffic with unique query strings the heap grows until OutOfMemoryError.",
    remediation="Restore a size limit and/or time-based expiry.",
))

# -------------------------------------------------------------- business logic
BUGGY.append(case(
    "java", "BUSINESS_LOGIC", "HIGH",
    "src/main/java/com/acme/pricing/PriceCalculator.java",
    "Apply coupon before bulk discount",
    original=r"""
package com.acme.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class PriceCalculator {
    private static final BigDecimal BULK_FACTOR = new BigDecimal("0.90");

    public BigDecimal finalPrice(BigDecimal subtotal, int quantity, BigDecimal couponAmount) {
        BigDecimal price = subtotal;
        if (quantity >= 10) {
            price = price.multiply(BULK_FACTOR);
        }
        price = price.subtract(couponAmount).max(BigDecimal.ZERO);
        return price.setScale(2, RoundingMode.HALF_UP);
    }
}
""",
    modified=r"""
package com.acme.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class PriceCalculator {
    private static final BigDecimal BULK_FACTOR = new BigDecimal("0.90");

    public BigDecimal finalPrice(BigDecimal subtotal, int quantity, BigDecimal couponAmount) {
        BigDecimal price = subtotal.subtract(couponAmount);
        if (quantity >= 10) {
            price = price.multiply(BULK_FACTOR);
        }
        return price.setScale(2, RoundingMode.HALF_UP);
    }
}
""",
    findings=[finding(
        "BigDecimal price = subtotal.subtract(couponAmount);",
        "When the coupon exceeds the subtotal the price becomes negative; the lower bound at zero was removed",
        "Reordering the discounts also dropped the max(ZERO) clamp, allowing negative totals (credits to the customer)",
        "Clamp the result with .max(BigDecimal.ZERO) after applying all discounts")],
    explanation="A large coupon on a small order yields a negative price which downstream code treats as a refund.",
    remediation="Re-add the zero floor after the final subtraction.",
))

# ------------------------------------------------------------------ edge case
BUGGY.append(case(
    "java", "EDGE_CASE", "MEDIUM",
    "src/main/java/com/acme/metrics/LatencyStats.java",
    "Compute average latency with streams",
    original=r"""
package com.acme.metrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LatencyStats {
    public long average(List<Long> samples) {
        if (samples.isEmpty()) {
            return 0L;
        }
        long sum = 0;
        for (long s : samples) {
            sum += s;
        }
        return sum / samples.size();
    }

    public long percentile(List<Long> samples, int p) {
        if (samples.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = new ArrayList<>(samples);
        Collections.sort(sorted);
        int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, index));
    }
}
""",
    modified=r"""
package com.acme.metrics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LatencyStats {
    public long average(List<Long> samples) {
        return samples.stream().mapToLong(Long::longValue).sum() / samples.size();
    }

    public long percentile(List<Long> samples, int p) {
        if (samples.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = new ArrayList<>(samples);
        Collections.sort(sorted);
        int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, index));
    }
}
""",
    findings=[finding(
        "return samples.stream().mapToLong(Long::longValue).sum() / samples.size();",
        "Empty input causes an ArithmeticException (division by zero); the empty-list guard was removed",
        "The stream rewrite dropped the early return for an empty sample list",
        "Return 0 (or an OptionalLong) when samples is empty before dividing")],
    explanation="average() is called on windows that can be empty (e.g. right after startup). Integer division by zero throws instead of returning a neutral value, unlike percentile() which still guards.",
    remediation="Reinstate the isEmpty() guard or use LongStream.average().orElse(0).",
))

# ----------------------------------------------------------- sensitive logging
BUGGY.append(case(
    "java", "SENSITIVE_LOGGING", "HIGH",
    "src/main/java/com/acme/auth/LoginService.java",
    "Add request logging to login flow",
    original=r"""
package com.acme.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LoginService {
    private static final Logger log = LoggerFactory.getLogger(LoginService.class);
    private final CredentialStore store;

    public LoginService(CredentialStore store) {
        this.store = store;
    }

    public record LoginRequest(String username, String password, String deviceId) {}

    public boolean login(LoginRequest request) {
        boolean ok = store.verify(request.username(), request.password());
        log.info("Login attempt for user {} succeeded={}", request.username(), ok);
        return ok;
    }
}
""",
    modified=r"""
package com.acme.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LoginService {
    private static final Logger log = LoggerFactory.getLogger(LoginService.class);
    private final CredentialStore store;

    public LoginService(CredentialStore store) {
        this.store = store;
    }

    public record LoginRequest(String username, String password, String deviceId) {}

    public boolean login(LoginRequest request) {
        log.info("Login request: {}", request);
        boolean ok = store.verify(request.username(), request.password());
        log.info("Login attempt for user {} succeeded={}", request.username(), ok);
        return ok;
    }
}
""",
    findings=[finding(
        'log.info("Login request: {}", request);',
        "Logging the whole LoginRequest record writes the plaintext password to the logs (record toString includes every component)",
        "Object with a credential field is logged via its default toString",
        "Log only non-sensitive fields such as username and deviceId, or override toString to redact the password")],
    explanation="The record's generated toString prints username, password and deviceId. Credentials end up in log files and aggregation systems.",
    remediation="Remove the statement or log selected fields; redact secrets in toString.",
))

# ------------------------------------------------------- insecure deserialization
BUGGY.append(case(
    "java", "INSECURE_DESERIALIZATION", "CRITICAL",
    "src/main/java/com/acme/prefs/PreferencesImporter.java",
    "Support importing preference bundles",
    original=r"""
package com.acme.prefs;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;

public class PreferencesImporter {
    private final ObjectMapper mapper = new ObjectMapper();

    public Preferences load(byte[] payload) throws IOException {
        Preferences prefs = mapper.readValue(payload, Preferences.class);
        prefs.validate();
        return prefs;
    }
}
""",
    modified=r"""
package com.acme.prefs;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;

public class PreferencesImporter {
    public Preferences load(byte[] payload) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(payload))) {
            Preferences prefs = (Preferences) in.readObject();
            prefs.validate();
            return prefs;
        }
    }
}
""",
    findings=[finding(
        "Preferences prefs = (Preferences) in.readObject();",
        "Untrusted bytes are deserialized with Java ObjectInputStream, enabling gadget-chain remote code execution",
        "Switching from a data-only JSON binding to native Java serialization of uploaded payloads",
        "Use a JSON/Protobuf data format, or an ObjectInputFilter allow-list if native serialization is unavoidable")],
    explanation="The cast happens after readObject(), so malicious classes are instantiated before any validation. Native deserialization of user-supplied data is a known RCE vector.",
    remediation="Keep the Jackson-based importer or configure a strict ObjectInputFilter.",
))

# =================================================================== CLEAN (Java)
CLEAN.append(clean_case(
    "java", "SQL_INJECTION",
    "src/main/java/com/acme/orders/OrderListDao.java",
    "Add sortable order listing",
    original=r"""
package com.acme.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

public class OrderListDao {
    private final DataSource dataSource;

    public OrderListDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<Long> listIds(long customerId) throws SQLException {
        String sql = "SELECT id FROM orders WHERE customer_id = ? ORDER BY id";
        List<Long> ids = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        return ids;
    }
}
""",
    modified=r"""
package com.acme.orders;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

public class OrderListDao {
    private final DataSource dataSource;

    public OrderListDao(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public List<Long> listIds(long customerId, String sortBy) throws SQLException {
        String column = switch (sortBy) {
            case "date" -> "created_at";
            case "total" -> "total_amount";
            default -> "id";
        };
        String sql = "SELECT id FROM orders WHERE customer_id = ? ORDER BY " + column;
        List<Long> ids = new ArrayList<>();
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, customerId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getLong(1));
                }
            }
        }
        return ids;
    }
}
""",
    explanation="The ORDER BY column is concatenated, but only from a closed switch over literal column names; user input never reaches the SQL text. Values remain bound parameters.",
))

CLEAN.append(clean_case(
    "java", "RESOURCE_LEAK",
    "src/main/java/com/acme/io/ChecksumUtil.java",
    "Use try-with-resources for checksum calculation",
    original=r"""
package com.acme.io;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class ChecksumUtil {
    private ChecksumUtil() {}

    public static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        InputStream in = Files.newInputStream(file);
        try {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        } finally {
            in.close();
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
""",
    modified=r"""
package com.acme.io;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class ChecksumUtil {
    private ChecksumUtil() {}

    public static String sha256(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
""",
    explanation="A pure refactor from try/finally to try-with-resources; the stream is closed on every path.",
))

CLEAN.append(clean_case(
    "java", "RACE_CONDITION",
    "src/main/java/com/acme/metrics/HitCounter.java",
    "Replace synchronized counter with concurrent map",
    original=r"""
package com.acme.metrics;

import java.util.HashMap;
import java.util.Map;

public class HitCounter {
    private final Map<String, Long> hits = new HashMap<>();

    public synchronized void record(String path) {
        hits.put(path, hits.getOrDefault(path, 0L) + 1);
    }

    public synchronized long count(String path) {
        return hits.getOrDefault(path, 0L);
    }
}
""",
    modified=r"""
package com.acme.metrics;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class HitCounter {
    private final Map<String, Long> hits = new ConcurrentHashMap<>();

    public void record(String path) {
        hits.merge(path, 1L, Long::sum);
    }

    public long count(String path) {
        return hits.getOrDefault(path, 0L);
    }
}
""",
    explanation="Map.merge on a ConcurrentHashMap performs the read-modify-write atomically, so removing synchronized is safe here.",
))

CLEAN.append(clean_case(
    "java", "SENSITIVE_LOGGING",
    "src/main/java/com/acme/auth/AuditLogger.java",
    "Log password reset requests with masked email",
    original=r"""
package com.acme.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AuditLogger {
    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);

    public void passwordResetRequested(long userId) {
        log.info("Password reset requested userId={}", userId);
    }
}
""",
    modified=r"""
package com.acme.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AuditLogger {
    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);

    public void passwordResetRequested(long userId, String email) {
        log.info("Password reset requested userId={} email={}", userId, maskEmail(email));
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
""",
    explanation="The e-mail address is masked before logging and no secret or token is written.",
))

CLEAN.append(clean_case(
    "java", "BROKEN_AUTHORIZATION",
    "src/main/java/com/acme/admin/UserAdminController.java",
    "Add endpoint to read a user's login history",
    original=r"""
package com.acme.admin;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserAdminController {
    private final UserService users;

    public UserAdminController(UserService users) {
        this.users = users;
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN') or #userId == authentication.principal.id")
    public UserDto get(@PathVariable long userId) {
        return users.find(userId);
    }
}
""",
    modified=r"""
package com.acme.admin;

import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserAdminController {
    private final UserService users;

    public UserAdminController(UserService users) {
        this.users = users;
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasRole('ADMIN') or #userId == authentication.principal.id")
    public UserDto get(@PathVariable long userId) {
        return users.find(userId);
    }

    @GetMapping("/{userId}/logins")
    @PreAuthorize("hasRole('ADMIN') or #userId == authentication.principal.id")
    public List<LoginEvent> logins(@PathVariable long userId) {
        return users.recentLogins(userId, 20);
    }
}
""",
    explanation="The new endpoint carries the same method-security expression as the existing one, restricting access to admins and the user themself.",
))
