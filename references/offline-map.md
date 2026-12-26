# Offline route basemap: data provenance, license, privacy

Observatory renders real geographic line and polygon data behind local GPS points. It does not download map tiles, geocode locations, transmit GPS routes, improve a recorded route by snapping to a road, or run navigation. It displays the stored track with recorded gaps. If a local map does not cover the full route, it shows an explicit trace-only fallback rather than a fake street map.

## Bundled public region
- London, Hyde Park area, 51.498° to 51.514° N and -0.185° to -0.158° E (longitude).
- Source: OpenStreetMap contributors, accessed as one public bounded Overpass read query from https://overpass-api.de/api/interpreter. Exact query: offline-map-london.overpass. OSM base timestamp returned: 2026-12-26T03:28:20Z. No private route coordinates were used.
- Pack: res/raw/london_map.gz, 85,478 compressed bytes, 342,213 decoded bytes, 2,475 selected ways, 15,492 points, SHA-256 0320e319efadaab0e81dd10e0d9a114372b11744e7ab6528cbe2a8c49770c964. Roads, paths, water, vegetation only; not exhaustive. Data may age. The pack is distributed as the complete derivative database under ODbL 1.0.
- Map data © OpenStreetMap contributors, https://www.openstreetmap.org/copyright. ODbL 1.0 full license: https://opendatacommons.org/licenses/odbl/1-0/. Attribution appears in the map and links to copyright in the route card. The app code and private route data are separate from the public map database.

No OSM tile server requests are made by the app. OSM's standard tile policy prohibits offline prefetch; this design uses a standalone data extract rather than cached map tiles. See https://operations.osmfoundation.org/policies/tiles/ and https://operations.osmfoundation.org/policies/vector/.

## Loading another region (offline)
1. On a computer, choose a public region you want independently of your precise recorded track. Obtain Overpass JSON with geometry using the provided example query (change all 4 bounds to your chosen public area); use authorized extract providers, rather than repeated requests or bulk queries. For larger areas prefer an existing extract, reduce to a bounded region. Public requests reveal the chosen public area to the provider; never submit private route coordinates.
2. Run locally: `python tools/make-offline-map.py public-extract.json region.json.gz --name "My region" --bounds SOUTH WEST NORTH EAST`. The converter makes no network requests. It validates bounded regions (<=3° each direction, no antimeridian), type/geometry and feature/point caps, then compresses actual OSM geometry.
3. Transfer the .json.gz pack to the phone's Downloads/Internal storage. Open Observatory → Steps & route → Load offline map region. The file picker is local-only. Input is validated before an atomic local replacement. A malformed import does not replace the previous region.
4. The latest imported region and the bundled London sample remain separately available. The app chooses a pack only if the complete route bounds fall inside it; outside coverage it retains the GPS trace only. No auto-download or map API key is required.

All imported OSM derivative map packs are independently ODbL-1.0. Do not combine personal GPS data into a redistributed OSM database. The renderer overlays it separately and the private data stays encrypted on the phone.

## Tests
Pure JVM OfflineMapDataTest using org.json test-only dependency checks the actual bundled geographic extent and feature classes (water, vegetation, paths, roads), fictional London fixture coverage, old offshore fixture rejection, invalid region/license/coordinate/polygon rejection. Android API30 Java source compilation and aapt2 raw resource package verified. The OSM data pack is included via res/raw, not separate assets or network.
