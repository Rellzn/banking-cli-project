package com.group14.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.bson.Document;

import com.group14.exception.DataAccessException;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;
import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.ValidationAction;
import com.mongodb.client.model.ValidationLevel;
import com.mongodb.client.model.ValidationOptions;


public class MongoSchemaInitializer {

    private static final String LOG_TTL_INDEX_NAME = "ttl_timeCreated";

    private final MongoDatabase db;
    private final Duration activityLogRetention;

    public MongoSchemaInitializer(MongoDatabase db, Duration activityLogRetention) {
        this.db = db;
        this.activityLogRetention = activityLogRetention;
    }

    public void initialize() {
        try {
            ensureCollection(MongoCollections.ACCOUNT_NOTES, accountNotesValidator());
            ensureCollection(MongoCollections.ACTIVITY_LOG_ENTRIES, activityLogValidator());
            createAccountNoteIndexes();
            createActivityLogIndexes();
        } catch (MongoException e) {
            throw new DataAccessException("MongoDB schema initialization failed", e);
        }
    }


    private Document accountNotesValidator(){
        Document schema = new Document("bsonType", "object")
                .append("required", List.of(
                        "_id", "employeeId", "accountId", "category", "content", "timeCreated"))
                .append("properties", new Document()
                        .append("_id", bsonType("objectId"))
                        .append("employeeId", bsonType("long"))
                        .append("accountId", bsonType("long"))
                        .append("category", new Document("enum", namesOf(noteCategory.values())))
                        .append("content", bsonType("string").append("minLength", 1))
                        .append("timeCreated", bsonType("date"))
                        .append("tags", bsonType("array")
                                .append("items", bsonType("string"))
                                .append("uniqueItems", true)));
        return new Document("$jsonSchema", schema);
    }

    private Document activityLogValidator(){
        Document schema = new Document("bsonType", "object")
                .append("required", List.of("_id", "employeeId", "logCategory", "timeCreated"))
                .append("properties", new Document()
                        .append("_id", bsonType("objectId"))
                        .append("employeeId", bsonType("long"))
                        .append("logCategory", new Document("enum", namesOf(logCategory.values())))
                        .append("timeCreated", bsonType("date")));
        return new Document("$jsonSchema", schema);
    }

    private static Document bsonType(String type) {
        return new Document("bsonType", type);
    }

    private static List<String> namesOf(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    private void ensureCollection(String name, Document validator) {
        boolean exists = db.listCollectionNames().into(new ArrayList<>()).contains(name);

        if (!exists) {
            db.createCollection(name, new CreateCollectionOptions()
                    .validationOptions(new ValidationOptions()
                            .validator(validator)
                            .validationLevel(ValidationLevel.STRICT)
                            .validationAction(ValidationAction.ERROR)));
        } else {
            db.runCommand(new Document("collMod", name)
                    .append("validator", validator)
                    .append("validationLevel", "strict")
                    .append("validationAction", "error"));
        }
    }

     private void createAccountNoteIndexes() {
        MongoCollection<Document> notes = db.getCollection(MongoCollections.ACCOUNT_NOTES);

        notes.createIndex(Indexes.compoundIndex(
                Indexes.ascending("accountId"),
                Indexes.descending("timeCreated")));

        notes.createIndex(Indexes.compoundIndex(
                Indexes.ascending("accountId"),
                Indexes.ascending("category"),
                Indexes.descending("timeCreated")));

        notes.createIndex(Indexes.compoundIndex(
                Indexes.ascending("employeeId"),
                Indexes.descending("timeCreated")));

        notes.createIndex(Indexes.compoundIndex(
                Indexes.ascending("tags"),
                Indexes.descending("timeCreated")));
    }

    //indexes on activity log to improve queries
    private void createActivityLogIndexes() {
        MongoCollection<Document> log = db.getCollection(MongoCollections.ACTIVITY_LOG_ENTRIES);

        //find by empId and empId + time range
        log.createIndex(Indexes.compoundIndex(
                Indexes.ascending("employeeId"),
                Indexes.descending("timeCreated")));

        //find by category
        log.createIndex(Indexes.compoundIndex(
                Indexes.ascending("logCategory"),
                Indexes.descending("timeCreated")));

        ensureTtlIndex(log);
    }

     private void ensureTtlIndex(MongoCollection<Document> log) {
        long seconds = activityLogRetention.toSeconds();

        Document existing = null;
        for (Document index : log.listIndexes()) {
            if (LOG_TTL_INDEX_NAME.equals(index.getString("name"))) {
                existing = index;
            }
        }

        if (existing == null) {
            log.createIndex(Indexes.ascending("timeCreated"), new IndexOptions()
                    .name(LOG_TTL_INDEX_NAME)
                    .expireAfter(seconds, TimeUnit.SECONDS));
        } else {
            long current = ((Number) existing.get("expireAfterSeconds")).longValue();
            if (current != seconds) {
                db.runCommand(new Document("collMod", MongoCollections.ACTIVITY_LOG_ENTRIES)
                        .append("index", new Document("name", LOG_TTL_INDEX_NAME)
                                .append("expireAfterSeconds", seconds)));
            }
        }
    }


}