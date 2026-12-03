package com.group14.service;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import com.group14.dao.banking.AccountDao;
import com.group14.dao.mongo.accountNoteDao;
import com.group14.dao.mongo.activityLogEntryDao;
import com.group14.exception.DataAccessException;
import com.group14.exception.NotFoundException;
import com.group14.exception.ValidationException;
import com.group14.model.mongo.accountNote;
import com.group14.model.mongo.activityLogEntry;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;

public class ActivityService {

    private static final Logger LOG = Logger.getLogger(ActivityService.class.getName());
    private static final int MAX_NOTE_LENGTH = 2000;

    private final accountNoteDao notes;
    private final activityLogEntryDao activityLog;
    private final AccountDao accounts;

    public ActivityService(accountNoteDao notes, activityLogEntryDao activityLog, AccountDao accounts) {
        this.notes = notes;
        this.activityLog = activityLog;
        this.accounts = accounts;
    }

    public accountNote addNote(Session session, long accountId, noteCategory category,
                               String content, List<String> tags) {
        Session.requireEmployee(session);
        accounts.findById(accountId)
                .orElseThrow(() -> NotFoundException.of("Account", accountId));
        if (category == null) {
            throw new ValidationException("Please choose a note category");
        }
        String text = requireNoteText(content);

        accountNote saved = notes.insertNote(
                new accountNote(session.personId(), accountId, category, text, tags));
        logQuietly(session, logCategory.NOTE_ADDED);
        return saved;
    }

    public List<accountNote> getNotes(Session session, long accountId, int limit) {
        Session.requireEmployee(session);
        return notes.findByAccountId(accountId, limit);
    }

    public accountNote getAccountStatusNote(Session session, long accountId) {
        Session.requireCustomer(session);
        return notes.findByAccountIdandCategory(accountId, noteCategory.ACCOUNT_STATUS, 1).stream()
                .findFirst()
                .orElseThrow();
    }

    public List<activityLogEntry> getMyActivity(Session session, int limit) {
        Session.requireEmployee(session);
        return activityLog.findByEmployeeId(session.personId(), limit);
    }

    //called elsewhere, records an action on an account and optionally saves a note with the reason
    void recordAction(Session session, long accountId, logCategory action,
                      noteCategory noteType, String reason) {
        try {
            if (reason != null && !reason.isBlank()) {
                notes.insertNote(new accountNote(session.personId(), accountId, noteType,
                        reason.trim(), List.of(action.name())));
            }
        } catch (DataAccessException e) {
            LOG.log(Level.WARNING, "Could not save note for " + action + " on account " + accountId, e);
        }
        logQuietly(session, action);
    }

    // helper methods

    private void logQuietly(Session session, logCategory action) {
        try {
            activityLog.insert(session.personId(), action);
        } catch (DataAccessException e) {
            LOG.log(Level.WARNING, "Could not write activity log entry " + action
                    + " for employee " + session.personId(), e);
        }
    }

    static String requireNoteText(String content) {
        if (content == null || content.isBlank()) {
            throw new ValidationException("Note cannot be empty");
        }
        String trimmed = content.trim();
        if (trimmed.length() > MAX_NOTE_LENGTH) {
            throw new ValidationException("Note must be at most " + MAX_NOTE_LENGTH + " characters");
        }
        return trimmed;
    }
}