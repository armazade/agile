# Map screen state

- `MapScreenState` holds the search, the picked place, the destination, the travel mode, the
  route and the following, and every change to them is one of its methods. Before, the rules
  between them were spread over the callbacks of `MapScreen`.
- It is a plain class with Compose state and one `Saver`. Rejected: an AndroidX `ViewModel`,
  which would be a new dependency for nothing this needs.
- Permissions, the settings offers, the snackbar and the GPS lifecycle stay in `MapScreen`,
  because they need the activity. So does the effect that asks the router: Compose cancels it
  when the destination or mode changes. It reports to the state, which drops an answer that
  is no longer asked for.
- The route is cleared in the same step that changes the destination or mode. Before, an effect
  cleared it one frame later, so the old line was drawn once with the new pin.
- JUnit 4 is a test-only dependency for `MapScreenStateTest`, run by
  `./gradlew :app:testDebugUnitTest` on the laptop. It is not in the APK.
