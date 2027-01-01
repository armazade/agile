# Layer picker (E3.1)

- A layers button opens a small menu with Map and Explored, each with a picture. It replaces the light
  bulb, which did not say what it would show. Rejected: a bottom sheet, which covers the map and a
  route to offer two choices.
- The map starts on Map until Explored is chosen. The choice is stored under the same key as before, so
  whoever used the light bulb keeps their choice. Whoever never touched it now starts on Map.
- If the explored streets cannot be loaded, Explored is greyed out with the reason. On Map they are
  not loaded at the start, so opening the menu counts the rides to find out. It also tries again after a failure.
- The picture of Explored is the one of Map with a second one on top, dimmed and lit in the same
  colours as `MapLibreSource` uses. Change them together.
- The menu is made on the first tap, not at the start. Making it at the start seemed to cost about 15 ms of
  cold start, which is within the noise, but avoiding it takes two lines.
- The open menu is part of `MapScreenState`, because the notification of a ride can open the rides
  while the menu is open, and it would stay on top of them.
