# Sowynet integration boundary

This repository is the Sowynet fork of [MDMesh](https://github.com/MDMesh-app/MDMesh).
It remains a device-management product first. Sowynet business workflows are
owned by the Sowynet Portal and Workspace App, not copied into the MDMesh
database or server core.

## Ownership

MDMesh owns the device plane:

- Android Device Owner enrollment and the factory-reset QR flow.
- Kiosk policy, app installation, agent updates and rollback.
- Device configuration, check-ins, telemetry and remote actions.
- Device-management credentials and signed agent/server releases.

Sowynet owns the business plane:

- Canonical workspace identity, membership and authorization.
- Restaurant content, menus, advertising, ordering and payments.
- The kiosk-to-workspace association and the operator experience.
- Workspace-level audit records and business reporting.

The two planes communicate through a server-side adapter. They do not share a
database, and the Sowynet Portal must not read or write MDMesh PostgreSQL
tables directly.

## Enrollment flow

The intended first-boot flow is:

1. An authorized workspace operator opens Kiosk Devices in Sowynet.
2. The Sowynet portal asks the `sowynet-kiosk` MDMesh fork plugin to mint a
   one-time Device Owner token for the fixed SeatTap kiosk configuration. It
   combines that payload with the setup Wi-Fi details on the server.
3. The browser renders the combined Android provisioning QR for the operator.
4. A factory-reset tablet scans the QR, becomes an MDMesh Device Owner and
   checks in.
5. MDMesh reports the device identifier and enrollment state to the adapter;
   Sowynet records only the non-secret association and status.

The Wi-Fi password and bearer/enrollment values are secrets. They must never be
written to workspace records, logs, analytics, or error messages. The combined
QR payload is transient and is returned only for the explicit render/download
operation.

## Kiosk enrollment adapter

`POST /rest/plugins/sowynet-kiosk/public/enrollments` is a server-to-server
adapter for the Sowynet portal; it is not an owner-facing MDMesh console API.
It accepts only an opaque SeatTap enrollment identifier and a Bearer service
secret, then returns a short-lived Device Owner provisioning payload. It never
receives workspace Wi-Fi credentials or a business owner's identity.
The opaque enrollment identifier makes a portal retry idempotent: while its
single-use token is still live, MDMesh returns the same provisioning token
rather than minting another one.

The MDMesh runtime requires these environment variables before the adapter is
enabled:

- `SOWYNET_KIOSK_SERVICE_TOKEN`: high-entropy secret shared only with the
  SeatTap portal server;
- `SOWYNET_KIOSK_CONFIGURATION_ID`: numeric MDMesh configuration containing
  the SeatTap kiosk app and Device Owner policy.

The SeatTap portal uses `MDMESH_SOWYNET_SERVICE_TOKEN` and may override the
endpoint through `MDMESH_SOWYNET_ENROLLMENT_ENDPOINT`. The browser receives no
MDMesh service credential or configuration identifier. Every QR response is
`no-store` and should be cleared immediately after setup.

## Kiosk application boundary

The restaurant kiosk application is a separately signed Android app. MDMesh
installs and protects it; the app owns the guest experience:

- menu and advertising playback;
- ordering and future games;
- the Stripe Terminal payment handoff;
- local hardware integration such as the ESP32 indicator.

MDMesh should not receive Stripe secrets, orders, menu content, or game state.
Those remain in the Sowynet application and its workspace-scoped services.

## Fork extension strategy

MDMesh provides stable extension locations so upstream merges remain manageable:

- `web/src/extensions/sowynet-kiosk/` for device-console pages, tabs or
  configuration sections;
- `plugins/fork/sowynet-kiosk/` for narrowly scoped server behavior.

Use the same lowercase kebab-case identifier in both locations. Prefer an
extension over editing MDMesh core. Any change to the agent/server protocol
must remain additive for `/agent/v1`, as required by the upstream contract and
its ADRs.

The first integration should stay narrow: device identity, enrollment state,
configuration references and bounded commands. Workspace business data belongs
behind the Sowynet adapter instead of becoming a second source of truth in this
fork.

## Repository workflow

This fork keeps the standard remotes:

- `origin` — `johnjeremih/sowynet-mdmesh`, the distributable Sowynet fork;
- `upstream` — `MDMesh-app/MDMesh`, the source project.

Keep `main` aligned with the upstream release baseline. Develop Sowynet work on
`sowynet/*` branches and merge focused changes through pull requests. Before a
fork release, review upstream changes, run the affected plane's tests and
preserve MDMesh's signed-release and rollback requirements.

## License and attribution

This fork remains under Apache-2.0. Keep [LICENSE](../LICENSE),
[NOTICE](../NOTICE), retained upstream headers and third-party license records
with every distribution. Do not copy proprietary Headwind commercial code or
features into this repository; use only the Apache-2.0 code and documented
interfaces available here.

## Current baseline and non-goals

The fork starts from MDMesh `v0.6.0`. This foundation branch changes
documentation only; it does not claim a live MDMesh deployment, a live Android
enrollment, a Stripe integration or a production release. Those require a
separate endpoint/credential setup, a test tablet and the corresponding
verification evidence.
