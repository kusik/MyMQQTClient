# MyMQTTClient

An Android application that tracks device location and publishes it to an MQTT broker. It also visualizes the location history on a map and provides a log of MQTT communication.

## Features

- **MQTT Configuration**: Setup broker URL (supporting SSL), credentials, client ID, and publication topic.
- **Foreground Service**: Runs a persistent background service to collect and send location data even when the app is in the background.
- **Location Tracking**: Periodic location updates with configurable intervals.
- **Map Visualization**: Displays real-time location and historical paths using Google Maps.
- **Message Browser**: View a log of sent and received MQTT messages.
- **Local Persistence**: Uses Room database to store location history and DataStore for settings.

## Getting Started

### Prerequisites

- Android Studio Ladybug or newer.
- Android device or emulator running API 33 (Android 13) or higher.
- A Google Maps API Key.

### Configuration

1. **Maps API Key**: Add your Google Maps API key to your `local.properties` file or environment variables as `MAPS_API_KEY`.
   ```properties
   MAPS_API_KEY=your_api_key_here
   ```
2. **MQTT Broker**: The app is pre-configured for a test broker, but you can change it in the **Settings** screen within the app.

## Tech Stack

- **UI**: Jetpack Compose with Material 3.
- **Networking**: Eclipse Paho MQTT Client.
- **Maps**: Google Maps Compose library.
- **Database**: Room for historical data.
- **Settings**: Jetpack DataStore (Preferences).
- **Location**: Google Play Services Location.
- **Dependency Injection/Management**: Version Catalogs (libs.versions.toml).

## Project Structure

- `MainActivity.kt`: Main entry point and UI navigation.
- `MqttService.kt`: Foreground service handling MQTT connection and location updates.
- `DataStoreManager.kt`: Manages application settings.
- `LocationEntity.kt`: Database models for location history.

## Permissions

The app requires the following permissions:
- `INTERNET`: For MQTT communication and Maps.
- `ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION`: To get device position.
- `POST_NOTIFICATIONS`: For the foreground service notification (Android 13+).
- `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_LOCATION`: To run the tracking service.
