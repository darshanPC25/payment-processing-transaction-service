package com.darshanpc.transactionservice.security;

import java.util.UUID;

/** The caller, as proven by a valid JWT. */
public record AuthenticatedUser(UUID accountId, String email) {
}
