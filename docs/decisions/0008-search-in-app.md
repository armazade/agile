# Search in the app

- Kotlin sees one UniFFI object, `SearchEngine`, which holds the SQLite connection behind a lock.
  Rejected: a function that takes the file path, because it would reopen the index per keystroke.
- No delay after a keystroke. Searches run one at a time on a background thread, and one that is
  overtaken by the next keystroke is dropped before it starts.
- The index opens when the search panel opens, not at launch, to keep the cold start short.
- Results are ranked around the map centre, not the GPS position, so moving the map to another
  district and searching there works.
- The bar over the map is a button; the text field exists only in the full-screen panel. Rejected:
  Material's `SearchBar`, which is still experimental.
- A picked place stays while its route is shown, so closing the route returns to the place.
- The log has the length of the text and the time taken, never the text itself.
