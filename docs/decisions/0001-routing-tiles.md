# Routing tiles

- Valhalla 3.9.2 image, because valhalla-mobile 0.6.6 embeds commit a919bb6
  (3.9.2). Upgrade both together. Rejected: pyvalhalla, which has no 3.9.2.
- `valhalla_build_admins` logs 33 `admin_access` errors for foreign countries and
  skips Deutschland and Brandenburg. Expected with a city extract; Valhalla has no
  Germany-specific access defaults, so nothing is lost for Berlin.
- No time zone database, so departure-time routing will not work. Not needed for
  the prototype.
- Tiles are built on the container's disk and only the tar is copied out.
