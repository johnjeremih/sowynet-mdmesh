/*
 * Copyright (C) 2026 the MDMesh contributors. Licensed under the Apache License, Version 2.0.
 */

package com.mdmesh.sowynetkiosk.rest;

import com.google.inject.Inject;
import com.google.inject.Singleton;
import com.google.inject.name.Named;
import com.hmdm.persistence.AgentEnrollmentTokenDAO;
import com.hmdm.persistence.UnsecureDAO;
import com.hmdm.persistence.domain.AgentEnrollmentToken;
import com.hmdm.persistence.domain.Application;
import com.hmdm.persistence.domain.ApplicationVersion;
import com.hmdm.persistence.domain.Configuration;
import com.hmdm.util.EnrollmentTokenLimits;
import org.json.JSONObject;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.ws.rs.Consumes;
import javax.ws.rs.POST;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Private service-to-service enrollment creator. Its public HTTP route is deliberately not a console API:
 * SeatTap supplies an opaque enrollment identifier and receives a short-lived Device Owner QR payload.
 */
@Singleton
@Path("/plugins/sowynet-kiosk/public")
public class SowynetKioskEnrollmentResource {

    static final String SERVICE_TOKEN_ENV = "SOWYNET_KIOSK_SERVICE_TOKEN";
    static final String CONFIGURATION_ID_ENV = "SOWYNET_KIOSK_CONFIGURATION_ID";
    static final String PORTAL_URL_ENV = "SOWYNET_KIOSK_PORTAL_URL";

    private AgentEnrollmentTokenDAO tokenDAO;
    private UnsecureDAO unsecureDAO;
    private String baseUrlForQrCode;

    /** Required by the JAX-RS/Swagger runtime. */
    public SowynetKioskEnrollmentResource() {
    }

    @Inject
    public SowynetKioskEnrollmentResource(AgentEnrollmentTokenDAO tokenDAO,
                                           UnsecureDAO unsecureDAO,
                                           @Named("base.url") String baseUrl) throws MalformedURLException {
        this.tokenDAO = tokenDAO;
        this.unsecureDAO = unsecureDAO;
        URL url = new URL(baseUrl);
        int port = url.getPort();
        this.baseUrlForQrCode = url.getProtocol() + "://" + url.getHost() + (port == -1 ? "" : ":" + port);
    }

    @POST
    @Path("/enrollments")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response createEnrollment(EnrollmentRequest request, @Context HttpHeaders headers) {
        String serviceToken = System.getenv(SERVICE_TOKEN_ENV);
        if (!hasExpectedBearer(headers == null ? null : headers.getHeaderString(HttpHeaders.AUTHORIZATION), serviceToken)) {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }
        if (request == null || !isOpaqueEnrollmentId(request.getEnrollmentId())) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        String enrollmentToken = stableEnrollmentToken(request.getEnrollmentId(), serviceToken);
        if (enrollmentToken == null) return Response.status(Response.Status.SERVICE_UNAVAILABLE).build();

        Configuration configuration = configuration();
        if (configuration == null) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).build();
        }
        ApplicationVersion appVersion = configuration.getMainAppId() == null
                ? null : unsecureDAO.findApplicationVersionById(configuration.getMainAppId());
        Application application = appVersion == null ? null : unsecureDAO.findApplicationById(appVersion.getApplicationId());
        if (appVersion == null || application == null || blank(application.getPkg()) || blank(appVersion.getUrl())
                || blank(appVersion.getApkHash()) || blank(configuration.getEventReceivingComponent())) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).build();
        }

        AgentEnrollmentToken token = tokenDAO.findByToken(enrollmentToken);
        if (token == null) {
            token = mintToken(configuration, enrollmentToken);
        } else if (!isLiveForConfiguration(token, configuration, System.currentTimeMillis())) {
            return Response.status(Response.Status.CONFLICT).build();
        }

        return Response.ok(new EnrollmentResponse(
                buildProvisioningPayload(configuration, application, appVersion, request.getEnrollmentId(), enrollmentToken),
                String.valueOf(configuration.getId()),
                Instant.ofEpochMilli(token.getExpiresAt()).toString()
        )).header("Cache-Control", "no-store").build();
    }

    private Configuration configuration() {
        try {
            String rawId = System.getenv(CONFIGURATION_ID_ENV);
            if (blank(rawId)) return null;
            return unsecureDAO.getConfigurationById(Integer.valueOf(rawId.trim()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private AgentEnrollmentToken mintToken(Configuration configuration, String enrollmentToken) {
        long now = System.currentTimeMillis();
        AgentEnrollmentToken token = new AgentEnrollmentToken();
        token.setToken(enrollmentToken);
        token.setCustomerId(configuration.getCustomerId());
        token.setConfigurationId(configuration.getId());
        token.setUsed(false);
        token.setMaxUses(1);
        token.setUseCount(0);
        token.setCreatedAt(now);
        token.setExpiresAt(now + EnrollmentTokenLimits.validMillis(null));
        tokenDAO.insert(token);
        return token;
    }

    private static boolean isLiveForConfiguration(AgentEnrollmentToken token, Configuration configuration, long now) {
        return token.getCustomerId() == configuration.getCustomerId()
                && configuration.getId().equals(token.getConfigurationId())
                && !token.isUsed()
                && token.getRevokedAt() == null
                && token.getExpiresAt() != null
                && token.getExpiresAt() > now;
    }

    private String buildProvisioningPayload(Configuration configuration, Application application,
                                            ApplicationVersion appVersion, String enrollmentId, String enrollmentToken) {
        Map<String, Object> extras = new LinkedHashMap<>();
        extras.put("com.mdmesh.ENROLL_TOKEN", enrollmentToken);
        extras.put("com.mdmesh.SERVER_URL", baseUrlForQrCode);
        extras.put("com.seattap.kiosk.ENROLLMENT_ID", enrollmentId);
        extras.put("com.seattap.kiosk.ENROLLMENT_TOKEN", enrollmentToken);
        extras.put("com.seattap.kiosk.PORTAL_URL", kioskPortalUrl());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME",
                application.getPkg() + "/" + configuration.getEventReceivingComponent());
        payload.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION", appVersion.getUrl().replace(" ", "%20"));
        payload.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_CHECKSUM", appVersion.getApkHash());
        payload.put("android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED", true);
        payload.put("android.app.extra.PROVISIONING_SKIP_ENCRYPTION", true);
        payload.put("android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE", extras);
        return new JSONObject(payload).toString();
    }

    private String kioskPortalUrl() {
        String configured = System.getenv(PORTAL_URL_ENV);
        if (blank(configured)) return "https://portal.sowynet.com";
        try {
            URL url = new URL(configured.trim());
            if (!"https".equalsIgnoreCase(url.getProtocol()) && !"http".equalsIgnoreCase(url.getProtocol())) return "https://portal.sowynet.com";
            return url.toString().replaceAll("/+$", "");
        } catch (MalformedURLException ignored) {
            return "https://portal.sowynet.com";
        }
    }

    static boolean hasExpectedBearer(String authorization, String expectedToken) {
        if (blank(authorization) || blank(expectedToken) || !authorization.startsWith("Bearer ")) return false;
        byte[] supplied = authorization.substring("Bearer ".length()).getBytes(StandardCharsets.UTF_8);
        byte[] expected = expectedToken.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(supplied, expected);
    }

    /** A retry for the same portal request returns the same single-use MDM token without storing a second mapping. */
    static String stableEnrollmentToken(String enrollmentId, String serviceToken) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(serviceToken.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(enrollmentId.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ignored) {
            return null;
        }
    }

    private static boolean isOpaqueEnrollmentId(String value) {
        return value != null && value.matches("kiosk_[a-zA-Z0-9-]{20,120}");
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    public static class EnrollmentRequest {
        private String enrollmentId;

        public EnrollmentRequest() {
        }

        public String getEnrollmentId() {
            return enrollmentId;
        }

        public void setEnrollmentId(String enrollmentId) {
            this.enrollmentId = enrollmentId;
        }
    }

    public static class EnrollmentResponse {
        private final String provisioningPayload;
        private final String configurationId;
        private final String expiresAt;

        public EnrollmentResponse(String provisioningPayload, String configurationId, String expiresAt) {
            this.provisioningPayload = provisioningPayload;
            this.configurationId = configurationId;
            this.expiresAt = expiresAt;
        }

        public String getProvisioningPayload() {
            return provisioningPayload;
        }

        public String getConfigurationId() {
            return configurationId;
        }

        public String getExpiresAt() {
            return expiresAt;
        }
    }
}
