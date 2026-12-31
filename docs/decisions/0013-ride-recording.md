# Ride recording (E1)

- A ride being recorded is `<start>.rec` and becomes `<start>.csv` when it ends. So a ride that
  was cut short is always found again, without a separate marker that could disagree.
- The recorder is `START_STICKY`: if Android kills the app, it starts the recorder again about a
  second later, and the ride goes on in the same file. Location still works then, although the app
  is not on screen (tested on Android 16). After a force-stop or an empty battery nothing starts by
  itself; the app then offers to continue or finish the ride.
- Without the precise location the recorder stops and says so in a notification. With only the
  rough location it would seem to work, but every reading would be useless.
- Export is one GPX file with a track per ride. Accuracy, speed and screen state go into GPX
  extensions, so an exported ride comes back with every reading unchanged. Rejected: plain GPX,
  because matching needs the accuracy and this is the only backup. The file is chosen with
  Android's own file picker, which needs no permission. It is not encrypted.
- A ride is identified by its start, so importing a file twice adds nothing. Tracks without times
  are left out, because they are plans and not rides.
- `RideCheckActivity` is what is left of the E0 screen. It stays until the E0 check has passed.
