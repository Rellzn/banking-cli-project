package com.group14.integration.support;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.bson.Document;
import org.bson.codecs.configuration.CodecRegistries;
import org.bson.codecs.configuration.CodecRegistry;
import org.bson.codecs.pojo.PojoCodecProvider;
import org.mindrot.jbcrypt.BCrypt;

import com.group14.config.AppConfig;
import com.group14.config.MongoCollections;
import com.group14.config.MongoSchemaInitializer;
import com.group14.config.PostgresConnectionFactory;
import com.group14.config.SchemaInitializer;
import com.group14.dao.banking.AccountDao;
import com.group14.dao.banking.EmployeeDao;
import com.group14.dao.banking.TransactionDao;
import com.group14.dao.banking.TransactionRunner;
import com.group14.dao.banking.UserDao;
import com.group14.dao.mongo.MongoAccountNoteDao;
import com.group14.dao.mongo.MongoActivityLogEntryDao;
import com.group14.dao.mongo.accountNoteDao;
import com.group14.dao.mongo.activityLogEntryDao;
import com.group14.dao.postgres.JdbcAccountDao;
import com.group14.dao.postgres.JdbcConnectionManager;
import com.group14.dao.postgres.JdbcEmployeeDao;
import com.group14.dao.postgres.JdbcTransactionDao;
import com.group14.dao.postgres.JdbcTransactionRunner;
import com.group14.dao.postgres.JdbcUserDao;
import com.group14.model.Employee;
import com.group14.service.AccountService;
import com.group14.service.ActivityService;
import com.group14.service.AuthService;
import com.group14.service.UserDataService;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;

/**
 * The real application stack (JDBC + Mongo DAOs and the services on top of them), wired the
 * same way {@link com.group14.config.ApplicationContext} wires it, but pointed at throwaway
 * storage so the tests never touch real data:
 * <ul>
 *   <li>PostgreSQL: a fresh schema {@code it_<random>} in the configured database, selected
 *       through the JDBC {@code currentSchema} parameter and dropped on {@link #close()}.</li>
 *   <li>MongoDB: a fresh database {@code company_data_it_<random>}, dropped on {@link #close()}.</li>
 * </ul>
 * Connection settings are looked up, in order, in environment variables, in
 * {@code src/test/resources/test.properties} (git-ignored), and in the project's {@code .env}.
 * If PostgreSQL cannot be reached the environment is unavailable and tests are skipped; if
 * only MongoDB cannot be reached, tests that need it are skipped.
 */
public final class IntegrationEnvironment implements AutoCloseable {

    private static final String[] KEYS = {"POSTGRES_URL", "POSTGRES_USERNAME", "POSTGRES_PASSWORD", "MONGODB_URI"};
    public static final String EMPLOYEE_PASSWORD = "employee-pass-1";

    private final Properties settings;
    private final String pgSchema;
    private final String mongoDatabaseName;

    private PostgresConnectionFactory postgres;
    private MongoClient mongoClient;
    private MongoDatabase mongoDb;
    private String mongoUnavailableReason;

    private JdbcConnectionManager connections;
    private TransactionRunner tx;
    private AccountDao accountDao;
    private UserDao userDao;
    private EmployeeDao employeeDao;
    private TransactionDao transactionDao;
    private accountNoteDao noteDao;
    private activityLogEntryDao activityLogDao;

    private AuthService authService;
    private UserDataService userDataService;
    private AccountService accountService;
    private ActivityService activityService;

    private IntegrationEnvironment(Properties settings) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        this.settings = settings;
        this.pgSchema = "it_" + suffix;
        this.mongoDatabaseName = "company_data_it_" + suffix;
    }

    /**
     * Starts the environment. Throws {@link EnvironmentUnavailableException} when PostgreSQL
     * is not configured or not reachable.
     */
    public static IntegrationEnvironment start() {
        Properties settings = loadSettings();
        for (String key : new String[] {"POSTGRES_URL", "POSTGRES_USERNAME", "POSTGRES_PASSWORD"}) {
            if (isBlank(settings.getProperty(key))) {
                throw new EnvironmentUnavailableException("PostgreSQL is not configured (" + key + " is missing)");
            }
        }
        IntegrationEnvironment env = new IntegrationEnvironment(settings);
        try {
            env.startPostgres();
            env.startMongo();
            env.wire();
            return env;
        } catch (RuntimeException e) {
            env.close();
            throw e;
        }
    }

    // ===================================================================== startup

    private void startPostgres() {
        String url = settings.getProperty("POSTGRES_URL");
        try (Connection admin = DriverManager.getConnection(url,
                settings.getProperty("POSTGRES_USERNAME"), settings.getProperty("POSTGRES_PASSWORD"));
             Statement st = admin.createStatement()) {
            st.execute("CREATE SCHEMA " + pgSchema);
        } catch (SQLException e) {
            throw new EnvironmentUnavailableException("PostgreSQL is not reachable at " + url + ": " + e.getMessage());
        }

        String scopedUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + pgSchema;
        postgres = new PostgresConnectionFactory(new FixedConfig(settings, scopedUrl));
        new SchemaInitializer(postgres).initialize();
    }

    private void startMongo() {
        String uri = settings.getProperty("MONGODB_URI");
        if (isBlank(uri)) {
            mongoUnavailableReason = "MongoDB is not configured (MONGODB_URI is missing)";
            return;
        }
        try {
            // Same codec setup as MongoConnection, which can only open the real "company_data" database.
            CodecRegistry codecs = CodecRegistries.fromRegistries(
                    MongoClientSettings.getDefaultCodecRegistry(),
                    CodecRegistries.fromProviders(PojoCodecProvider.builder().automatic(true).build()));
            mongoClient = MongoClients.create(MongoClientSettings.builder()
                    .applyConnectionString(new ConnectionString(uri))
                    .codecRegistry(codecs)
                    .applyToClusterSettings(b -> b.serverSelectionTimeout(5, TimeUnit.SECONDS))
                    .build());
            mongoDb = mongoClient.getDatabase(mongoDatabaseName);
            mongoDb.runCommand(new Document("ping", 1));
            new MongoSchemaInitializer(mongoDb, Duration.ofDays(730)).initialize();
        } catch (RuntimeException e) {
            mongoUnavailableReason = "MongoDB is not reachable: " + e.getMessage();
            if (mongoClient != null) {
                mongoClient.close();
            }
            mongoClient = null;
            mongoDb = null;
        }
    }

    private void wire() {
        connections = new JdbcConnectionManager(postgres);
        tx = new JdbcTransactionRunner(connections);
        accountDao = new JdbcAccountDao(connections);
        userDao = new JdbcUserDao(connections);
        employeeDao = new JdbcEmployeeDao(connections);
        transactionDao = new JdbcTransactionDao(connections);
        if (mongoDb != null) {
            noteDao = new MongoAccountNoteDao(mongoDb);
            activityLogDao = new MongoActivityLogEntryDao(mongoDb);
        }
        activityService = new ActivityService(noteDao, activityLogDao, accountDao);
        authService = new AuthService(userDao, employeeDao);
        userDataService = new UserDataService(userDao, accountDao);
        accountService = new AccountService(accountDao, transactionDao, tx, activityService);
    }

    // ===================================================================== per-test housekeeping

    /** Empties every table and collection so each test starts from a blank slate. */
    public void reset() {
        sql("TRUNCATE transactions, user_accounts_join, accounts, users, employees RESTART IDENTITY CASCADE");
        if (mongoDb != null) {
            mongoDb.getCollection(MongoCollections.ACCOUNT_NOTES).deleteMany(new Document());
            mongoDb.getCollection(MongoCollections.ACTIVITY_LOG_ENTRIES).deleteMany(new Document());
        }
    }

    /** Runs a statement directly against the test schema, outside the application code. */
    public void sql(String statement) {
        try (Connection conn = postgres.getConnection(); Statement st = conn.createStatement()) {
            st.execute(statement);
        } catch (SQLException e) {
            throw new IllegalStateException("Test SQL failed: " + statement, e);
        }
    }

    /** Reads a single numeric value straight from the database. */
    public BigDecimal queryDecimal(String query) {
        try (Connection conn = postgres.getConnection(); Statement st = conn.createStatement();
             var rs = st.executeQuery(query)) {
            if (!rs.next()) {
                throw new IllegalStateException("No row for: " + query);
            }
            return rs.getBigDecimal(1);
        } catch (SQLException e) {
            throw new IllegalStateException("Test query failed: " + query, e);
        }
    }

    public long queryLong(String query) {
        return queryDecimal(query).longValueExact();
    }

    /** Employees have no sign-up flow in the app, so tests create them directly. */
    public Employee createEmployee(String firstName, String lastName, String userName) {
        return employeeDao.insert(new Employee(firstName, lastName, userName,
                BCrypt.hashpw(EMPLOYEE_PASSWORD, BCrypt.gensalt(4))));
    }

    // ===================================================================== accessors

    public boolean mongoAvailable() { return mongoDb != null; }
    public String mongoUnavailableReason() { return mongoUnavailableReason; }
    public String postgresSchema() { return pgSchema; }
    public MongoDatabase mongoDatabase() { return mongoDb; }
    public PostgresConnectionFactory postgres() { return postgres; }

    public JdbcConnectionManager connections() { return connections; }
    public TransactionRunner tx() { return tx; }
    public AccountDao accountDao() { return accountDao; }
    public UserDao userDao() { return userDao; }
    public EmployeeDao employeeDao() { return employeeDao; }
    public TransactionDao transactionDao() { return transactionDao; }
    public accountNoteDao noteDao() { return noteDao; }
    public activityLogEntryDao activityLogDao() { return activityLogDao; }

    public AuthService authService() { return authService; }
    public UserDataService userDataService() { return userDataService; }
    public AccountService accountService() { return accountService; }
    public ActivityService activityService() { return activityService; }

    // ===================================================================== teardown

    @Override
    public void close() {
        if (mongoDb != null) {
            try {
                mongoDb.drop();
            } catch (RuntimeException e) {
                System.err.println("Could not drop test Mongo database " + mongoDatabaseName + ": " + e.getMessage());
            }
        }
        if (mongoClient != null) {
            mongoClient.close();
        }
        String url = settings.getProperty("POSTGRES_URL");
        try (Connection admin = DriverManager.getConnection(url,
                settings.getProperty("POSTGRES_USERNAME"), settings.getProperty("POSTGRES_PASSWORD"));
             Statement st = admin.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS " + pgSchema + " CASCADE");
        } catch (SQLException e) {
            System.err.println("Could not drop test schema " + pgSchema + ": " + e.getMessage());
        }
    }

    // ===================================================================== settings

    private static Properties loadSettings() {
        Properties fromFiles = new Properties();
        // lowest priority first; later sources overwrite earlier ones
        readDotEnv(findDotEnv(), fromFiles);
        try (InputStream in = IntegrationEnvironment.class.getResourceAsStream("/test.properties")) {
            if (in != null) {
                fromFiles.load(in);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not read test.properties", e);
        }
        Properties result = new Properties();
        for (String key : KEYS) {
            String env = System.getenv(key);
            String value = !isBlank(env) ? env : fromFiles.getProperty(key);
            if (value != null) {
                result.setProperty(key, value);
            }
        }
        return result;
    }

    private static Path findDotEnv() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve(".env");
            if (Files.isRegularFile(candidate) && Files.exists(dir.resolve("pom.xml"))) {
                return candidate;
            }
            dir = dir.getParent();
        }
        return null;
    }

    private static void readDotEnv(Path file, Properties into) {
        if (file == null) {
            return;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#") || !line.contains("=")) {
                continue;
            }
            if (line.startsWith("export ")) {
                line = line.substring("export ".length()).strip();
            }
            int eq = line.indexOf('=');
            String key = line.substring(0, eq).strip();
            String value = line.substring(eq + 1).strip();
            if (value.length() >= 2
                    && ((value.startsWith("\"") && value.endsWith("\""))
                        || (value.startsWith("'") && value.endsWith("'")))) {
                value = value.substring(1, value.length() - 1);
            }
            into.setProperty(key, value);
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** AppConfig that answers from the test settings, with the JDBC URL scoped to the test schema. */
    private static final class FixedConfig extends AppConfig {
        private final Properties values;
        private final String postgresUrl;

        FixedConfig(Properties values, String postgresUrl) {
            this.values = values;
            this.postgresUrl = postgresUrl;
        }

        @Override
        public String get(String key) {
            return "POSTGRES_URL".equals(key) ? postgresUrl : values.getProperty(key);
        }
    }

    /** PostgreSQL is not configured or not reachable, so integration tests cannot run. */
    public static final class EnvironmentUnavailableException extends RuntimeException {
        public EnvironmentUnavailableException(String message) {
            super(message);
        }
    }
}
