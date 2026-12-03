package com.group14.integration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;

import com.group14.config.MongoCollections;
import com.group14.config.MongoSchemaInitializer;
import com.group14.dao.mongo.accountNoteDao;
import com.group14.dao.mongo.activityLogEntryDao;
import com.group14.exception.InvalidDocumentException;
import com.group14.integration.support.Integration;
import com.group14.integration.support.IntegrationEnvironment;
import com.group14.integration.support.RequiresMongo;
import com.group14.model.mongo.accountNote;
import com.group14.model.mongo.activityLogEntry;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;

/** The MongoDB DAOs and schema initializer against a real (throwaway) MongoDB database. */
@Integration
@RequiresMongo
class MongoDaoIntegrationTest {

    private final IntegrationEnvironment env;
    private final accountNoteDao notes;
    private final activityLogEntryDao log;

    MongoDaoIntegrationTest(IntegrationEnvironment env) {
        this.env = env;
        this.notes = env.noteDao();
        this.log = env.activityLogDao();
    }

    private accountNote note(long employeeId, long accountId, noteCategory category, String content, String... tags) {
        return notes.insertNote(new accountNote(employeeId, accountId, category, content, List.of(tags)));
    }

    // ===================================================================== schema

    @Test
    void schemaInitializerIsIdempotentAndCreatesTheTtlIndex() {
        note(1L, 1L, noteCategory.GENERAL, "kept");
        MongoSchemaInitializer again = new MongoSchemaInitializer(env.mongoDatabase(), Duration.ofDays(730));

        assertDoesNotThrow(again::initialize);
        assertEquals(1, notes.countByAccountId(1L), "re-initializing must keep documents");

        Document ttl = findIndex("ttl_timeCreated");
        assertNotNull(ttl, "activity log needs a TTL index");
        assertEquals(Duration.ofDays(730).toSeconds(), ((Number) ttl.get("expireAfterSeconds")).longValue());
    }

    @Test
    void changingTheRetentionUpdatesTheExistingTtlIndex() {
        new MongoSchemaInitializer(env.mongoDatabase(), Duration.ofDays(30)).initialize();
        try {
            assertEquals(Duration.ofDays(30).toSeconds(),
                    ((Number) findIndex("ttl_timeCreated").get("expireAfterSeconds")).longValue());
        } finally {
            new MongoSchemaInitializer(env.mongoDatabase(), Duration.ofDays(730)).initialize();
        }
    }

    private Document findIndex(String name) {
        for (Document index : env.mongoDatabase().getCollection(MongoCollections.ACTIVITY_LOG_ENTRIES).listIndexes()) {
            if (name.equals(index.getString("name"))) {
                return index;
            }
        }
        return null;
    }

    // ===================================================================== notes

    @Test
    void noteRoundTripsWithGeneratedIdAndTimestamp() {
        accountNote saved = note(7L, 42L, noteCategory.COMPLAINT, "Customer called", "phone", "urgent");

        assertNotNull(saved.getId());
        accountNote found = notes.findById(saved.getId()).orElseThrow();
        assertEquals(7L, found.getEmployeeId());
        assertEquals(42L, found.getAccountId());
        assertEquals(noteCategory.COMPLAINT, found.getCategory());
        assertEquals("Customer called", found.getContent());
        assertEquals(List.of("phone", "urgent"), found.getTags());
        assertEquals(saved.getTimeCreated().toEpochMilli(), found.getTimeCreated().toEpochMilli());
        assertTrue(notes.findById(new ObjectId()).isEmpty());
    }

    @Test
    void notesAreQueriedNewestFirstByAccountCategoryEmployeeAndTag() throws InterruptedException {
        accountNote oldest = note(1L, 10L, noteCategory.GENERAL, "one", "a");
        Thread.sleep(5);
        accountNote middle = note(2L, 10L, noteCategory.FRAUD_CONCERN, "two", "a", "b");
        Thread.sleep(5);
        accountNote newest = note(1L, 10L, noteCategory.GENERAL, "three");
        note(1L, 99L, noteCategory.GENERAL, "other account", "b");

        assertEquals(List.of(newest, middle, oldest), notes.findByAccountId(10L, 50));
        assertEquals(List.of(newest), notes.findByAccountId(10L, 1));
        assertEquals(List.of(newest, oldest), notes.findByAccountIdandCategory(10L, noteCategory.GENERAL, 50));
        assertEquals(3, notes.findByEmployeeId(1L, 50).size());
        assertEquals(List.of(middle, oldest), notes.findByTag("a", 50));
        assertEquals(3, notes.countByAccountId(10L));
    }

    @Test
    void notesCanBeEditedRetaggedAndDeleted() {
        accountNote n = note(1L, 5L, noteCategory.GENERAL, "draft", "x");

        assertTrue(notes.updateContent(n.getId(), "final"));
        assertTrue(notes.updateCategory(n.getId(), noteCategory.CUSTOMER_CONTACT));
        assertTrue(notes.addTag(n.getId(), "y"));
        assertTrue(notes.addTag(n.getId(), "y"), "adding an existing tag still matches the note");
        assertTrue(notes.removeTag(n.getId(), "x"));

        accountNote reloaded = notes.findById(n.getId()).orElseThrow();
        assertEquals("final", reloaded.getContent());
        assertEquals(noteCategory.CUSTOMER_CONTACT, reloaded.getCategory());
        assertEquals(List.of("y"), reloaded.getTags(), "$addToSet must not duplicate tags");

        assertFalse(notes.updateContent(new ObjectId(), "nobody"));
        assertTrue(notes.deleteById(n.getId()));
        assertFalse(notes.deleteById(n.getId()));

        note(1L, 6L, noteCategory.GENERAL, "a");
        note(1L, 6L, noteCategory.GENERAL, "b");
        assertEquals(2, notes.deleteByAccountId(6L));
        assertEquals(0, notes.countByAccountId(6L));
    }

    @Test
    void schemaValidatorRejectsAnEmptyNote() {
        InvalidDocumentException e = assertThrows(InvalidDocumentException.class,
                () -> note(1L, 1L, noteCategory.GENERAL, ""));
        assertTrue(e.getMessage().contains("schema validation"));
        assertEquals(0, notes.countByAccountId(1L));
    }

    @Test
    void schemaValidatorRejectsDuplicateTags() {
        accountNote dup = new accountNote(1L, 1L, noteCategory.GENERAL, "dup tags", new ArrayList<>(List.of("t", "t")));
        assertThrows(InvalidDocumentException.class, () -> notes.insertNote(dup));
    }

    @Test
    void schemaValidatorRejectsAnUnknownCategoryWrittenOutsideTheApp() {
        Document bad = new Document("_id", new ObjectId())
                .append("employeeId", 1L).append("accountId", 1L)
                .append("category", "NOT_A_CATEGORY").append("content", "x")
                .append("timeCreated", new java.util.Date());
        assertThrows(com.mongodb.MongoWriteException.class,
                () -> env.mongoDatabase().getCollection(MongoCollections.ACCOUNT_NOTES).insertOne(bad));
    }

    @Test
    void invalidLimitsAreRejectedBeforeQuerying() {
        assertThrows(IllegalArgumentException.class, () -> notes.findByAccountId(1L, 0));
        assertThrows(IllegalArgumentException.class, () -> log.findByEmployeeId(1L, 501));
    }

    // ===================================================================== activity log

    @Test
    void activityLogEntriesRoundTripAndAreQueryable() throws InterruptedException {
        activityLogEntry first = log.insert(3L, logCategory.FROZEN);
        Thread.sleep(5);
        activityLogEntry second = log.insert(3L, logCategory.WIRE_TRANSFER);
        Thread.sleep(5);
        log.insert(4L, logCategory.FROZEN);

        activityLogEntry found = log.findById(first.getId()).orElseThrow();
        assertEquals(3L, found.getEmployeeId());
        assertEquals(logCategory.FROZEN, found.getLogCategory());

        assertEquals(List.of(second, first), log.findByEmployeeId(3L, 50));
        assertEquals(2, log.findByCategory(logCategory.FROZEN, 50).size());
    }

    @Test
    void activityLogTimeRangeIncludesStartAndExcludesEnd() {
        activityLogEntry entry = log.insert(8L, logCategory.NOTE_ADDED);
        Instant at = entry.getTimeCreated();

        assertEquals(List.of(entry), log.findByTimeRange(at, at.plusMillis(1), 50));
        assertTrue(log.findByTimeRange(at.minusSeconds(60), at, 50).isEmpty());
        assertEquals(List.of(entry), log.findByTimeRangeAndEmployee(8L, at.minusSeconds(1), at.plusSeconds(1), 50));
        assertTrue(log.findByTimeRangeAndEmployee(9L, at.minusSeconds(1), at.plusSeconds(1), 50).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> log.findByTimeRange(at, at, 50));
    }
}
