package com.ktk.dukappservice.enums;

public enum AuditAction {
    /** Entity inserted (any JPA entity that isn't excluded in {@code AuditEntityListener}). */
    CREATE,
    /** Entity updated; details hold the changed fields with old and new values. */
    UPDATE,
    /** Entity deleted; details hold the deleted state. */
    DELETE,
    LOGIN,
    LOGIN_FAILED,
    LOGOUT,
    REGISTER,
    /** A user asked for their account and data to be deleted (an admin gets an e-mail). */
    ACCOUNT_DELETION_REQUEST,
    PASSWORD_CHANGE,
    PASSWORD_RESET,
    /** A new random password was e-mailed to the user. */
    PASSWORD_SEND,
    /** A one-time password reset link was e-mailed (details: who asked, if an admin). */
    PASSWORD_RESET_LINK,
    /** The roles assigned to a user changed. */
    ROLES_CHANGE,
    /** The permissions of a role changed. */
    ROLE_PERMISSIONS_CHANGE,
    /** An authenticated user was refused by a permission check. */
    ACCESS_DENIED,
    /** A member let a TV sign in with their account (QR code); the TV's own sign-in is a LOGIN with method "tv". */
    TV_SIGN_IN
}
