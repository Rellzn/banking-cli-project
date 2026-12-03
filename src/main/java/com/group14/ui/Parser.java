package com.group14.ui;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Scanner;
import java.util.Set;
import java.util.regex.Pattern;

import com.group14.exception.InputClosedException;

public class Parser {
    public static final Pattern AMOUNT_FORMAT = Pattern.compile("(?:[0-9]{1,15}(?:\\.[0-9]{1,4})?|\\.[0-9]{1,4})");
    public static final Pattern OPTION_FORMAT = Pattern.compile("[0-9]{1,9}");
    /** An account or customer number: 1 to 18 digits, so it always fits in a long. */
    public static final Pattern ID_FORMAT = Pattern.compile("[0-9]{1,18}");
    /** A calendar date written YYYY-MM-DD. */
    public static final Pattern DATE_FORMAT = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    public static final int MAX_TAGS = 10;
    public static final int MAX_TAG_LENGTH = 30;

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    // ================================================================ input

    public static String readLine(String prompt, Scanner in) {
        System.out.print(prompt);
        System.out.flush();
        try {
            return in.nextLine();
        } catch (NoSuchElementException | IllegalStateException e) {
            throw new InputClosedException(); // end of input, or the scanner was closed
        }
    }

    /** A positive account or customer number, or empty if the text isn't one. */
    public static Optional<Long> parseId(String entry) {
        if (!ID_FORMAT.matcher(entry).matches()) {
            return Optional.empty();
        }
        long id = Long.parseLong(entry);
        return id > 0 ? Optional.of(id) : Optional.empty();
    }

    /** A real calendar date written YYYY-MM-DD (so 2026-02-30 is rejected), or empty. */
    public static Optional<LocalDate> parseDate(String entry) {
        if (!DATE_FORMAT.matcher(entry).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(entry));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
    }

    /**
     * Splits comma-separated tags: trimmed, blanks dropped, duplicates removed (the notes
     * collection requires unique tags).
     */
    public static List<String> parseTags(String entry) {
        Set<String> tags = new LinkedHashSet<>();
        for (String part : entry.split(",")) {
            String tag = part.strip();
            if (tag.isEmpty()) {
                continue;
            }
            if (tag.length() > MAX_TAG_LENGTH) {
                throw new IllegalArgumentException("Each tag must be " + MAX_TAG_LENGTH + " characters or fewer.");
            }
            tags.add(tag);
        }
        if (tags.size() > MAX_TAGS) {
            throw new IllegalArgumentException("Please use at most " + MAX_TAGS + " tags.");
        }
        return new ArrayList<>(tags);
    }

    // ================================================================ dates (system time zone)

    /** Midnight at the start of the given day. */
    public static OffsetDateTime startOfDay(LocalDate date) {
        return date.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime();
    }

    public static Instant startOfDayInstant(LocalDate date) {
        return date.atStartOfDay(ZoneId.systemDefault()).toInstant();
    }

    // ================================================================ output

    public static String formatMoney(BigDecimal amount) {
        BigDecimal value = amount.stripTrailingZeros();
        if (value.scale() < 2) {
            value = value.setScale(2);
        }
        return value.toPlainString();
    }

    public static String formatTime(OffsetDateTime time) {
        return time == null ? "-" : time.atZoneSameInstant(ZoneId.systemDefault()).format(DATE_TIME);
    }

    public static String formatTime(Instant time) {
        return time == null ? "-" : time.atZone(ZoneId.systemDefault()).format(DATE_TIME);
    }

    
    public static String printable(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> out.appendCodePoint(Character.isISOControl(cp) ? ' ' : cp));
        return out.toString();
    }
}