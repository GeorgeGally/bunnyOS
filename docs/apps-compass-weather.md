# Compass and weather

The `:compass` and `:weather` Gradle modules are separate Wear OS apps. Their exported activities are entry points the home app can launch explicitly:

- `com.bunnyos.compass/.CompassActivity`
- `com.bunnyos.weather/.WeatherActivity`

Build and test both modules:

```sh
./gradlew :compass:testDebugUnitTest :weather:testDebugUnitTest
./gradlew :compass:assembleDebug :weather:assembleDebug
```

Weather uses the fixed coordinates in `weather/src/main/java/com/bunnyos/weather/WeatherLocation.kt`. They currently default to `0.0, 0.0` as a placeholder; set them to the family's chosen location before building. The app does not request or read location permission; it sends only those configured coordinates to Open-Meteo. Its last successful response is kept locally for offline display.

Compass displays the sensor's heading as-is, without a declination adjustment. Sensor listeners run only while its activity is resumed. Emulator screenshots are in [docs/screens](screens/).

![Compass on the round Wear OS emulator](screens/compass.png)

![Weather on the round Wear OS emulator](screens/weather.png)
