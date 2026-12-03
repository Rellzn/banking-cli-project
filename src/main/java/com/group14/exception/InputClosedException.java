package com.group14.exception;

public class InputClosedException extends RuntimeException {
    public InputClosedException() {
        super("Input closed");
    }
}