# Network Operations Center (`network-ops-center`)

PF4J plugin for Nadia providing a 3-pane **Network Operations Center (NOC)** workspace combining **Spring Discovery Server & Spring Boot Actuator monitoring (TilesFX)** with **Zero-Trust LAN discovery, 2D topology mapping, inventory auditing, diagnostics, and 2D network printer telemetry**.

## Workspace Layout

- **Left Panel (Draggable)**: Starts with the **Spring Discovery Server** panel (`+ Add Discovery Server`, multi-protocol discovery for Eureka, Consul, Spring Boot Admin, Nacos, Kubernetes, and Custom JSON, indented discovered server list with **Green / Yellow / Red** Actuator connectivity indicators).
- **Primary Center Display**:
  - **System Dashboard** *(new)*: TilesFX-powered Spring Boot Actuator telemetry dashboard (Health, System/Process CPU, JVM Memory, JVM Threads, Uptime, HTTP Requests, Disk Usage, Health Components, App Info/Endpoints) with a top server-switcher toolbar listing every discovered server.
  - **LAN Topology**: Interactive 2D LAN topology map and passive network event feed.
  - **Inventory & Security Audit**: Filterable device table, batch port audit, trust/nickname labeling, Wake-on-LAN, and CSV/Markdown export.
  - **Diagnostics Toolbox**: Port scan & banner grab, traceroute, DNS & WHOIS, Geo-IP, and Wake-on-LAN.
  - **Approved Networks**: Zero-Trust subnet authorization management.
- **Right Panel (Draggable)**: Initial **Operations Panel Placeholder** reserved for upcoming NOC widgets. Any panel on the Left or Right side can be dragged by its header (or moved via `⇄`) between the Left and Right docks.

## Bundled Staff Personas

- **Production Support Engineer** (`staff/Production Support Engineer/STAFF.md`)
- **Network Operations Engineer** (`staff/Network Operations Engineer/STAFF.md`)

## Agent Tools (`@NadiaTool`)

- **Spring Discovery & Actuator (`SpringDiscoveryTool`)**: `listSpringDiscoveryServers`, `discoverSpringServices`, `getSpringActuatorTelemetry`
- **LAN & Network Diagnostics (`NetworkTool`)**: `dnsLookup`, `dnsResolve`, `dnsReverseLookup`, `getNetworkTopology`, `traceRoute`, `getNodeDetails`, `scanPorts`, `grabBanner`, `getGeoLocation`, `whoisLookup`, `getMacAddress`, `getMacVendor`, `syncMacVendors`, `scanForPrinters`, `getPrinterLiveStats`, `checkNetworkApproval`, `approveCurrentNetwork`, `listApprovedNetworks`

## Persistence & Diagnostics

- Plugin data is stored in `~/.nadia/plugins/data/network-ops-center/` (`spring-discovery-servers.json`, `device-metadata.json`, approved networks, MAC vendors) so `system-export` and `system-import` include it automatically.
- Exposes `network_zero_trust` and `network_spring_discovery` probes via `NadiaDiagnosticExtension`.
