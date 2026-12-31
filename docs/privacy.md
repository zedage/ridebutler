# Privacy

For the app RideButler (`io.github.zedage.ridebutler`) by Zedage.

- No account, no advertising, no statistics.
- Your GPX files and your position stay on your device. The app never sends them.
- The app uses the internet only to **load** something from GitHub: maps, places and, if you do not have it from
  Google Play, the number of the newest version. All of it is in one file of the code, [Downloads.kt](../app/src/main/kotlin/io/github/zedage/ridebutler/app/Downloads.kt).
- As with every download, GitHub sees your internet address and which countries you load.
- By itself the app looks at most once a day and once after each update of the app, and for the list of maps when you open **Map files** or have no map yet. Switch it off under
  **Menu**, **Map files**, **Check for updates**. Then it only uses the internet when you tap something.
- If you tap **Google Maps** at a place, the name, town and position of that place go to the Google Maps app. **Exact spot** does the same. **Booking.com** gets its name
  and town. Your tour is not sent.

## What is stored, and how you delete it

Maps, GPX files and settings are only on your device, and not in the backup of Android. **Menu**, **Close GPX file** and **Map files** remove
single ones. If you remove the app, everything is gone. We have no copy, because we never get anything.

## Your position

The app asks for the precise position, to show you on the map and to measure distances. It uses it only while the app is open.

## Questions

Ask in the [issues on GitHub](https://github.com/zedage/ridebutler/issues). They are public: do not attach your own
GPX file, it can show where you live.
