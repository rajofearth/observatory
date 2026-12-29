# Chhatrapati Sambhajinagar offline city map

Importable public OpenStreetMap basemap for Observatory. It contains approximately 5.5 × 6.3 km of the central city, including the public Deogiri College/Station Road vicinity.

**Original separately importable public pack (now embedded automatically in this app revision):** Put `Sambhajinagar-City-Centre.json.gz` in Downloads on your phone. In Observatory open Steps & route → Load offline map region → choose the .json.gz file. That's it. Do not extract the .gz. It works offline afterward.

**Coverage:** Latitude 19.842–19.892° N, longitude 75.290–75.350° E. 5,143 ways, 27,964 points, 159,866 compressed bytes; real roads, paths, green areas and mapped waterways. Not the whole city, not every building/road, and no guarantee it covers a particular person's recorded route. If your route extends outside the map region, Observatory shows a GPS-only trace rather than inventing streets. Routes are not snapped to roads.

**Privacy:** This pack is public geographic data only, selected around an independently published public college address. No private GPS, user route, person or device data was accessed or sent. No phone network or map tile download is needed.

**Data license and source:** © OpenStreetMap contributors, ODbL 1.0, https://www.openstreetmap.org/copyright. The entire packaged derivative database is available under ODbL 1.0, https://opendatacommons.org/licenses/odbl/1-0/. Public region selection: https://deogiricollege.org/iqac/contact-us/ and https://aurangabad.gov.in/en/public-utility/deogiri-college-chhatrapati-sambhajinagar/ . Data acquired via one bounded public Overpass query (not tile prefetch); OSM base timestamp: 2026-12-26T03:39:15Z. Source data endpoint: https://overpass-api.de/api/interpreter. The data pack was converted with Observatory's offline conversion script and validated using the same Java parser in the app. SHA-256: 46e299d5f3398af47a461f83ad53bc42918c11bafbb977517630f301d7253fd1.

Exact public extraction query:
```overpass
[out:json][timeout:40];
(
  way["highway"~"^(motorway|trunk|primary|secondary|tertiary|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link|residential|unclassified|living_street|pedestrian|service|track|footway|path|steps|cycleway|bridleway)$"](19.842,75.290,19.892,75.350);
  way["leisure"~"^(park|garden|recreation_ground)$"](19.842,75.290,19.892,75.350);
  way["natural"~"^(water|wood|grassland)$"](19.842,75.290,19.892,75.350);
  way["landuse"~"^(grass|forest|recreation_ground)$"](19.842,75.290,19.892,75.350);
  way["waterway"](19.842,75.290,19.892,75.350);
);
out geom;
```
