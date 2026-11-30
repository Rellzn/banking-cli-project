package com.group14.dao.mongo;

import java.util.List;
import java.util.Optional;

import org.bson.types.ObjectId;

import com.group14.model.mongo.accountNote;
import com.group14.model.mongo.noteCategory;

public interface accountNoteDao {

    //create
    accountNote insertNote(accountNote note);

    //read
    Optional<accountNote> findById(ObjectId id);
    List<accountNote> findByAccountId(long accountId, int limit);
    List<accountNote> findByAccountIdandCategory(long accountId, noteCategory category, int limit);
    List<accountNote> findByEmployeeId(long employeeId, int limit);
    List<accountNote> findByTag(String tag, int limit);
    long countByAccountId(long accountId);

    //update
    boolean updateContent(ObjectId id, String content);
    boolean updateCategory(ObjectId id, noteCategory category);
    boolean addTag(ObjectId id, String tag);
    boolean removeTag(ObjectId id, String tag);

    //delete specific notes
    boolean deleteById(ObjectId id);
    //removes all notes for an account
    long deleteByAccountId(long accountId);
}
