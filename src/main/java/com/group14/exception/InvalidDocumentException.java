package com.group14.exception;

public class InvalidDocumentException extends DataAccessException{

    public InvalidDocumentException(String message, Throwable cause){
        super(message, cause);
    }

}
