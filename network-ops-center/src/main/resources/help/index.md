# Network Operations Center (NOC)

Comprehensive Network Operations Center (NOC) plugin for N.A.D.I.A., providing Spring Discovery & Actuator monitoring (TilesFX), Docker CLI container monitoring & Compose deployment, Zero-Trust LAN discovery & 2D topology mapping, Cyber Threat & Internet Outage Watch, and bundled specialist staff personas.

![Network Ops Center Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `network-ops-center`
- **Category**: Operations & Monitoring
- **Bundled Specialist Staff**:
  - **Network Operations Engineer**: Handles LAN/WAN diagnostics, Docker container updates, Compose failure analysis, Cyber Threat Briefings, and Internet Outage Investigations.
  - **Production Support Engineer**: Default responder for NOC Staff Event Triggers (`system_data_review`, `wan_outage_detected`, system additions, user actions, and Docker deployments).
- **Zero-Trust LAN Discovery & Topology**: Automatically scans the local network on open (Nmap/ARP/mDNS/SSDP), runs traceroutes to all Spring Discovery Servers and managed servers, and renders an interactive 2D LAN Topology Graph.
- **Spring & Docker Telemetry**: Connects to Eureka / Consul / Spring Discovery servers, direct Spring Boot Actuator endpoints, and local Docker CLI containers with Green/Yellow/Red health indicators.
- **Cyber Threat & Internet Outage Intelligence**: Integrates CISA KEV, NIST NVD, EuRepoC, Cloudflare Radar (L7/BGP/Outages), GDELT, AbuseIPDB, OTX, and URLhaus, plotting geolocated incidents directly on the World Map.

## 2. Using With AI & Example Chat Prompts

You can interact with **Network Operations Center** directly from any **Chat** tab by selecting **Network Operations Engineer** (for LAN/WAN diagnostics, Docker management, Cyber Threat Briefings, and Internet Outage Investigations) or **Production Support Engineer** (for Spring Boot Actuator triage and `system_data_review` incident analysis).

### Example Chat Prompts

- **Cyber Threat Briefing against your stack**:
  > *"Run a Cyber Threat Briefing using CISA KEV, NVD, and Cloudflare Radar, cross-reference CVEs against my monitored Spring Boot and Docker containers, and plot geolocated threats on the World Map."*
- **Internet Outage & BGP Investigation**:
  > *"Investigate whether there is an active Internet outage or BGP hijack affecting US / AS7922 using Cloudflare Radar and GDELT, and flag affected regions on the World Map."*
- **Docker Container & Update Audit**:
  > *"List all local Docker containers, tell me which ones have newer images available, and check for any unhealthy or restarting containers."*
- **IOC Reputation Triage**:
  > *"Check the IOC reputation of `185.220.101.1` across AbuseIPDB, OTX, and URLhaus, give me a Clean/Suspicious/Malicious verdict, and plot it on the World Map if malicious."*
- **Spring Boot & LAN Diagnostics**:
  > *"Review the latest monitored systems snapshot and flag any Spring Boot service with degraded Actuator health, high JVM memory, or unreachable discovery endpoints."*

## 3. How to Use All Provided UI Interfaces

### Three-Pane Draggable NOC Workspace (`View → Network Ops Center`)

- **Left Dockable Panel — Monitored Systems**:
  - Click **+ Discovery Server** to connect to Eureka or other Spring Discovery servers (with optional Actuator authentication).
  - Click **+ Direct Server** to add a standalone Spring Boot Actuator endpoint directly.
  - Local Docker containers are discovered automatically via the Docker CLI.
  - **Status LEDs**: 🟢 Green (Actuator/Docker healthy), 🟡 Yellow (IP reachable, Actuator unavailable), 🔴 Red (host unreachable).
  - **Right-Click Context Menus**:
    - *Discovery Servers*: Edit configuration, Refresh, or Remove.
    - *Spring Boot Servers*: Dynamically discovers and invokes available Actuator GET/POST endpoints.
    - *Docker Containers*: Start, Stop, Pause, Unpause, or Delete (with confirmation).
- **Center Primary Display**:
  - **System Dashboard (TilesFX)**: Displays live JVM, CPU, memory, HTTP, health, Docker stats, and **Security Posture** tiles. Includes a top server-switcher toolbar and **Start/Stop** 5-second auto-cycling controls.
  - **LAN Inventory & Zero-Trust Approval**, **2D LAN Topology Graph**, **Diagnostics Toolbox** (including **🛡 IOC Reputation**), and **2D Printer Telemetry** tabs.
- **Right Dockable Panel (Draggable Left ↔ Right)**:
  - **Docker Deployment**: Drag and drop a `docker-compose.yml` file to deploy services, watch live container startup, copy errors, and receive automatic error review from the *Network Operations Engineer*.
  - **Threat & Outage Watch**: Run one-click **🛡 Cyber Threat Briefing**, **🌍 Outage** investigation (by Country ISO-2 or ASN), or **🔍 IOC** reputation check. Results render in formatted Markdown with **🗺 Map**, **📋 Copy**, and **🗑 Clear** controls.

## 3. Events & Cron Jobs

### Registered Staff Events & Default Triggers (Default Staff: *Production Support Engineer*)

| Event ID | Default Trigger | When It Fires |
| --- | --- | --- |
| `system_added` | NOC: Monitored System Added | When a Discovery Server, Direct Actuator server, or Docker container is added to Monitored Systems. |
| `system_action` | NOC: User System Action | When the user invokes a right-click action, Actuator endpoint, or Threat/Outage check. |
| `docker_deployment_started` | NOC: Docker Compose Deployment Started | When a `docker-compose` stack is launched from the Docker Deployment panel. |
| `system_data_review` | NOC: System Data Review | Emits a unified JSON snapshot of all monitored systems whenever Actuator/Docker telemetry changes **and every 1 minute** while NOC is open. Includes CVE cross-checking. |
| `wan_outage_detected` | NOC: WAN / DNS Outage Detected | Fires when WAN/DNS connectivity checks fail, triggering regional outage correlation and World Map flag plotting. |

### Bundled Staff Cron Jobs (*Network Operations Engineer*)

- **External Connectivity Audit** (`0 2 * * *`): Daily 2:00 AM WAN/DNS latency and availability check.
- **MAC Vendor Database Synchronization** (`0 3 * * 0`): Weekly Sunday 3:00 AM IEEE OUI vendor table refresh.
- **Docker Container Update Audit** (`0 4 * * *`): Daily 4:00 AM audit verifying whether running Docker containers have newer upstream images available.
- **Cyber Threat & Internet Outage Briefing** (`0 6 * * *`): Daily 6:00 AM CISA KEV, NVD, Cloudflare Radar, and GDELT briefing that plots geolocated incidents on the World Map and archives alerts to the Executive Brief.

## 4. Step-by-Step Instructions

1. **Open NOC**: Launch **View → Network Ops Center**. An initial LAN scan and traceroute run automatically to populate the 2D Topology Graph.
2. **Add Monitored Systems**: In the left **Monitored Systems** panel, click **+ Discovery Server** or **+ Direct Server** and enter the URL and optional Actuator credentials.
3. **Watch Live Telemetry**: Switch to the **System Dashboard** tab and toggle **Auto-Cycle (5s)** to rotate through all Spring Boot servers and Docker containers.
4. **Deploy Docker Compose**: Drag a `docker-compose.yml` file into the right-side **Docker Deployment** panel to start services and monitor container health.
5. **Run Threat & Outage Intelligence**: Open **Threat & Outage Watch**, click **🛡 Cyber Threat Briefing** or enter a Country/ASN and click **🌍 Outage**, then click **🗺 Map** to inspect plotted threat/outage flags.
6. **Customize Event Triggers**: Open **File → Settings → Staff Events**, filter by `NOC:`, and customize prompts or target staff personas.
