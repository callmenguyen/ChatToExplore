package com.chattoexplore.web.figures;

/** Client sent an invalid parameter; maps to HTTP 400 with no data. */
public class BadRequestException extends RuntimeException {
    public BadRequestException(String message) {
        super(message);
    }
}
