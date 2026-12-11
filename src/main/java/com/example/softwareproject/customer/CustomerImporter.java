package com.example.softwareproject.customer;

import com.example.softwareproject.catalog.ProductRepository;
import com.example.softwareproject.common.ImportLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Imports customers, their purchase history and their profile vectors from
 * the fixtures scripts/build_fixtures.py produces.
 *
 * Imported customers are data, not accounts. Each gets a well-formed but
 * unusable password hash, so none of them can sign in. The exception is the
 * demonstration account: the first imported customer by dataset id takes a
 * real address and password from configuration, giving one account that both
 * signs in and has genuine purchase history behind it.
 *
 * Stories S-07 and S-27.
 */
@Service
public class CustomerImporter {

    private static final Logger log = LoggerFactory.getLogger(CustomerImporter.class);

    private static final String CUSTOMERS_FILE = "customers_subset.csv";
    private static final String INTERACTIONS_FILE = "interactions.csv";
    private static final String BPR_FILE = "bpr_candidates.csv";

    private final CustomerRepository customers;
    private final ProductRepository products;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbc;
    private final CustomerActivityService activity;
    private final TransactionTemplate historyPhase;
    private final String demoEmail;
    private final String demoPassword;

    CustomerImporter(CustomerRepository customers,
                     ProductRepository products,
                     PasswordEncoder passwordEncoder, JdbcTemplate jdbc,
                     CustomerActivityService activity, PlatformTransactionManager transactions,
                     @Value("${app.demo.customer-email:}") String demoEmail,
                     @Value("${app.demo.customer-password:}") String demoPassword) {
        this.customers = customers;
        this.products = products;
        this.passwordEncoder = passwordEncoder;
        this.jdbc = jdbc;
        this.activity = activity;
        this.historyPhase = new TransactionTemplate(transactions);
        this.demoEmail = demoEmail;
        this.demoPassword = demoPassword;
    }

    /**
     * Two phases (defect 31, by the author's decision). The customers, their
     * imported history and the BPR lists are written in one transaction, so a
     * failure there leaves the previous import intact. Profiles are then
     * recomputed one customer at a time, each in its own transaction under
     * that customer's lock, from the history the database holds: the imported
     * rows just committed and any LIVE rows the customer made.
     *
     * Not a lock per customer inside the first transaction: that would hold
     * every lock until the commit and block interactions for the whole run.
     * One customer is blocked through the first phase all the same: the
     * demonstration account, whose password is re-hashed and its row updated
     * there, which conflicts with the customer lock an interaction takes.
     * The cost of the two phases is that a failure in the second leaves the
     * remaining profiles as they were, which the next reconciliation corrects.
     */
    public ImportSummary importFrom(Path directory) {
        Phase written = historyPhase.execute(status -> writeHistory(directory));

        int profilesWritten = 0;
        for (UUID id : written.customerIds()) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            if (activity.reconcile(id)) {
                profilesWritten++;
            }
        }

        log.info("Imported {} customers, {} interactions, {} profiles from {}; "
                        + "{} interactions skipped for products not in the catalogue",
                written.customerIds().size(), written.interactions(), profilesWritten, directory,
                written.skipped());

        return new ImportSummary(written.customerIds().size(), written.interactions(), profilesWritten,
                written.skipped(), written.bprCandidates());
    }

    private record Phase(List<UUID> customerIds, int interactions, int skipped, int bprCandidates) {
    }

    private Phase writeHistory(Path directory) {
        ImportLock.acquireOrRefuse(jdbc, "CUSTOMER_IMPORT");
        if (products.count() == 0) {
            throw new IllegalStateException(
                    "The catalogue is empty. Import products before customers: every "
                            + "interaction references a product, so there is nothing for a "
                            + "purchase history to point at");
        }

        Path customerFile = directory.resolve(CUSTOMERS_FILE);
        Path interactionFile = directory.resolve(INTERACTIONS_FILE);
        requireFile(customerFile);
        requireFile(interactionFile);

        List<String> sourceIds = readCustomerIds(customerFile);
        Map<String, Integer> ages = readAges(customerFile);
        History history = readInteractions(interactionFile, new HashSet<>(sourceIds));

        // One hash for every imported row. The plaintext is a value generated
        // here and never stored, so no imported customer can sign in; hashing
        // each of two thousand separately would cost minutes of BCrypt to
        // produce two thousand equally unusable results.
        String unusableHash = passwordEncoder.encode(UUID.randomUUID().toString());

        List<Customer> imported = new ArrayList<>(sourceIds.size());
        for (String sourceId : sourceIds) {
            Customer customer = customers.findBySourceCustomerId(sourceId).orElse(null);
            if (customer == null) {
                customer = Customer.imported(sourceId, emailFor(sourceId), unusableHash);
                // The dataset's age is a starting value, written only when
                // the import creates the customer. Afterwards the customer
                // owns it: the demo account can change it in Preferences,
                // and a re-import must not undo that (defect 52, the
                // author's decision). shopping_for is never set here: these
                // customers never stated one (increment 9).
                customer.recordAge(ages.get(sourceId));
                customer = customers.save(customer);
            }
            imported.add(customer);
        }

        applyDemoAccount(imported);

        // Hibernate queues its inserts and flushes them at commit, but the
        // interaction rows below are written with JdbcTemplate, which hits the
        // connection immediately. Without this flush those statements run
        // before the customer rows exist and fail on the foreign key — a
        // violation against rows created a few lines earlier. Mixing the two
        // is deliberate: the interaction insert is a batch of tens of
        // thousands of rows, which is worth doing in JDBC, but it means the
        // ordering has to be made explicit.
        customers.flush();

        int interactionsWritten = writeInteractions(imported, history.byCustomer());
        int bprWritten = writeBprCandidates(directory, imported);

        return new Phase(imported.stream().map(Customer::getId).toList(),
                interactionsWritten, history.skipped(), bprWritten);
    }

    // ------------------------------------------------------------------ parts

    private void applyDemoAccount(List<Customer> imported) {
        if (demoEmail.isBlank() || demoPassword.isBlank() || imported.isEmpty()) {
            // No configuration, no account. The same rule the admin seeder
            // follows: a missing value means no account rather than a known
            // one.
            return;
        }
        Customer demo = imported.get(0);
        demo.makeSignInAccount(demoEmail, passwordEncoder.encode(demoPassword));
        customers.save(demo);
        log.info("Demonstration account {} is imported customer {}",
                demoEmail, demo.getSourceCustomerId());
    }

    private int writeInteractions(List<Customer> imported,
                                  Map<String, List<CustomerInteraction>> history) {
        List<UUID> ids = imported.stream().map(Customer::getId).toList();
        // A re-import replaces history rather than appending to it, so running
        // the import twice does not double every customer's purchases. Only
        // the history an import wrote: what a customer did in the application
        // is LIVE and stays (defect 32). Deciding by where a row came from
        // rather than by who the customer is, because any imported customer
        // allowed to sign in would otherwise have the same hole.
        for (UUID id : ids) {
            jdbc.update("DELETE FROM interaction WHERE customer_id = ? AND source = 'IMPORTED'", id);
        }

        List<Object[]> rows = new ArrayList<>();
        for (Customer customer : imported) {
            for (CustomerInteraction interaction :
                    history.getOrDefault(customer.getSourceCustomerId(), List.of())) {
                rows.add(new Object[]{
                        customer.getId(), interaction.productId(),
                        interaction.kind().name(), Timestamp.from(interaction.occurredAt())});
            }
        }
        jdbc.batchUpdate("""
                INSERT INTO interaction (customer_id, product_id, kind, occurred_at, source)
                VALUES (?, ?, ?, ?, 'IMPORTED')
                """, rows);
        return rows.size();
    }

    // --------------------------------------------------------------- reading

    /**
     * What the interaction file yielded. Returned rather than accumulated in
     * a field: this is a singleton bean, and a counter on it would be shared
     * between concurrent imports.
     */
    private record History(Map<String, List<CustomerInteraction>> byCustomer, int skipped) {
    }

    /**
     * Each customer's age, read by column name: build_fixtures.py writes
     * customer_id,club_member_status,age, and reading by position would read
     * the membership status. A blank age is absent, not zero.
     */
    private Map<String, Integer> readAges(Path file) {
        List<String[]> rows = readCsv(file, "customer_id");
        String[] header;
        try (var lines = Files.lines(file, StandardCharsets.UTF_8)) {
            header = lines.findFirst().orElseThrow().split(",", -1);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
        int column = Arrays.asList(header).indexOf("age");
        if (column < 0) {
            throw new IllegalStateException(file.getFileName() + " has no age column");
        }
        Map<String, Integer> ages = new HashMap<>();
        for (String[] row : rows) {
            String value = column < row.length ? row[column].trim() : "";
            ages.put(row[0], value.isEmpty() ? null : Integer.valueOf(value));
        }
        return ages;
    }

    private List<String> readCustomerIds(Path file) {
        List<String> ids = new ArrayList<>();
        for (String[] row : readCsv(file, "customer_id")) {
            ids.add(row[0]);
        }
        return ids;
    }

    /**
     * Interactions grouped by the dataset's customer id.
     *
     * Rows naming a product the catalogue does not hold are dropped: the
     * interaction table has a foreign key to product, so there is nowhere to
     * put them, and the count of what was dropped is reported rather than
     * absorbed.
     */
    private History readInteractions(Path file, Set<String> wanted) {
        Set<String> known = new HashSet<>(
                jdbc.queryForList("SELECT id FROM product", String.class));
        Map<String, List<CustomerInteraction>> byCustomer = new LinkedHashMap<>();
        int skipped = 0;

        for (String[] row : readCsv(file, "t_dat", "customer_id", "article_id",
                "occurred_at", "kind")) {
            String customerId = row[1];
            String productId = row[2];
            if (!wanted.contains(customerId)) {
                continue;
            }
            if (!known.contains(productId)) {
                skipped++;
                continue;
            }
            byCustomer.computeIfAbsent(customerId, key -> new ArrayList<>())
                    .add(new CustomerInteraction(productId,
                            InteractionKind.valueOf(row[4]), Instant.parse(row[3])));
        }
        return new History(byCustomer, skipped);
    }

    /**
     * A deliberately small CSV reader.
     *
     * These files hold dataset identifiers, ISO timestamps and enumeration
     * names — none of which can contain a comma or a quotation mark, which is
     * why the catalogue uses JSON Lines and these do not. The header is
     * checked so a change in the fixture script fails here rather than
     * producing silently misaligned columns.
     */
    private List<String[]> readCsv(Path file, String... expectedHeader) {
        List<String[]> rows = new ArrayList<>();
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            if (lines.isEmpty()) {
                throw new IllegalStateException(file.getFileName() + " is empty");
            }
            String[] header = lines.get(0).split(",", -1);
            if (header.length < expectedHeader.length) {
                throw new IllegalStateException(
                        file.getFileName() + " has columns " + String.join(",", header)
                                + ", expected " + String.join(",", expectedHeader));
            }
            for (int i = 0; i < expectedHeader.length; i++) {
                if (!header[i].trim().equals(expectedHeader[i])) {
                    throw new IllegalStateException(
                            file.getFileName() + " column " + i + " is '" + header[i].trim()
                                    + "', expected '" + expectedHeader[i] + "'");
                }
            }
            for (int line = 1; line < lines.size(); line++) {
                if (lines.get(line).isBlank()) {
                    continue;
                }
                rows.add(lines.get(line).split(",", -1));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + file, e);
        }
        return rows;
    }

    /**
     * Loads the precomputed BPR candidate lists, resolving the dataset's
     * customer identifier to this application's key.
     *
     * The file is optional. A missing one means the BPR source returns
     * nothing, which the system already treats as normal — it is the state of
     * every account registered through the application. Failing a whole
     * import over a source that is allowed to be empty would be a stricter
     * rule than the design applies anywhere else.
     */
    private int writeBprCandidates(Path directory, List<Customer> imported) {
        Path file = directory.resolve(BPR_FILE);
        if (!Files.exists(file)) {
            log.info("No {} present; the BPR source will return nothing", BPR_FILE);
            return 0;
        }

        Map<String, UUID> bySourceId = new LinkedHashMap<>();
        for (Customer customer : imported) {
            bySourceId.put(customer.getSourceCustomerId(), customer.getId());
        }
        Set<String> known = new HashSet<>(
                jdbc.queryForList("SELECT id FROM product", String.class));

        for (UUID id : bySourceId.values()) {
            jdbc.update("DELETE FROM bpr_candidate WHERE customer_id = ?", id);
        }

        List<Object[]> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String[] row : readCsv(file, "customer_id", "article_id", "rank", "score")) {
            UUID customerId = bySourceId.get(row[0]);
            if (customerId == null || !known.contains(row[1])) {
                continue;
            }
            // (customer, product) is the primary key and (customer, rank) is
            // unique, so one duplicate row in the fixture would fail the
            // whole batch. Dropping the later occurrence keeps a re-run of
            // the pipeline from breaking an import.
            if (!seen.add(customerId + "|" + row[1])) {
                continue;
            }
            rows.add(new Object[]{customerId, row[1], Integer.parseInt(row[2]),
                    Double.parseDouble(row[3])});
        }

        jdbc.batchUpdate("""
                INSERT INTO bpr_candidate (customer_id, product_id, source_rank, score)
                VALUES (?, ?, ?, ?)
                """, rows);
        return rows.size();
    }

    private static void requireFile(Path file) {
        if (!Files.exists(file)) {
            throw new IllegalStateException(
                    file + " does not exist; run scripts/build_fixtures.py");
        }
    }

    /**
     * A deliberately undeliverable address. The .invalid top-level domain is
     * reserved for exactly this by RFC 2606, so an imported row can never be
     * mistaken for a real contact.
     */
    private static String emailFor(String sourceCustomerId) {
        return sourceCustomerId + "@imported.invalid";
    }

    public record ImportSummary(
            int customersWritten, int interactionsWritten, int profilesWritten,
            int interactionsSkipped, int bprCandidatesWritten) {
    }
}
