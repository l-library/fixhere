package com.fixhere.identity;

import java.util.UUID;

/** Minimal candidate shown to an area admin; not an assignment permit. */
public record TechnicianOption(UUID id, String displayName) {}
