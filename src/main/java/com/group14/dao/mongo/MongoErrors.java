package com.group14.dao.mongo;

import java.util.function.Supplier;

import com.group14.exception.DataAccessException;
import com.group14.exception.DataStoreUnavailableException;
import com.group14.exception.DuplicateRecordException;
import com.group14.exception.InvalidDocumentException;
import com.mongodb.ErrorCategory;
import com.mongodb.MongoException;
import com.mongodb.MongoSocketException;
import com.mongodb.MongoTimeoutException;
import com.mongodb.MongoWriteException;

final class MongoErrors {

    // mongo error code for doc failed
    private static final int DOCUMENT_VALIDATION_FAILURE = 121;

    private MongoErrors() {
    }

    /**
     * @param operation 
     * @param call      
     */
    static <T> T run(String operation, Supplier<T> call) {
        try {
            return call.get();
        } catch (MongoWriteException e) {
            if (e.getError().getCode() == DOCUMENT_VALIDATION_FAILURE) {
                throw new InvalidDocumentException(operation + " failed schema validation", e);
            }
            if (e.getError().getCategory() == ErrorCategory.DUPLICATE_KEY) {
                throw new DuplicateRecordException(operation + " failed: duplicate key", e);
            }
            throw new DataAccessException(operation + " failed", e);
        } catch (MongoTimeoutException | MongoSocketException e) {
            throw new DataStoreUnavailableException(operation + " failed: MongoDB unreachable", e);
        } catch (MongoException e) {
            throw new DataAccessException(operation + " failed", e);
        }
    }

    //the limit limit :)
    static int checkLimit(int limit) {
        if (limit < 1 || limit > 500) {
            throw new IllegalArgumentException("limit must be between 1 and 500, was " + limit);
        }
        return limit;
    }
}
