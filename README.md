# LG Remote Android

Clean Android Studio / GitHub Actions project for a basic LG webOS remote.

## Included controls
- Connect to TV by IP address
- Volume up, volume down, mute
- Directional buttons and OK
- Home and Back
- TV Settings

Filimo and Namava buttons are intentionally not included.

## Build
Push this repository to GitHub on the `main` branch, then open **Actions**.
The workflow builds a debug APK and uploads it as the `LG-Remote-APK` artifact.

## Network
The phone and LG TV must be on the same local Wi-Fi network when testing.
The TV must be powered on and connection approval may be requested on the TV.
The project currently targets the classic webOS WebSocket endpoint on port 3000.
Actual compatibility and the Settings app ID depend on the TV model/webOS version
and must be tested with the TV powered on.
