package com.freshmilk.dairy;

/** A mistake the person can fix. The message is shown on the screen. */
public class UserError extends RuntimeException {
    public UserError(String message) { super(message, null, false, false); }
}
