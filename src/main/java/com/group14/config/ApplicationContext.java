package com.group14.config;

import java.time.Duration;

import com.group14.model.mongo.MongoConnection;
import com.group14.model.mongo.MongoSchemaInitializer;

public class ApplicationContext implements AutoCloseable {
    private final AppConfig config;
    private final PostgresConnectionFactory postgres;
    private final MongoConnection mongo;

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

    @Override
    public void close() {
        mongo.close();
        //nothing to close yet, need for later
    }
}

