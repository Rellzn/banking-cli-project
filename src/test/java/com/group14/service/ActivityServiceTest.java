package com.group14.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.group14.dao.banking.AccountDao;
import com.group14.dao.mongo.accountNoteDao;
import com.group14.dao.mongo.activityLogEntryDao;
import com.group14.exception.DataAccessException;
import com.group14.exception.NotFoundException;
import com.group14.exception.UnauthorizedException;
import com.group14.exception.ValidationException;
import com.group14.model.Account;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.enums.Role;
import com.group14.model.mongo.accountNote;
import com.group14.model.mongo.activityLogEntry;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;

@ExtendWith(MockitoExtension.class)
class ActivityServiceTest {

    private static final long EMPLOYEE_ID = 900L;
    private static final Session EMPLOYEE = new Session(EMPLOYEE_ID, "emp", "Em Ployee", Role.EMPLOYEE);
    private static final Session CUSTOMER = new Session(1L, "cust", "Cus Tomer", Role.USER);

    @Mock accountNoteDao notes;
    @Mock activityLogEntryDao activityLog;
    @Mock AccountDao accounts;

    private ActivityService service;

    @BeforeEach
    void setUp() {
        service = new ActivityService(notes, activityLog, accounts);
    }

    private void accountExists(long id) {
        when(accounts.findById(id)).thenReturn(Optional.of(
                new Account(id, BigDecimal.ONE, AccountType.CHECKING, AccountStatus.ACTIVE, null, null)));
    }

    @Nested
    class AddNote {
        @Test
        void savesTrimmedNoteAndLogsAction() {
            accountExists(10L);
            when(notes.insertNote(any())).thenAnswer(inv -> inv.getArgument(0));

            accountNote saved = service.addNote(EMPLOYEE, 10L, noteCategory.COMPLAINT,
                    "  called about fees  ", List.of("fees"));

            assertEquals(EMPLOYEE_ID, saved.getEmployeeId());
            assertEquals(10L, saved.getAccountId());
            assertEquals(noteCategory.COMPLAINT, saved.getCategory());
            assertEquals("called about fees", saved.getContent());
            assertEquals(List.of("fees"), saved.getTags());
            verify(activityLog).insert(EMPLOYEE_ID, logCategory.NOTE_ADDED);
        }

        @Test
        void requiresEmployee() {
            assertThrows(UnauthorizedException.class,
                    () -> service.addNote(CUSTOMER, 10L, noteCategory.GENERAL, "x", null));
            verifyNoInteractions(accounts, notes, activityLog);
        }

        @Test
        void requiresExistingAccount() {
            when(accounts.findById(10L)).thenReturn(Optional.empty());
            assertThrows(NotFoundException.class,
                    () -> service.addNote(EMPLOYEE, 10L, noteCategory.GENERAL, "x", null));
            verifyNoInteractions(notes, activityLog);
        }

        @Test
        void requiresCategory() {
            accountExists(10L);
            assertThrows(ValidationException.class, () -> service.addNote(EMPLOYEE, 10L, null, "x", null));
            verifyNoInteractions(notes);
        }

        @Test
        void requiresNonBlankContent() {
            accountExists(10L);
            assertThrows(ValidationException.class,
                    () -> service.addNote(EMPLOYEE, 10L, noteCategory.GENERAL, "   ", null));
            verifyNoInteractions(notes);
        }

        @Test
        void logFailureDoesNotFailTheNote() {
            accountExists(10L);
            when(notes.insertNote(any())).thenAnswer(inv -> inv.getArgument(0));
            when(activityLog.insert(anyLong(), any())).thenThrow(new DataAccessException("mongo down"));

            assertDoesNotThrow(() -> service.addNote(EMPLOYEE, 10L, noteCategory.GENERAL, "ok", null));
        }
    }

    @Nested
    class Reads {
        @Test
        void getNotesDelegatesToDao() {
            List<accountNote> list = List.of(new accountNote());
            when(notes.findByAccountId(10L, 25)).thenReturn(list);
            assertSame(list, service.getNotes(EMPLOYEE, 10L, 25));
        }

        @Test
        void getMyActivityUsesSessionEmployeeId() {
            List<activityLogEntry> list = List.of(new activityLogEntry());
            when(activityLog.findByEmployeeId(EMPLOYEE_ID, 5)).thenReturn(list);
            assertSame(list, service.getMyActivity(EMPLOYEE, 5));
        }

        @Test
        void readsRequireEmployee() {
            assertThrows(UnauthorizedException.class, () -> service.getNotes(CUSTOMER, 10L, 5));
            assertThrows(UnauthorizedException.class, () -> service.getMyActivity(CUSTOMER, 5));
        }
    }

    @Nested
    class RecordAction {
        @Test
        void savesReasonAsTaggedNoteAndLogs() {
            service.recordAction(EMPLOYEE, 10L, logCategory.FROZEN, noteCategory.ACCOUNT_STATUS, " fraud ");

            ArgumentCaptor<accountNote> note = ArgumentCaptor.forClass(accountNote.class);
            verify(notes).insertNote(note.capture());
            assertEquals("fraud", note.getValue().getContent());
            assertEquals(noteCategory.ACCOUNT_STATUS, note.getValue().getCategory());
            assertEquals(List.of("FROZEN"), note.getValue().getTags());
            verify(activityLog).insert(EMPLOYEE_ID, logCategory.FROZEN);
        }

        @Test
        void blankReasonOnlyLogs() {
            service.recordAction(EMPLOYEE, 10L, logCategory.WIRE_TRANSFER, noteCategory.GENERAL, null);
            verify(notes, never()).insertNote(any());
            verify(activityLog).insert(EMPLOYEE_ID, logCategory.WIRE_TRANSFER);
        }

        @Test
        void noteFailureStillLogs() {
            when(notes.insertNote(any())).thenThrow(new DataAccessException("mongo down"));
            assertDoesNotThrow(() -> service.recordAction(EMPLOYEE, 10L, logCategory.FROZEN,
                    noteCategory.ACCOUNT_STATUS, "reason"));
            verify(activityLog).insert(EMPLOYEE_ID, logCategory.FROZEN);
        }
    }

    @Nested
    class RequireNoteText {
        @Test
        void trimsText() {
            assertEquals("hello", ActivityService.requireNoteText("  hello "));
        }

        @Test
        void rejectsBlankOrNull() {
            assertThrows(ValidationException.class, () -> ActivityService.requireNoteText(null));
            assertThrows(ValidationException.class, () -> ActivityService.requireNoteText(" "));
        }

        @Test
        void enforcesMaxLength() {
            assertDoesNotThrow(() -> ActivityService.requireNoteText("x".repeat(2000)));
            assertThrows(ValidationException.class, () -> ActivityService.requireNoteText("x".repeat(2001)));
        }
    }
}
