package edu.fakulteti.projekti09.serveri;

import edu.fakulteti.projekti09.protokolli.Protocol.Code;

final class AppException extends RuntimeException {
    private final Code code;

    AppException(Code code) { this(code, code.toString()); }

    AppException(Code code, String message) {
        super(message);
        this.code = code;
    }

    Code code() { return code; }
}
