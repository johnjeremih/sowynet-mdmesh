/*
 * Copyright (C) 2026 the MDMesh contributors. Licensed under the Apache License, Version 2.0.
 */

package com.mdmesh.sowynetkiosk.rest;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/** Unit coverage for the adapter's service authentication and retry token derivation. */
public class SowynetKioskEnrollmentResourceTest {

    @Test
    public void derivesTheSameTokenForAnEnrollmentRetry() {
        String enrollmentId = "kiosk_12345678-1234-4234-8234-123456789abc";
        String first = SowynetKioskEnrollmentResource.stableEnrollmentToken(enrollmentId, "service-secret-value");
        String retry = SowynetKioskEnrollmentResource.stableEnrollmentToken(enrollmentId, "service-secret-value");

        assertEquals(first, retry);
        assertNotEquals(first, SowynetKioskEnrollmentResource.stableEnrollmentToken(enrollmentId, "different-secret-value"));
        assertFalse(first.contains(enrollmentId));
    }

    @Test
    public void acceptsOnlyTheExpectedBearerValue() {
        assertTrue(SowynetKioskEnrollmentResource.hasExpectedBearer("Bearer service-secret", "service-secret"));
        assertFalse(SowynetKioskEnrollmentResource.hasExpectedBearer("Bearer another-secret", "service-secret"));
        assertFalse(SowynetKioskEnrollmentResource.hasExpectedBearer("Basic service-secret", "service-secret"));
        assertFalse(SowynetKioskEnrollmentResource.hasExpectedBearer(null, "service-secret"));
    }
}
