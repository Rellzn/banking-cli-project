package com.group14.tools;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.mindrot.jbcrypt.BCrypt;

import com.group14.config.AppConfig;
import com.group14.config.MongoCollections;
import com.group14.config.MongoConnection;
import com.group14.config.MongoSchemaInitializer;
import com.group14.config.PostgresConnectionFactory;
import com.group14.config.SchemaInitializer;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.enums.TransactionType;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;
import com.mongodb.client.MongoDatabase;

/**
 * Loads sample data for presentation:
 * 5 customers (one account each, with backdated transaction history),
 * 5 employees, a small activity log and a few account notes.
 *
 * Run with (the quotes are required in PowerShell):
 *   mvn compile exec:java "-Dexec.mainClass=com.group14.tools.SampleDataSeeder"
 *
 * Every sample login uses the password "Password1" (Employee1 / Password1 for the employee side).
 */
public final class SampleDataSeeder {

    private static final String PASSWORD = "Password1";

    // ---------------------------------------------------------------- sample people

    private record Person(String firstName, String lastName, String userName) {}

    private static final List<Person> CUSTOMERS = List.of(
            new Person("Alice", "Nguyen", "Customer1"),
            new Person("Brian", "Okafor", "Customer2"),
            new Person("Carmen", "Diaz", "Customer3"),
            new Person("Derek", "Holloway", "Customer4"),
            new Person("Elena", "Petrova", "Customer5"));

    private static final List<Person> EMPLOYEES = List.of(
            new Person("Matthew", "Miller", "Employee1"),
            new Person("Siji", "Doherty", "Employee2"),
            new Person("John", "Doe", "Employee3"),
            new Person("Jane", "Doe", "Employee4"),
            new Person("Joseph", "Highe", "Employee5"));

    // ---------------------------------------------------------------- sample accounts
    // Index i belongs to CUSTOMERS.get(i).

    private record AccountSpec(AccountType type, int openedDaysAgo, AccountStatus finalStatus) {}

    private static final List<AccountSpec> ACCOUNTS = List.of(
            new AccountSpec(AccountType.CHECKING, 180, AccountStatus.ACTIVE),
            new AccountSpec(AccountType.SAVINGS, 160, AccountStatus.ACTIVE),
            new AccountSpec(AccountType.CHECKING, 140, AccountStatus.FROZEN),
            new AccountSpec(AccountType.SAVINGS, 100, AccountStatus.ACTIVE),
            new AccountSpec(AccountType.CHECKING, 75, AccountStatus.ACTIVE));

    // ---------------------------------------------------------------- transaction history
    // account / relatedAccount / employee are indexes into the lists above; -1 means none.
    // Each account's first entry is its opening deposit, on the day it was opened.

    private record Txn(int daysAgo, int account, TransactionType type, String amount,
                       int relatedAccount, int employee) {}

    private static Txn deposit(int daysAgo, int account, String amount) {
        return new Txn(daysAgo, account, TransactionType.DEPOSIT, amount, -1, -1);
    }

    private static Txn withdrawal(int daysAgo, int account, String amount) {
        return new Txn(daysAgo, account, TransactionType.WITHDRAWAL, amount, -1, -1);
    }

    private static Txn transfer(int daysAgo, int from, int to, String amount) {
        return new Txn(daysAgo, from, TransactionType.TRANSFER, amount, to, -1);
    }

    private static Txn wire(int daysAgo, int from, int to, String amount, int employee) {
        return new Txn(daysAgo, from, TransactionType.TRANSFER, amount, to, employee);
    }

    private static Txn serviceFee(int daysAgo, int account, String amount, int employee) {
        return new Txn(daysAgo, account, TransactionType.SERVICES, amount, -1, employee);
    }

    private static final List<Txn> HISTORY = List.of(
            // Account 0: Alice, checking
            deposit(180, 0, "2500.00"),
            withdrawal(165, 0, "120.00"),
            deposit(150, 0, "1850.00"),
            transfer(120, 0, 1, "300.00"),
            withdrawal(95, 0, "64.25"),
            deposit(60, 0, "1850.00"),
            serviceFee(30, 0, "25.00", 0),
            withdrawal(12, 0, "200.00"),

            // Account 1: Brian, savings
            deposit(160, 1, "5000.00"),
            deposit(90, 1, "750.00"),
            withdrawal(45, 1, "1000.00"),
            wire(20, 1, 3, "1200.00", 0),

            // Account 2: Carmen, checking (frozen 25 days ago, so nothing after that)
            deposit(140, 2, "900.00"),
            withdrawal(110, 2, "45.50"),
            deposit(80, 2, "1200.00"),
            transfer(52, 2, 4, "150.00"),
            serviceFee(40, 2, "35.00", 1),

            // Account 3: Derek, savings
            deposit(100, 3, "10000.00"),
            withdrawal(70, 3, "2500.00"),
            deposit(8, 3, "400.00"),

            // Account 4: Elena, checking
            deposit(75, 4, "600.00"),
            withdrawal(33, 4, "80.00"),
            deposit(15, 4, "1100.00"),
            withdrawal(5, 4, "59.99"));

    // ---------------------------------------------------------------- activity log + notes

    private record LogSpec(int daysAgo, int employee, logCategory category) {}

    private static final List<LogSpec> ACTIVITY_LOG = List.of(
            new LogSpec(40, 1, logCategory.SERVICE_FEE),
            new LogSpec(38, 3, logCategory.NOTE_ADDED),
            new LogSpec(30, 0, logCategory.SERVICE_FEE),
            new LogSpec(25, 2, logCategory.FROZEN),
            new LogSpec(20, 0, logCategory.WIRE_TRANSFER),
            new LogSpec(10, 4, logCategory.NOTE_ADDED),
            new LogSpec(3, 0, logCategory.NOTE_ADDED));

    private record NoteSpec(int daysAgo, int employee, int account, noteCategory category,
                            String content, List<String> tags) {}

    private static final List<NoteSpec> NOTES = List.of(
            new NoteSpec(38, 3, 2, noteCategory.CUSTOMER_CONTACT,
                    "Customer called asking about the monthly maintenance fee. Explained the fee schedule.",
                    List.of("fees", "phone")),
            new NoteSpec(25, 2, 2, noteCategory.ACCOUNT_STATUS,
                    "Account frozen pending identity verification after several unusual login attempts.",
                    List.of(logCategory.FROZEN.name())),
            new NoteSpec(20, 0, 1, noteCategory.GENERAL,
                    "Wire to account of Derek Holloway requested in branch; customer showed photo ID.",
                    List.of(logCategory.WIRE_TRANSFER.name())),
            new NoteSpec(10, 4, 4, noteCategory.COMPLAINT,
                    "Customer reported a card terminal double-charge at a grocery store. Advised to dispute with the merchant.",
                    List.of("dispute", "card")),
            new NoteSpec(3, 0, 0, noteCategory.GENERAL,
                    "Customer asked about opening a savings account. Sent rate information by email.",
                    List.of("savings", "follow-up")));

    private SampleDataSeeder() {
    }

    public static void main(String[] args) {
        AppConfig config = new AppConfig();
        PostgresConnectionFactory postgres = new PostgresConnectionFactory(config);
        new SchemaInitializer(postgres).initialize();

        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        SeededIds ids;

        try (Connection conn = postgres.getConnection()) {
            List<String> taken = existingUserNames(conn);
            if (!taken.isEmpty()) {
                System.out.println("Sample data not loaded: these usernames already exist: " + taken);
                System.out.println("Remove them first if you want to reseed.");
                return;
            }

            conn.setAutoCommit(false);
            try {
                ids = seedPostgres(conn, now);
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Loading sample data into PostgreSQL failed; nothing was saved", e);
        }
        System.out.println("PostgreSQL: added " + CUSTOMERS.size() + " customers, "
                + EMPLOYEES.size() + " employees, " + ACCOUNTS.size() + " accounts and "
                + HISTORY.size() + " transactions.");

        try (MongoConnection mongo = new MongoConnection(config.require("MONGODB_URI"))) {
            mongo.verifyConnection();
            MongoDatabase db = mongo.getDatabase();
            new MongoSchemaInitializer(db, Duration.ofDays(730)).initialize();
            seedMongo(db, ids, now);
        }
        System.out.println("MongoDB: added " + ACTIVITY_LOG.size() + " activity log entries and "
                + NOTES.size() + " account notes.");

        System.out.println();
        System.out.println("Sample logins (password for all: " + PASSWORD + ")");
        for (int i = 0; i < CUSTOMERS.size(); i++) {
            System.out.println("  customer " + CUSTOMERS.get(i).userName() + " -> account " + ids.accounts[i]);
        }
        for (Person e : EMPLOYEES) {
            System.out.println("  employee " + e.userName());
        }
    }

    // ---------------------------------------------------------------- PostgreSQL

    private record SeededIds(long[] users, long[] employees, long[] accounts) {}

    private static List<String> existingUserNames(Connection conn) throws SQLException {
        List<String> names = new ArrayList<>();
        for (Person p : CUSTOMERS) names.add(p.userName());
        for (Person p : EMPLOYEES) names.add(p.userName());
        String[] all = names.toArray(String[]::new);

        List<String> taken = new ArrayList<>();
        String sql = "SELECT user_name FROM users WHERE user_name = ANY (?) "
                + "UNION SELECT user_name FROM employees WHERE user_name = ANY (?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setArray(1, conn.createArrayOf("varchar", all));
            ps.setArray(2, conn.createArrayOf("varchar", all));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) taken.add(rs.getString(1));
            }
        }
        return taken;
    }

    private static SeededIds seedPostgres(Connection conn, Instant now) throws SQLException {
        String hash = BCrypt.hashpw(PASSWORD, BCrypt.gensalt());

        long[] users = new long[CUSTOMERS.size()];
        for (int i = 0; i < users.length; i++) {
            users[i] = insertPerson(conn, "users", "user_id", CUSTOMERS.get(i), hash);
        }
        long[] employees = new long[EMPLOYEES.size()];
        for (int i = 0; i < employees.length; i++) {
            employees[i] = insertPerson(conn, "employees", "employee_id", EMPLOYEES.get(i), hash);
        }

        // Replay the history to get each account's final balance, failing loudly if it ever goes negative.
        BigDecimal[] balances = new BigDecimal[ACCOUNTS.size()];
        Instant[] lastActivity = new Instant[ACCOUNTS.size()];
        for (int i = 0; i < balances.length; i++) {
            balances[i] = BigDecimal.ZERO;
            lastActivity[i] = daysAgo(now, ACCOUNTS.get(i).openedDaysAgo());
        }
        List<Txn> ordered = new ArrayList<>(HISTORY);
        ordered.sort(Comparator.comparingInt(Txn::daysAgo).reversed());
        for (Txn t : ordered) {
            BigDecimal amount = new BigDecimal(t.amount());
            Instant at = daysAgo(now, t.daysAgo());
            if (t.type() == TransactionType.DEPOSIT) {
                balances[t.account()] = balances[t.account()].add(amount);
            } else {
                balances[t.account()] = balances[t.account()].subtract(amount);
                if (balances[t.account()].signum() < 0) {
                    throw new IllegalStateException("Sample history overdraws account index " + t.account());
                }
            }
            lastActivity[t.account()] = at;
            if (t.type() == TransactionType.TRANSFER) {
                balances[t.relatedAccount()] = balances[t.relatedAccount()].add(amount);
                lastActivity[t.relatedAccount()] = max(lastActivity[t.relatedAccount()], at);
            }
        }
        // The frozen account's last change is the freeze itself.
        for (LogSpec log : ACTIVITY_LOG) {
            if (log.category() == logCategory.FROZEN) {
                lastActivity[2] = max(lastActivity[2], daysAgo(now, log.daysAgo()));
            }
        }

        long[] accounts = new long[ACCOUNTS.size()];
        String insertAccount = "INSERT INTO accounts (balance, account_type, status, created_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?) RETURNING account_id";
        String link = "INSERT INTO user_accounts_join (user_id, account_id) VALUES (?, ?)";
        for (int i = 0; i < accounts.length; i++) {
            AccountSpec spec = ACCOUNTS.get(i);
            try (PreparedStatement ps = conn.prepareStatement(insertAccount)) {
                ps.setBigDecimal(1, balances[i]);
                ps.setString(2, spec.type().name());
                ps.setString(3, spec.finalStatus().name());
                ps.setTimestamp(4, Timestamp.from(daysAgo(now, spec.openedDaysAgo())));
                ps.setTimestamp(5, Timestamp.from(lastActivity[i]));
                accounts[i] = returningId(ps);
            }
            try (PreparedStatement ps = conn.prepareStatement(link)) {
                ps.setLong(1, users[i]);
                ps.setLong(2, accounts[i]);
                ps.executeUpdate();
            }
        }

        String insertTxn = "INSERT INTO transactions (account_id, transaction_type, quantity, "
                + "related_account_id, initiated_by_employee_id, created_at) VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertTxn)) {
            for (Txn t : ordered) {
                ps.setLong(1, accounts[t.account()]);
                ps.setString(2, t.type().name());
                ps.setBigDecimal(3, new BigDecimal(t.amount()));
                setNullableLong(ps, 4, t.relatedAccount() < 0 ? null : accounts[t.relatedAccount()]);
                setNullableLong(ps, 5, t.employee() < 0 ? null : employees[t.employee()]);
                ps.setTimestamp(6, Timestamp.from(daysAgo(now, t.daysAgo())));
                ps.addBatch();
            }
            ps.executeBatch();
        }

        return new SeededIds(users, employees, accounts);
    }

    private static long insertPerson(Connection conn, String table, String idColumn,
                                     Person p, String hash) throws SQLException {
        String sql = "INSERT INTO " + table + " (first_name, last_name, user_name, password) "
                + "VALUES (?, ?, ?, ?) RETURNING " + idColumn;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, p.firstName());
            ps.setString(2, p.lastName());
            ps.setString(3, p.userName());
            ps.setString(4, hash);
            return returningId(ps);
        }
    }

    private static long returningId(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    // ---------------------------------------------------------------- MongoDB

    private static void seedMongo(MongoDatabase db, SeededIds ids, Instant now) {
        List<Document> logs = new ArrayList<>();
        for (LogSpec log : ACTIVITY_LOG) {
            logs.add(new Document("_id", new ObjectId())
                    .append("employeeId", ids.employees()[log.employee()])
                    .append("logCategory", log.category().name())
                    .append("timeCreated", Date.from(daysAgo(now, log.daysAgo()))));
        }
        db.getCollection(MongoCollections.ACTIVITY_LOG_ENTRIES).insertMany(logs);

        List<Document> notes = new ArrayList<>();
        for (NoteSpec note : NOTES) {
            notes.add(new Document("_id", new ObjectId())
                    .append("employeeId", ids.employees()[note.employee()])
                    .append("accountId", ids.accounts()[note.account()])
                    .append("category", note.category().name())
                    .append("content", note.content())
                    .append("timeCreated", Date.from(daysAgo(now, note.daysAgo())))
                    .append("tags", note.tags()));
        }
        db.getCollection(MongoCollections.ACCOUNT_NOTES).insertMany(notes);
    }

    // ---------------------------------------------------------------- helpers

    private static Instant daysAgo(Instant now, int days) {
        return now.minus(days, ChronoUnit.DAYS);
    }

    private static Instant max(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
