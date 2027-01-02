# Saved places (B3)

- All saved places are one private GPX file, `places.gpx`, with a waypoint each. The export has the same format, so
  storing and exporting share one reader and writer, and other map apps can read it. Id, list, type and the
  original name are in GPX extensions. Rejected: SQLite, because a list this small needs no queries.
- Each change writes a new file, reads it back, and only then replaces the old one. A file that cannot be read
  is shown as an error and never overwritten. There is no repair in the app: the file would have to be fixed by hand.
- A saved place has a random id and copies everything, also its category. The original name is kept next to the
  user's, so that the place is recognised in the search and on the map after it was renamed.
- Importing only adds. What is on the phone wins, also Home and Work: the imported one goes to the favourites. So does
  the old Home when another place becomes Home. A damaged file adds nothing, unlike for rides, where the
  complete ones before the damage are kept. The export is not encrypted and contains the home address.
- One list per place, and a list exists as long as a place is in it. Rejected: several, which makes saving slower.
- A long-press still routes at once; the route panel has the star. Rejected: showing the point first, which costs every
  route one more tap.
- Matching saved places come before everything else in the search, also exact names. Whether one matches is decided in
  `core`, with the rules of the index, and without `search.db`.
- On the map they are dark icons on yellow, the reverse of the categories. They are loaded after the map is drawn.
