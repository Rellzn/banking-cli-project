package com.group14.dao.mongo;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.bson.conversions.Bson;
import org.bson.types.ObjectId;

import com.group14.config.MongoCollections;
import static com.group14.dao.mongo.MongoErrors.checkLimit;
import static com.group14.dao.mongo.MongoErrors.run;
import com.group14.model.mongo.activityLogEntry;
import com.group14.model.mongo.logCategory;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;

public class MongoActivityLogEntryDao implements activityLogEntryDao{

    private static final Bson NEWEST_FIRST = Sorts.descending("timeCreated");

    private final MongoCollection<activityLogEntry> collection;
    
    public MongoActivityLogEntryDao(MongoDatabase db){
        this.collection = db.getCollection(
            MongoCollections.ACTIVITY_LOG_ENTRIES, activityLogEntry.class);
    }

    //insert
    // activityLogEntry insert(Long employeeId, logCategory category);
    @Override
    public activityLogEntry insert(Long employeeId, logCategory category){
        Objects.requireNonNull(category, "category");

        activityLogEntry entry = new activityLogEntry();
        entry.setId(new ObjectId());
        entry.setEmployeeId(employeeId);
        entry.setLogCategory(category);
        entry.setTimeCreated(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        return run("insert log entry", () -> {
            collection.insertOne(entry);
            return entry;
        });
    }

    //read
    // Optional<activityLogEntry> findById(ObjectId id);
    @Override
    public Optional<activityLogEntry> findById(ObjectId id){
        Objects.requireNonNull(id, "id");
        return run("find note by id", () ->
                    Optional.ofNullable(collection.find(Filters.eq("_id", id)).first()));
    }

    // List<activityLogEntry> findByEmployeeId(Long employeeId, int limit);
    @Override
    public List<activityLogEntry> findByEmployeeId(Long employeeId, int limit){
        return findMany("find notes by employee",
                        Filters.eq("employeeId", employeeId), limit);
    }

    // List<activityLogEntry> findByCategory(logCategory category, int limit);
    @Override
    public List<activityLogEntry> findByCategory(logCategory category, int limit){
        Objects.requireNonNull(category, "category");
        return findMany("find log entries by category",
                        Filters.eq("logCategory", category.name()), limit);
    }

    // List<activityLogEntry> findByTimeRange(Instant startTime, Instant endTime, int limit);
    @Override
    public List<activityLogEntry> findByTimeRange(Instant startTime, Instant endTime, int limit){
        return findMany("find log entries by time",
                        timeRange(startTime, endTime), limit);
    }

    // List<activityLogEntry> findByTimeRangeAndEmployee(Long employeeId, Instant startTime, Instant endTime, int limit); 
    @Override
    public List<activityLogEntry> findByTimeRangeAndEmployee(Long employeeId, Instant startTime, Instant endTime, int limit){
        return findMany("find log entries by employee + time range",
                Filters.and(Filters.eq("employeeId", employeeId), timeRange(startTime, endTime)),
                limit);
    }

    //helper methods
    private List<activityLogEntry> findMany(String operation, Bson filter, int limit) {
        int max = checkLimit(limit);
        return run(operation, () -> collection.find(filter)
                .sort(NEWEST_FIRST)
                .limit(max)
                .into(new ArrayList<>()));
    }

    private static Bson timeRange(Instant start, Instant end) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("start must be before end");
        }
        return Filters.and(
                Filters.gte("timeCreated", start),
                Filters.lt("timeCreated", end));
    }
}
