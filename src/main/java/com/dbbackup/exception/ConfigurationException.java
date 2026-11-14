package com.dbbackup.exception;

/**
 * Thrown by configuration Builders when a mandatory field is missing or a
 * value is out of range. Unchecked: an invalid config is a caller bug.
 */
public class ConfigurationException extends IllegalArgumentException {

    public ConfigurationException(String message) {
        super(message);
    }
}
