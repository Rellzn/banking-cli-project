package com.group14.model.mongo;

import java.util.concurrent.TimeUnit;

import org.bson.Document;
import org.bson.codecs.configuration.CodecRegistries;
import org.bson.codecs.configuration.CodecRegistry;
import org.bson.codecs.pojo.PojoCodecProvider;

import com.group14.exception.DataStoreUnavailableException;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;

public final class MongoConnection implements AutoCloseable{
    
    private static final String DATABASE_NAME = System.getenv("DATABASE_NAME");
    private static final String URI_ENV_VAR = "MONGODB_URI";

    private final MongoClient client;
    private final MongoDatabase database;

    public MongoConnection(String connectionString){
        CodecRegistry codecRegistry = CodecRegistries.fromRegistries(
            MongoClientSettings.getDefaultCodecRegistry(),
            CodecRegistries.fromProviders(
                PojoCodecProvider.builder().automatic(true).build()
            )
        );

        MongoClientSettings settings = MongoClientSettings.builder()
            .applyConnectionString(new ConnectionString(connectionString))
            .codecRegistry(codecRegistry)
            .applyToClusterSettings(b -> b.serverSelectionTimeout(5, TimeUnit.SECONDS))
            .build();

        this.client = MongoClients.create(settings);
        this.database = client.getDatabase(DATABASE_NAME);
    }

    public static MongoConnection fromEnvironment() {
        String uri = System.getenv(URI_ENV_VAR);
        if (uri == null || uri.isBlank()) {
            throw new IllegalStateException(
                    "Environment variable " + URI_ENV_VAR + " is not set");
        }
        return new MongoConnection(uri);
    }

    public void verifyConnection() {
        try {
            database.runCommand(new Document("ping", 1));
        } catch (MongoException e) {
            throw new DataStoreUnavailableException("Cannot reach MongoDB", e);
        }
    }

    public MongoDatabase getDatabase() {
        return database;
    }

    public MongoClient getClient() {
        return client;
    }

    @Override
    public void close() {
        client.close();
    }
}
