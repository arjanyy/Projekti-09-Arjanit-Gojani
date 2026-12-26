package edu.fakulteti.projekti09.serveri;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.regex.Pattern;

import static edu.fakulteti.projekti09.protokolli.Protocol.*;

final class Validation {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{2,63}");
    private static final long MAX_DATE = Instant.parse("9999-12-30T23:59:59Z").toEpochMilli();

    private Validation() {}

    static AppException invalid(String message) { return new AppException(Code.INVALID, message); }

    static long id(long id) {
        if (id <= 0) throw invalid("Identifikuesi duhet të jetë pozitiv.");
        return id;
    }

    static int offset(int offset) {
        if (offset < 0 || offset > Integer.MAX_VALUE - PAGE_SIZE) throw invalid("Faqja nuk është e vlefshme.");
        return offset;
    }

    static String username(String value) {
        if (value == null || !USERNAME.matcher(value).matches()) {
            throw invalid("Emri i përdoruesit duhet të ketë 3 deri në 64 shkronja ASCII, shifra, pika, viza ose nënviza.");
        }
        return value;
    }

    static String text(String value, int limit, boolean required) {
        if (value == null) throw invalid("Mungon një fushë teksti.");
        String trimmed = value.strip();
        if ((required && trimmed.isEmpty()) || trimmed.length() > limit
                || trimmed.codePoints().anyMatch(cp -> Character.isISOControl(cp) && cp != '\n' && cp != '\t' && cp != '\r')) {
            throw invalid("Plotëso fushat e detyrueshme dhe përdor deri në " + limit + " karaktere.");
        }
        return trimmed;
    }

    static String fileName(String value) {
        String name = text(value, 255, true);
        if (name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw invalid("Emri i skedarit nuk është i vlefshëm.");
        }
        return name;
    }

    static String password(String value) {
        if (value == null || value.isBlank() || value.length() < 10 || value.length() > 128) {
            throw invalid("Fjalëkalimi duhet të ketë 10 deri në 128 karaktere.");
        }
        return value;
    }

    static LocalDateTime date(long time) {
        if (time <= 0 || time > MAX_DATE) throw invalid("Data është jashtë intervalit të lejuar.");
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneOffset.UTC);
    }

    static <T> T required(T value) {
        if (value == null) throw new AppException(Code.INVALID);
        return value;
    }

    static <T extends Payload> T payload(Request request, Class<T> type) {
        if (!type.isInstance(request.payload())) throw new AppException(Code.INVALID);
        return type.cast(request.payload());
    }
}
