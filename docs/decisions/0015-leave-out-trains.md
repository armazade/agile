# Leave out trains (E2.1)

- A ride that goes on by train must not light up the streets beside the line. A train is faster
  than 45 km/h for at least 5 s, and is left out from the stop before that to the stop after it
  (below 1 m/s, or the end of the ride). Two trains less than 3 minutes apart are one.
- This happens in `trackOf`, so the score, the distance in the list and the E0 screen agree. The
  recording keeps every reading, so a better rule later also repairs old rides.
- Inaccurate readings are dropped first, because their speed is often wrong too.
- The ride is split where the train was. That is not counted as a gap in the recording.
- Also left out: cars, and descents above 45 km/h from stop to stop. Not found: a train that never
  gets that fast, and GPX tracks from other apps, which have no speed in the form we read.
- The time in the ride list is still that of the whole recording, train included.
- Rejected: asking the rider to stop the recording. It is easily forgotten, as the first two rides show.
