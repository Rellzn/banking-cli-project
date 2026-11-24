package com.group14.exception;

public class DataStoreUnavailableException extends DataAccessException{

    public DataStoreUnavailableException(String message, Throwable cause){
        super(message, cause);
    }

}
