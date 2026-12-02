package com.group14.dao.mongo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;

import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.group14.exception.DataAccessException;
import com.group14.exception.DataStoreUnavailableException;
import com.group14.exception.DuplicateRecordException;
import com.group14.exception.InvalidDocumentException;
import com.mongodb.MongoException;
import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import com.mongodb.MongoWriteException;
import com.mongodb.ServerAddress;
import com.mongodb.WriteError;

class MongoErrorsTest {

    private static MongoWriteException writeError(int code) {
        return new MongoWriteException(new WriteError(code, "err", new BsonDocument()),
                new ServerAddress(), Collections.emptySet());
    }

    @Test
    void returnsResultWhenCallSucceeds() {
        assertEquals("ok", MongoErrors.run("op", () -> "ok"));
    }

    @Test
    void documentValidationFailure() {
        assertThrows(InvalidDocumentException.class,
                () -> MongoErrors.run("insert note", () -> { throw writeError(121); }));
    }

    @Test
    void duplicateKey() {
        assertThrows(DuplicateRecordException.class,
                () -> MongoErrors.run("insert note", () -> { throw writeError(11000); }));
    }

    @Test
    void otherWriteErrorIsDataAccess() {
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> MongoErrors.run("insert note", () -> { throw writeError(2); }));
        assertEquals(DataAccessException.class, e.getClass());
        assertEquals("insert note failed", e.getMessage());
    }

    @Test
    void timeoutIsUnavailable() {
        assertThrows(DataStoreUnavailableException.class,
                () -> MongoErrors.run("op", () -> { throw new MongoTimeoutException("timed out"); }));
    }

    @Test
    void socketErrorIsUnavailable() {
        assertThrows(DataStoreUnavailableException.class,
                () -> MongoErrors.run("op", () -> { throw new MongoSocketException("closed", new ServerAddress()); }));
    }

    @Test
    void genericMongoErrorIsDataAccess() {
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> MongoErrors.run("op", () -> { throw new MongoException("bad"); }));
        assertEquals(DataAccessException.class, e.getClass());
    }

    @Test
    void nonMongoExceptionsPassThrough() {
        assertThrows(IllegalStateException.class,
                () -> MongoErrors.run("op", () -> { throw new IllegalStateException(); }));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 50, 500})
    void checkLimitAcceptsValidRange(int limit) {
        assertEquals(limit, MongoErrors.checkLimit(limit));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 501})
    void checkLimitRejectsOutOfRange(int limit) {
        assertThrows(IllegalArgumentException.class, () -> MongoErrors.checkLimit(limit));
    }
}
