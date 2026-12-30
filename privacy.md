# Weather Watcher Privacy Policy

**Effective Date:** December 29, 2026  
**Last Updated:** December 29, 2026

Weather Watcher ("the App") is a public weather, storm radar, and local safety alert application for Android. We respect your privacy and collect no personal identifying information, no analytics, and no advertising identifiers.

## 1. Information Used by the App

### Location Data
To provide accurate local forecasts, live NEXRAD radar, and severe weather or local safety alerts (such as boil-water advisories and civil emergencies), the App requests:
- **Approximate and Precise Location (`ACCESS_COARSE_LOCATION`, `ACCESS_FINE_LOCATION`):** Used while the App is open to fetch weather conditions, forecasts, radar centered on your area, and active alerts for your coordinates.
- **Background Location (`ACCESS_BACKGROUND_LOCATION`, Optional):** Only used if you explicitly enable 24/7 storm monitoring or background location updates. Allows the App to check for severe weather and local safety alerts when the App is closed or not in use.

### Notifications & Battery Optimization
- **Notifications (`POST_NOTIFICATIONS`):** Used solely to deliver weather alerts, daily briefings, and local safety notifications.
- **Battery Optimization (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, Optional):** Requested only if you opt in to reliable 24/7 severe weather monitoring so Android does not delay critical alerts.

## 2. Third-Party Public Data Services
When fetching weather and safety information, your device sends only your latitude/longitude coordinates directly to the following public data providers:
- **National Weather Service (NWS / NOAA)** (`api.weather.gov`) — Official US forecasts, observations, severe weather warnings, and Non-Weather Emergency Messages (NWEM / IPAWS).
- **Open-Meteo** (`api.open-meteo.com`) — Air quality, UV index, pollen, and supplementary forecast data.
- **ArcGIS Public Feature Services** (`arcgis.com` / municipal `.gov` / `.us` feeds) — Public municipal infrastructure and utility advisories (such as boil-water notices and road closures).
- **Iowa Environmental Mesonet / NOAA NEXRAD** — Public weather radar map tiles.

No personal identifiers (name, email, phone number, device advertising ID, or account credentials) are transmitted by Weather Watcher.

## 3. Data Storage, Retention & Sharing
- All preferences, saved locations, and alert settings are stored **locally on your device** only.
- We do **not** operate any private tracking server, do **not** sell or share user data, and do **not** include third-party advertising SDKs or analytics trackers.

## 4. Children's Privacy
Weather Watcher does not knowingly collect personal information from anyone, including children under 13.

## 5. Your Controls & Data Deletion
- You can revoke Location, Background Location, or Notification permissions at any time in your Android device Settings.
- Clearing the App's storage or uninstalling the App permanently deletes all locally stored preferences and cached weather data.

## 6. Contact
For privacy questions, support, or data inquiries, please open an issue on the public project repository:  
https://github.com/xCONFLiCTiONx/Weather-Watcher
