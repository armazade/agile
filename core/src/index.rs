use std::path::Path;

use rusqlite::{Connection, Result, params};

use crate::{Place, normalize, normalize_house_number};

// `place_fts` holds only the inverted index; its rowid is `place.id`. `area` is the
// normalised district plus postcodes, so "hauptstr schoeneberg" works. `place.aliases` holds
// normalised alternative names, each between bars: "|kadewe|", or "" if there are none.
// Addresses are not in the full-text index: they are reached through their street. Neither are
// places without a name, which only a category search finds.
const SCHEMA: &str = "
    PRAGMA journal_mode = OFF;
    PRAGMA synchronous = OFF;
    CREATE TABLE place (
        id INTEGER PRIMARY KEY,
        name TEXT NOT NULL,
        norm TEXT NOT NULL,
        aliases TEXT NOT NULL,
        kind TEXT NOT NULL,
        district TEXT NOT NULL,
        postcode TEXT NOT NULL,
        lat REAL NOT NULL,
        lon REAL NOT NULL
    );
    -- Serves category searches without reading the places that are too far away.
    CREATE INDEX place_kind ON place (kind, lat, lon);
    CREATE TABLE district (name TEXT PRIMARY KEY) WITHOUT ROWID;
    CREATE TABLE address (
        street_id INTEGER NOT NULL REFERENCES place (id),
        norm TEXT NOT NULL,
        number TEXT NOT NULL,
        postcode TEXT NOT NULL,
        lat REAL NOT NULL,
        lon REAL NOT NULL,
        PRIMARY KEY (street_id, norm)
    ) WITHOUT ROWID;
    CREATE VIRTUAL TABLE place_fts USING fts5 (
        name, alias, area,
        content = '', columnsize = 0, detail = column, prefix = '1 2 3',
        tokenize = 'unicode61 remove_diacritics 0'
    );
    BEGIN;
";

/// Writes a new search index. Call [`IndexWriter::finish`] to keep it.
pub struct IndexWriter {
    db: Connection,
}

impl IndexWriter {
    /// `path` must not exist yet.
    pub fn create(path: &Path) -> Result<Self> {
        Self::init(Connection::open(path)?)
    }

    pub(crate) fn init(db: Connection) -> Result<Self> {
        db.execute_batch(SCHEMA)?;
        Ok(Self { db })
    }

    /// Adds a street or place and returns its id. `postcodes` lists every postcode it can be
    /// found by; `place.postcode` is the one shown. `aliases` are other names for it, matched as
    /// well as the name but never shown.
    pub fn add_place(&self, place: &Place, postcodes: &[&str], aliases: &[&str]) -> Result<i64> {
        let norm = normalize(&place.name);
        let mut alias_norms: Vec<String> = aliases.iter().map(|a| normalize(a)).collect();
        alias_norms.retain(|a| !a.is_empty() && *a != norm);
        alias_norms.sort();
        alias_norms.dedup();
        let barred = match alias_norms.is_empty() {
            true => String::new(),
            false => format!("|{}|", alias_norms.join("|")),
        };
        self.db
            .prepare_cached(
                "INSERT INTO place (name, norm, aliases, kind, district, postcode, lat, lon)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            )?
            .execute(params![
                place.name,
                norm,
                barred,
                place.kind,
                place.district,
                place.postcode,
                place.lat,
                place.lon
            ])?;
        let id = self.db.last_insert_rowid();
        self.db
            .prepare_cached("INSERT OR IGNORE INTO district VALUES (?)")?
            .execute([&place.district])?;
        if norm.is_empty() {
            return Ok(id);
        }
        let area = format!("{} {}", normalize(&place.district), postcodes.join(" "));
        self.db
            .prepare_cached("INSERT INTO place_fts (rowid, name, alias, area) VALUES (?, ?, ?, ?)")?
            .execute(params![id, norm, alias_norms.join(" "), area])?;
        Ok(id)
    }

    /// Adds a house number to a street. `lookup` is what the user types to find it, which
    /// differs from `number` for one end of a range. An existing entry is kept.
    pub fn add_address(
        &self,
        street_id: i64,
        lookup: &str,
        number: &str,
        postcode: &str,
        (lat, lon): (f64, f64),
    ) -> Result<()> {
        self.db
            .prepare_cached("INSERT OR IGNORE INTO address VALUES (?, ?, ?, ?, ?, ?)")?
            .execute(params![
                street_id,
                normalize_house_number(lookup),
                number,
                postcode,
                lat,
                lon
            ])?;
        Ok(())
    }

    pub fn finish(self) -> Result<()> {
        self.commit().map(drop)
    }

    pub(crate) fn commit(self) -> Result<Connection> {
        self.db.execute_batch(
            "INSERT INTO place_fts (place_fts) VALUES ('optimize');
             COMMIT;
             ANALYZE;",
        )?;
        Ok(self.db)
    }
}
