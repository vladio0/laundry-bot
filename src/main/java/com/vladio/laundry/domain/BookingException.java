package com.vladio.laundry.domain;

/** A rule violation whose message is safe to show to the user (Ukrainian). */
public class BookingException extends RuntimeException {
    public BookingException(String message) {
        super(message);
    }
}
