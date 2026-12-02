package com.group14.config;

import java.time.Duration;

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
import com.group14.service.AccountService;
import com.group14.service.ActivityService;
import com.group14.service.AuthService;
import com.group14.service.UserDataService;

public class ApplicationContext implements AutoCloseable {
    private final AppConfig config;
    private final PostgresConnectionFactory postgres;
    private final MongoConnection mongo;
    private final AuthService authService;
    private final UserDataService userDataService;
    private final AccountService accountService;
    private final ActivityService activityService;

    public ApplicationContext() {
        this.config = new AppConfig();
        this.postgres = new PostgresConnectionFactory(config);
        new SchemaInitializer(postgres).initialize();
        this.mongo = new MongoConnection(config.get("MONGODB_URI"));

        //new SchemaInitializer(postgres).initialize();

        
        try {
            mongo.verifyConnection();
            new MongoSchemaInitializer(mongo.getDatabase(), Duration.ofDays(730)).initialize();
        } catch (RuntimeException e) {
            mongo.close();
            //postgres.close();
            throw e;
        }

        //making the DAOs
        JdbcConnectionManager connections = new JdbcConnectionManager(postgres);
        TransactionRunner tx = new JdbcTransactionRunner(connections);
        AccountDao accounts = new JdbcAccountDao(connections);
        UserDao users = new JdbcUserDao(connections);
        EmployeeDao employees = new JdbcEmployeeDao(connections);
        TransactionDao transactions = new JdbcTransactionDao(connections);
        accountNoteDao notes = new MongoAccountNoteDao(mongo.getDatabase());
        activityLogEntryDao activityLog = new MongoActivityLogEntryDao(mongo.getDatabase());

        //services
        this.activityService = new ActivityService(notes, activityLog, accounts);
        this.authService = new AuthService(users, employees);
        this.userDataService = new UserDataService(users, accounts);
        this.accountService = new AccountService(accounts, transactions, tx, activityService);
    }

    public AppConfig config() {
        return config;
    }

    public PostgresConnectionFactory postgres() {
        return postgres;
    }

    public MongoConnection mongo() {
        return mongo;
    }

        public AuthService authService() {
        return authService;
    }

    public UserDataService userDataService() {
        return userDataService;
    }

    public AccountService accountService() {
        return accountService;
    }

    public ActivityService activityService() {
        return activityService;
    }

        @Override
    public void close() {
        mongo.close();
    }
}

