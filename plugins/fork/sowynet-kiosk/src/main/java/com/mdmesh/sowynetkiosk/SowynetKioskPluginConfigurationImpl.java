/*
 * Copyright (C) 2026 the MDMesh contributors. Licensed under the Apache License, Version 2.0.
 */

package com.mdmesh.sowynetkiosk;

import com.google.inject.Module;
import com.hmdm.plugin.PluginConfiguration;
import com.mdmesh.sowynetkiosk.guice.SowynetKioskRestModule;

import javax.servlet.ServletContext;
import java.util.Collections;
import java.util.List;

/** Plugin entry point for SeatTap's server-to-server kiosk enrollment boundary. */
public class SowynetKioskPluginConfigurationImpl implements PluginConfiguration {

    public static final String PLUGIN_ID = "sowynet-kiosk";

    public SowynetKioskPluginConfigurationImpl() {
    }

    @Override
    public String getPluginId() {
        return PLUGIN_ID;
    }

    @Override
    public String getRootPackage() {
        return "com.mdmesh.sowynetkiosk";
    }

    @Override
    public List<Module> getPluginModules(ServletContext context) {
        return Collections.<Module>singletonList(new SowynetKioskRestModule());
    }
}
