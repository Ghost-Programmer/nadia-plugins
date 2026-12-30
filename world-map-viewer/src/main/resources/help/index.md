# World Map Viewer

Interactive Leaflet.js World Map Viewer plugin for N.A.D.I.A. featuring live OpenSky aviation tracking, FAA Registry lookup, N2YO satellite orbits, USGS earthquakes, WHO Disease Outbreak News cards, NOC cyber threat & Internet outage flags, and AI-controlled map pins and country flags.

![World Map Viewer Overview](images/overview.png)

## 1. What This Plugin Does

- **Plugin ID**: `world-map-viewer`
- **Category**: Operations & Monitoring
- **Geospatial Telemetry Layers**: Combines live aircraft (OpenSky + FAA Registry), orbital satellites (N2YO), seismic events (USGS Earthquakes), wildfires (NASA FIRMS), air quality, weather radar (Windy), nautical charts, and day/night terminator overlays.
- **Rich Incident Cards**: Displays pulsing radial markers and detailed dark telemetry cards on hover/click for **Earthquakes**, **WHO Health Outbreaks**, **Cyber Threats (`🛡️`)**, and **Internet Outages (`📡`)**.
- **AI Staff Integration**: Exposes map tools (`showMap`, `addMapPin`, `removeMapPin`, `setFlag`, etc.) so any authorized Staff Persona (such as *Network Operations Engineer* or *Global Threat Analyst*) can plot live intelligence directly on the map.

## 2. Using With AI & Example Chat Prompts

Any authorized **Staff Persona** in a **Chat** session (such as *Network Operations Engineer*, *Chief of Staff*, or *Research Analyst*) can open the World Map and plot pins, country flags, and live intelligence directly via the plugin's tools (`showMap`, `addMapPin`, `removeMapPin`, `setFlag`).

### Example Chat Prompts

- **Plot Cyber Threats & Outages**:
  > *"Open the World Map and plot the top 3 active global Internet outages as orange `outage` pins and recent critical cyber threats as purple `cyber` pins with country flags."*
- **Plot Custom Locations or Incidents**:
  > *"Add a map pin at Frankfurt (50.1109, 8.6821) titled 'EU Core Gateway' in category `cyber` with a summary of the current BGP latency alert."*
- **Clean Up Pins**:
  > *"Remove the resolved outage pin `pin-b02c20a8` from the World Map."*
- **Live Layer Exploration**:
  > *"Open the World Map, focus on the Pacific Rim, and summarize the latest USGS earthquakes and WHO health alerts plotted there."*

## 3. How to Use All Provided UI Interfaces

### Interactive World Map Dockable (`View → World Map`)

- **Map Navigation**: Drag to pan, scroll to zoom, and use the layer toolbar to toggle Satellite, Aviation, Earthquake, Wildfire, Air Quality, Windy, Nautical, and Day/Night overlays.
- **Hover & Click Telemetry Cards**: Hover over any pulsing marker (Aircraft, Earthquake, WHO Health Alert, Cyber Threat, or Internet Outage) to inspect live metadata; click to pin the card open or follow external report links.
- **Country Flags & Pins**: Flags highlight affected countries while custom pins mark exact lat/lon coordinates with category icons and persistent label badges.

### Settings (`File → Settings → World Map`)

- Configure optional API credentials for **OpenSky Network** (aviation) and **N2YO** (satellite tracking), plus default map layers.

### AI Agent Tools

- `showMap` — Opens and focuses the World Map dockable.
- `addMapPin` — Plots a categorized pin (`cyber`, `outage`, `outbreak`, `earthquake`, `wildfire`, `maritime`, etc.) with title, description, color, and coordinates.
- `removeMapPin` — Removes an existing pin by ID.
- `setFlag` — Places a colored flag marker on a country or coordinate.

## 3. Events & Cron Jobs

- **Live Telemetry Polling**: While aviation, satellite, or earthquake tracking layers are active, the map refreshes live feeds on configurable polling intervals.
- **Cross-Plugin Automation**: Receives real-time pins and flags plotted by other plugins' Staff Events and Cron Jobs (for example, *Network Operations Center*'s daily 6:00 AM Cyber Threat & Internet Outage Briefing and `wan_outage_detected` trigger).

## 4. Step-by-Step Instructions

1. **Open the Map**: Click **View → World Map** (or click **🗺 Map** from Threat & Outage Watch in NOC).
2. **Enable Live Layers**: Toggle Aviation, Satellite, Earthquake, or Day/Night layers from the map toolbar.
3. **Configure Optional API Keys**: Open **File → Settings → World Map** to add OpenSky or N2YO credentials for higher rate limits.
4. **Plot Intelligence via Chat**: Ask a Staff Persona in Chat (e.g., *"Plot the latest cyber threats and Internet outages on the World Map"*) and hover over the resulting `🛡️` and `📡` markers to inspect details.
