package com.github.ozanaaslan.ts3jbridge.api.client;

import com.github.ozanaaslan.ts3jbridge.api.sdk.TeamSpeakException;
import com.github.ozanaaslan.ts3jbridge.api.sdk.Ts3Errors;

/** Why an {@link Action} did not work. */
public final class ActionException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String action;
    private final String reason;
    private final int errorCode;
    private final String missingPermission;

    public ActionException(String action, String reason) {
        this(action, reason, 0, "");
    }

    ActionException(String action, String reason, int errorCode, String missingPermission) {
        super("Could not " + action + ": " + reason + (missingPermission.isEmpty() ? "" : " (" + missingPermission + ")"));
        this.action = action;
        this.reason = reason;
        this.errorCode = errorCode;
        this.missingPermission = missingPermission;
    }

    static ActionException from(String action, Throwable t) {
        if (t instanceof java.util.concurrent.CompletionException && t.getCause() != null) {
            return from(action, t.getCause());
        }
        if (t instanceof ActionException e) {
            return e;
        }
        ActionException e = new ActionException(action, t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage(),
                t instanceof TeamSpeakException ts ? ts.errorCode() : 0, "");
        e.initCause(t);
        return e;
    }

    /** What was tried, e.g. "kick from server". */
    public String action() {
        return action;
    }

    /** The answer in words, e.g. "insufficient client permissions". */
    public String reason() {
        return reason;
    }

    /** One of the {@link Ts3Errors} constants, or 0 if the problem did not come from TeamSpeak. */
    public int errorCode() {
        return errorCode;
    }

    /** Whether you lack a permission. */
    public boolean isPermissionProblem() {
        return errorCode == Ts3Errors.ERROR_permissions_client_insufficient || errorCode == Ts3Errors.ERROR_permissions_insufficient_group_power
                || errorCode == Ts3Errors.ERROR_permissions_insufficient_permission_power;
    }

    /** The name of the permission you lack, e.g. {@code i_client_kick_from_server_power}; empty if unknown. */
    public String missingPermission() {
        return missingPermission;
    }
}
