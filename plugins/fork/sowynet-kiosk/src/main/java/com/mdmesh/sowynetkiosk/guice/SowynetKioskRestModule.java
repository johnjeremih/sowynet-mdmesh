/*
 * Copyright (C) 2026 the MDMesh contributors. Licensed under the Apache License, Version 2.0.
 */

package com.mdmesh.sowynetkiosk.guice;

import com.google.inject.servlet.ServletModule;
import com.hmdm.rest.filter.PublicIPFilter;
import com.mdmesh.sowynetkiosk.rest.SowynetKioskEnrollmentResource;

import java.util.Collections;
import java.util.List;

/** Guice bindings for the intentionally small public SeatTap adapter. */
public class SowynetKioskRestModule extends ServletModule {

    private static final List<String> PUBLIC_RESOURCES = Collections.singletonList(
            "/rest/plugins/sowynet-kiosk/public/*"
    );

    @Override
    protected void configureServlets() {
        // The route is self-authenticated with a service secret; this filter retains MDMesh's public-route policy.
        this.filter(PUBLIC_RESOURCES).through(PublicIPFilter.class);
        this.bind(SowynetKioskEnrollmentResource.class);
    }
}
