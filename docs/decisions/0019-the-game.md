# The game (E4)

- Badges, streaks and records are always worked out from the rides, never stored. So they cannot disagree
  with the score, and come back with a GPX import. The price: deleting a ride or a new map can take a badge away.
- Badges are for districts, at 25, 50, 75 and 100%. The first one takes 1.6 km in the smallest district and
  about 16 km in an average one, so the closest badge in a district already visited is shown with the distance to go.
- A streak counts weeks, Monday to Sunday, with at least one new street. Rejected: any ride counts, because
  the game is about riding somewhere new; and days, because nobody should feel they have to ride every day.
  It is lost only after a whole week without a new street. There are no reminders.
- Records: longest ride, most new streets in a ride and in a week, longest streak. Nothing about speed or
  time, because this is played in traffic.
- They are on the rides screen, below the explored %. The summary of a ride shows the badges and records it
  brought, compared with the rides before it. The first ride is not called a record.
- The distance of each ride is now remembered in `<start>.summary`. Finding the longest ride meant
  reading every recording again at each start, about 8 s for 200 rides of an hour.
