# GPS only

- Positions come from `LocationManager`'s GPS provider alone. The network provider is faster
  indoors, but it may send nearby Wi-Fi and cell ids to a location service.
  Cost: the first fix can take a while, so the app says "Waiting for GPS".
- MapLibre draws the dot, but its own location engine is off. The app passes positions in, so
  another map engine can take over without touching GPS code.
- Permission is asked when the location button is tapped, not at launch.
- GPS runs only while the app is on screen.
