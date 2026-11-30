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
import com.group14.model.mongo.accountNote;
import com.group14.model.mongo.noteCategory;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Sorts;
import com.mongodb.client.model.Updates;

/** MongoDB implementation of accountNoteDao. */
public class MongoAccountNoteDao implements accountNoteDao {

    private static final Bson NEWEST_FIRST = Sorts.descending("timeCreated");

    private final MongoCollection<accountNote> collection;

    public MongoAccountNoteDao(MongoDatabase database) {
        this.collection = database.getCollection(MongoCollections.ACCOUNT_NOTES, accountNote.class);
    }

    //create

    @Override
    public accountNote insertNote(accountNote note) {
        Objects.requireNonNull(note, "note");
        if (note.getId() == null) {
            note.setId(new ObjectId());
        }
        if (note.getTimeCreated() == null) {
            note.setTimeCreated(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        }
        if (note.getTags() == null) {
            note.setTags(new ArrayList<>());
        }
        return run("insert note", () -> {
            collection.insertOne(note);
            return note;
        });
    }

    //read

    @Override
    public Optional<accountNote> findById(ObjectId id) {
        Objects.requireNonNull(id, "id");
        return run("find note by id", () ->
                Optional.ofNullable(collection.find(Filters.eq("_id", id)).first()));
    }

    @Override
    public List<accountNote> findByAccountId(long accountId, int limit) {
        return findMany("find notes by account",
                Filters.eq("accountId", accountId), limit);
    }

    @Override
    public List<accountNote> findByAccountIdandCategory(long accountId, noteCategory category, int limit) {
        Objects.requireNonNull(category, "category");
        return findMany("find notes by account and category",
                Filters.and(
                        Filters.eq("accountId", accountId),
                        Filters.eq("category", category.name())),
                limit);
    }

    @Override
    public List<accountNote> findByEmployeeId(long employeeId, int limit) {
        return findMany("find notes by employee",
                Filters.eq("employeeId", employeeId), limit);
    }

    @Override
    public List<accountNote> findByTag(String tag, int limit) {
        Objects.requireNonNull(tag, "tag");
        return findMany("find notes by tag",
                Filters.eq("tags", tag), limit);
    }

    @Override
    public long countByAccountId(long accountId) {
        return run("count notes by account", () ->
                collection.countDocuments(Filters.eq("accountId", accountId)));
    }

    //update

    @Override
    public boolean updateContent(ObjectId id, String content) {
        Objects.requireNonNull(content, "content");
        return updateById("update note content", id, Updates.set("content", content));
    }

    @Override
    public boolean updateCategory(ObjectId id, noteCategory category) {
        Objects.requireNonNull(category, "category");
        return updateById("update note category", id, Updates.set("category", category.name()));
    }

    @Override
    public boolean addTag(ObjectId id, String tag) {
        Objects.requireNonNull(tag, "tag");
        // $addToSet: only adds the tag if it isn't already in the array
        return updateById("add note tag", id, Updates.addToSet("tags", tag));
    }

    @Override
    public boolean removeTag(ObjectId id, String tag) {
        Objects.requireNonNull(tag, "tag");
        return updateById("remove note tag", id, Updates.pull("tags", tag));
    }

    //delete

    @Override
    public boolean deleteById(ObjectId id) {
        Objects.requireNonNull(id, "id");
        return run("delete note", () ->
                collection.deleteOne(Filters.eq("_id", id)).getDeletedCount() == 1);
    }

    @Override
    public long deleteByAccountId(long accountId) {
        return run("delete notes by account", () ->
                collection.deleteMany(Filters.eq("accountId", accountId)).getDeletedCount());
    }

    //helper methods
    private List<accountNote> findMany(String operation, Bson filter, int limit) {
        int max = checkLimit(limit);
        return run(operation, () -> collection.find(filter)
                .sort(NEWEST_FIRST)
                .limit(max)
                .into(new ArrayList<>()));
    }


    private boolean updateById(String operation, ObjectId id, Bson update) {
        Objects.requireNonNull(id, "id");
        return run(operation, () ->
                collection.updateOne(Filters.eq("_id", id), update).getMatchedCount() == 1);
    }
}
