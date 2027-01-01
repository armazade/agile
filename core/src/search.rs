use std::path::Path;

use rusqlite::{Connection, OpenFlags, OptionalExtension, Result, Row, named_params, params};

use crate::category;
use crate::normalize::is_letter;
use crate::{CategoryOffer, Place, normalize};

/// How well a result matches; lower is better.
const EXACT: u8 = 0;
const PREFIX: u8 = 1;
const OTHER: u8 = 2;

/// How many streets are considered when looking up a house number.
const MAX_STREETS: usize = 100;

const FIND_PLACES: &str = "
    SELECT p.id, p.name, p.kind, p.district, p.postcode, p.lat, p.lon,
        CASE
            -- The second case is a full name followed by its district or postcode.
            WHEN p.norm = :query OR substr(:query, 1, length(p.norm) + 1) = p.norm || ' ' THEN 0
            WHEN instr(p.aliases, '|' || :query || '|') THEN 0
            WHEN substr(p.norm, 1, length(:typed)) = :typed THEN 1
            WHEN instr(p.aliases, '|' || :typed) THEN 1
            ELSE 2
        END AS tier,
        -- Stops and taxi stands are named after the place they serve, which should come first.
        p.kind IN ('bus_stop', 'tram_stop', 'taxi') AS is_stop,
        (p.lat - :lat) * (p.lat - :lat)
            + (p.lon - :lon) * (p.lon - :lon) * :lon_scale AS distance
    FROM place_fts JOIN place p ON p.id = place_fts.rowid
    WHERE place_fts MATCH :match
        AND (NOT :with_addresses OR EXISTS (SELECT 1 FROM address WHERE street_id = p.id))
    ORDER BY tier, is_stop, distance, p.id
    LIMIT :limit";

const FIND_ADDRESSES: &str = "
    SELECT number, postcode, lat, lon, norm = ?2 FROM address
    WHERE street_id = ?1 AND norm >= ?2 AND norm < ?2 || char(0x10ffff)";

/// `{kinds}` is replaced by a list of constants. The inner query needs only the index
/// `place_kind`, so a category with thousands of places stays fast.
const FIND_NEARBY: &str = "
    SELECT p.name, p.kind, p.district, p.postcode, p.lat, p.lon
    FROM (
        SELECT id, (lat - :lat) * (lat - :lat)
            + (lon - :lon) * (lon - :lon) * :lon_scale AS distance
        FROM place
        WHERE kind IN ({kinds})
            -- A district is 'Kreuzberg, Friedrichshain-Kreuzberg'; either name will do.
            AND (:area IS NULL OR instr(', ' || district || ', ', ', ' || :area || ', '))
        ORDER BY distance, id
        LIMIT :limit
    ) AS nearest JOIN place p ON p.id = nearest.id
    ORDER BY nearest.distance, p.id";

/// The nearest place with this name, or else the nearest one of all. The inner query needs only the
/// index `place_kind`. Streets are left out, because their one position says little about them.
const FIND_AREA: &str = "
    SELECT p.district, p.postcode
    FROM (
        SELECT id FROM place INDEXED BY place_kind
        WHERE lat BETWEEN :lat - :reach AND :lat + :reach
            AND lon BETWEEN :lon - 2 * :reach AND :lon + 2 * :reach
            AND kind NOT IN ('street', 'square', 'locality')
    ) AS close JOIN place p ON p.id = close.id
    ORDER BY p.norm = :norm DESC,
        (p.lat - :lat) * (p.lat - :lat) + (p.lon - :lon) * (p.lon - :lon) * :lon_scale
    LIMIT 1";

/// How far [`FIND_AREA`] looks, in degrees of latitude: about 350 m. The index keeps only one of
/// several places with the same name within 300 m.
const AREA_REACH: f64 = 0.0032;

/// A search index opened for reading.
pub struct SearchIndex {
    db: Connection,
}

struct Hit {
    id: i64,
    tier: u8,
    is_stop: bool,
    distance: f64,
    place: Place,
}

/// The point results are ranked around, usually the map centre.
#[derive(Clone, Copy)]
struct Near {
    lat: f64,
    lon: f64,
    /// Squared length of a degree of longitude relative to one of latitude.
    lon_scale: f64,
}

impl Near {
    fn new((lat, lon): (f64, f64)) -> Self {
        Self {
            lat,
            lon,
            lon_scale: lat.to_radians().cos().powi(2),
        }
    }

    fn distance(self, lat: f64, lon: f64) -> f64 {
        (lat - self.lat).powi(2) + (lon - self.lon).powi(2) * self.lon_scale
    }
}

impl SearchIndex {
    pub fn open(path: &Path) -> Result<Self> {
        let flags = OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX;
        let db = Connection::open_with_flags(path, flags)?;
        // Opening is lazy; read once so a missing or broken file fails here.
        db.query_row("SELECT count(*) FROM sqlite_schema", [], |_| Ok(()))?;
        Ok(Self { db })
    }

    /// Finds places for what the user has typed so far, best first: exact name, then name
    /// prefix, then other matches. Within each, stops come last, and the rest is ordered by
    /// distance to `near`.
    pub fn search(&self, query: &str, near: (f64, f64), limit: usize) -> Result<Vec<Place>> {
        let normalized = normalize(query);
        if normalized.is_empty() {
            return Ok(Vec::new());
        }
        let near = Near::new(near);
        let words: Vec<&str> = normalized.split(' ').collect();

        // "castr" may be "Castrasse" or the start of "Castrop". Matching the unexpanded
        // word finds both.
        let unfinished = query.to_lowercase().ends_with("str");
        let mut hits = self.find_places(&words, unfinished, near, limit, false)?;
        hits.extend(self.find_addresses(&words, near, limit, hits.is_empty())?);

        hits.sort_by(|a, b| {
            (a.tier.cmp(&b.tier))
                .then(a.is_stop.cmp(&b.is_stop))
                .then(a.distance.total_cmp(&b.distance))
                .then(a.id.cmp(&b.id))
        });
        hits.truncate(limit);
        Ok(hits.into_iter().map(|hit| hit.place).collect())
    }

    /// Categories that fit what the user has typed so far: "coffee", "kaff", "coffee kreuzberg".
    /// Pass one to [`SearchIndex::nearby`] to get its places.
    pub fn offers(&self, query: &str) -> Result<Vec<CategoryOffer>> {
        category::offers(&normalize(query), || {
            self.db
                .prepare_cached("SELECT name FROM district")?
                .query_map([], |row| row.get(0))?
                .collect()
        })
    }

    /// The places of a category that are closest to `near`, closest first.
    pub fn nearby(
        &self,
        offer: &CategoryOffer,
        near: (f64, f64),
        limit: usize,
    ) -> Result<Vec<Place>> {
        let near = Near::new(near);
        let kinds = format!("'{}'", offer.category.kinds().join("', '"));
        self.db
            .prepare_cached(&FIND_NEARBY.replace("{kinds}", &kinds))?
            .query_map(
                named_params! {
                    ":lat": near.lat,
                    ":lon": near.lon,
                    ":lon_scale": near.lon_scale,
                    ":area": offer.area,
                    ":limit": limit as i64,
                },
                |row| read_place(row, 0),
            )?
            .collect()
    }

    /// Fills in the district and postcode of a place that comes from somewhere else, such as the
    /// map tiles. They stay as they are if the index has nothing close by.
    pub fn complete(&self, mut place: Place) -> Result<Place> {
        let near = Near::new((place.lat, place.lon));
        let area = self
            .db
            .prepare_cached(FIND_AREA)?
            .query_row(
                named_params! {
                    ":norm": normalize(&place.name),
                    ":lat": near.lat,
                    ":lon": near.lon,
                    ":lon_scale": near.lon_scale,
                    ":reach": AREA_REACH,
                },
                |row| Ok((row.get(0)?, row.get(1)?)),
            )
            .optional()?;
        if let Some((district, postcode)) = area {
            (place.district, place.postcode) = (district, postcode);
        }
        Ok(place)
    }

    /// `with_addresses` keeps only streets that have house numbers.
    fn find_places(
        &self,
        words: &[&str],
        unfinished: bool,
        near: Near,
        limit: usize,
        with_addresses: bool,
    ) -> Result<Vec<Hit>> {
        let query = words.join(" ");
        let typed = match unfinished {
            true => query.strip_suffix("asse").unwrap_or(&query),
            false => &query,
        };
        let typed_words: Vec<&str> = typed.split(' ').collect();
        self.db
            .prepare_cached(FIND_PLACES)?
            .query_map(
                named_params! {
                    ":query": query,
                    ":typed": typed,
                    ":match": match_expression(&typed_words),
                    ":lat": near.lat,
                    ":lon": near.lon,
                    ":lon_scale": near.lon_scale,
                    ":with_addresses": with_addresses,
                    ":limit": limit as i64,
                },
                read_hit,
            )?
            .collect()
    }

    /// Reads the query as street plus house number, in every way that fits, and returns the
    /// first reading that has results.
    fn find_addresses(
        &self,
        words: &[&str],
        near: Near,
        limit: usize,
        fall_back_to_street: bool,
    ) -> Result<Vec<Hit>> {
        let mut fallback = Vec::new();
        for (number, street_words) in house_number_readings(words) {
            let streets = self.find_places(&street_words, false, near, MAX_STREETS, true)?;
            let mut hits = Vec::new();
            for street in &streets {
                self.find_numbers(street, &number, near, &mut hits)?;
            }
            if !hits.is_empty() {
                return Ok(hits);
            }
            if fallback.is_empty() {
                fallback = streets;
            }
        }
        // The number is not in the data: the street is still the best answer.
        fallback.truncate(if fall_back_to_street { limit } else { 0 });
        Ok(fallback)
    }

    fn find_numbers(
        &self,
        street: &Hit,
        number: &str,
        near: Near,
        hits: &mut Vec<Hit>,
    ) -> Result<()> {
        let mut statement = self.db.prepare_cached(FIND_ADDRESSES)?;
        let mut rows = statement.query(params![street.id, number])?;
        while let Some(row) = rows.next()? {
            let (lat, lon) = (row.get(2)?, row.get(3)?);
            let number_tier = if row.get(4)? { EXACT } else { PREFIX };
            hits.push(Hit {
                id: street.id,
                tier: street.tier.max(number_tier),
                is_stop: false,
                distance: near.distance(lat, lon),
                place: Place {
                    name: format!("{} {}", street.place.name, row.get::<_, String>(0)?),
                    kind: "address".into(),
                    district: street.place.district.clone(),
                    postcode: row.get(1)?,
                    lat,
                    lon,
                },
            });
        }
        Ok(())
    }
}

fn read_hit(row: &Row) -> Result<Hit> {
    Ok(Hit {
        id: row.get(0)?,
        tier: row.get::<_, u8>(7)?.min(OTHER),
        is_stop: row.get(8)?,
        distance: row.get(9)?,
        place: read_place(row, 1)?,
    })
}

/// Reads name, kind, district, postcode, lat and lon, beginning at column `first`.
fn read_place(row: &Row, first: usize) -> Result<Place> {
    Ok(Place {
        name: row.get(first)?,
        kind: row.get(first + 1)?,
        district: row.get(first + 2)?,
        postcode: row.get(first + 3)?,
        lat: row.get(first + 4)?,
        lon: row.get(first + 5)?,
    })
}

/// Builds the FTS5 query: every word must be a prefix of some word in the row, and at least
/// one must be in a name, so a bare district does not list everything in it.
fn match_expression(words: &[&str]) -> String {
    // Normalised words are alphanumeric, so quoting needs no escaping.
    let prefix = |word: &&str| format!("\"{word}\"*");
    let any = words.iter().map(prefix).collect::<Vec<_>>().join(" OR ");
    if words.len() == 1 {
        return format!("{{name alias}} : {any}");
    }
    let all: Vec<String> = words
        .iter()
        .map(|word| match is_number(word) {
            // A postcode must be complete, or house number 10 would match 10119.
            true => format!("({{name alias}} : \"{word}\"* OR area : \"{word}\")"),
            false => prefix(word),
        })
        .collect();
    format!("{} AND {{name alias}} : ({any})", all.join(" AND "))
}

fn is_number(word: &str) -> bool {
    word.starts_with(|c: char| c.is_ascii_digit())
}

/// Splits "torstrasse 12 a mitte" into ("12a", ["torstrasse", "mitte"]). Longer and later
/// numbers come first; the first word is never a house number.
fn house_number_readings<'a>(words: &[&'a str]) -> Vec<(String, Vec<&'a str>)> {
    let mut readings = Vec::new();
    let mut add = |number: String, start: usize, end: usize| {
        readings.push((number, [&words[..start], &words[end..]].concat()));
    };
    for i in (1..words.len()).rev().filter(|&i| is_number(words[i])) {
        if words.get(i + 1).is_some_and(|w| is_number(w)) {
            add(format!("{} {}", words[i], words[i + 1]), i, i + 2);
        }
        if words.get(i + 1).is_some_and(|w| is_letter(w)) {
            add(format!("{}{}", words[i], words[i + 1]), i, i + 2);
        }
        add(words[i].to_string(), i, i + 1);
    }
    readings
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::IndexWriter;

    const CENTRE: (f64, f64) = (52.5, 13.4);

    /// Places are listed as (name, kind, district, km north of the centre). Alternative names
    /// follow the name, separated by bars.
    fn index(places: &[(&str, &str, &str, f64)], numbers: &[(&str, &str)]) -> SearchIndex {
        let writer = IndexWriter::init(Connection::open_in_memory().unwrap()).unwrap();
        for (names, kind, district, km) in places {
            let mut aliases: Vec<&str> = names.split('|').collect();
            let name = aliases.remove(0);
            let place = Place {
                name: name.to_string(),
                kind: kind.to_string(),
                district: district.to_string(),
                postcode: "10119".into(),
                lat: CENTRE.0 + km / 111.0,
                lon: CENTRE.1,
            };
            let id = writer.add_place(&place, &["10119"], &aliases).unwrap();
            for (_, number) in numbers.iter().filter(|(street, _)| *street == name) {
                let position = (place.lat, place.lon);
                writer
                    .add_address(id, number, number, "10119", position)
                    .unwrap();
            }
        }
        SearchIndex {
            db: writer.commit().unwrap(),
        }
    }

    #[track_caller]
    fn names(index: &SearchIndex, query: &str) -> Vec<String> {
        let found = index.search(query, CENTRE, 10).unwrap();
        found
            .into_iter()
            .map(|p| format!("{}, {}", p.name, p.district))
            .collect()
    }

    #[test]
    fn exact_beats_prefix_beats_other_then_distance() {
        let index = index(
            &[
                ("Am Tor", "street", "D", 0.0),
                ("Torweg", "street", "D", 1.0),
                ("Tor", "street", "Far", 9.0),
                ("Tor", "street", "Near", 5.0),
                ("Torgasse", "street", "D", 0.5),
            ],
            &[],
        );
        assert_eq!(
            names(&index, "tor"),
            [
                "Tor, Near",
                "Tor, Far",
                "Torgasse, D",
                "Torweg, D",
                "Am Tor, D"
            ]
        );
    }

    #[test]
    fn stops_come_after_equally_good_matches() {
        let index = index(
            &[
                ("Tor", "bus_stop", "Stop", 0.0),
                ("Tor", "taxi", "Taxi", 0.1),
                ("Tor", "square", "Square", 5.0),
                ("Torweg", "street", "D", 0.0),
            ],
            &[],
        );
        // But a stop with the exact name still beats a longer name.
        assert_eq!(
            names(&index, "tor"),
            ["Tor, Square", "Tor, Stop", "Tor, Taxi", "Torweg, D"]
        );
    }

    #[test]
    fn district_or_postcode_narrows_down() {
        let index = index(
            &[
                ("Hauptstraße", "street", "Pankow", 0.0),
                ("Hauptstraße", "street", "Schöneberg", 5.0),
                ("Rathaus", "townhall", "Schöneberg", 5.0),
            ],
            &[],
        );
        assert_eq!(
            names(&index, "hauptstr schöne"),
            ["Hauptstraße, Schöneberg"]
        );
        assert_eq!(
            names(&index, "schöneberg hauptstr"),
            ["Hauptstraße, Schöneberg"]
        );
        assert_eq!(names(&index, "hauptstr 10119").len(), 2);
        // A bare district does not list everything in it.
        assert!(names(&index, "schöneberg").is_empty());
        assert!(names(&index, "schöneberg 10119").is_empty());
    }

    #[test]
    fn house_numbers() {
        let index = index(
            &[
                ("Torstraße", "street", "Mitte", 0.0),
                ("Torstraße", "street", "Köpenick", 9.0),
                ("Straße des 17. Juni", "street", "Tiergarten", 1.0),
            ],
            &[
                ("Torstraße", "1"),
                ("Torstraße", "12"),
                ("Torstraße", "12a"),
                ("Straße des 17. Juni", "135"),
            ],
        );
        for query in ["Torstr 12 Mitte", "torstraße 12 mitte", "mitte torstr. 12"] {
            assert_eq!(names(&index, query)[0], "Torstraße 12, Mitte", "{query}");
        }
        assert_eq!(names(&index, "torstr 12 a")[0], "Torstraße 12a, Mitte");
        assert_eq!(
            names(&index, "torstr 12"),
            [
                "Torstraße 12, Mitte",
                "Torstraße 12, Köpenick",
                "Torstraße 12a, Mitte",
                "Torstraße 12a, Köpenick"
            ]
        );
        assert_eq!(
            names(&index, "str des 17 juni")[0],
            "Straße des 17. Juni, Tiergarten"
        );
        assert_eq!(
            names(&index, "str des 17 juni 135"),
            ["Straße des 17. Juni 135, Tiergarten"]
        );
        // Unknown number: offer the street.
        assert_eq!(names(&index, "torstr 999 mitte"), ["Torstraße, Mitte"]);
    }

    #[test]
    fn house_number_is_not_a_postcode() {
        let index = index(
            &[("Torstraße", "street", "Mitte", 0.0)],
            &[("Torstraße", "10")],
        );
        assert_eq!(names(&index, "torstr 10"), ["Torstraße 10, Mitte"]);
        assert_eq!(names(&index, "torstr 10 10119"), ["Torstraße 10, Mitte"]);
        // An unfinished postcode still shows the street.
        assert_eq!(names(&index, "torstr 1011"), ["Torstraße, Mitte"]);
    }

    #[test]
    fn alternative_names_count_as_much_as_the_name() {
        let index = index(
            &[
                (
                    "Kaufhaus des Westens|KaDeWe|K.D.W.",
                    "shop",
                    "Schöneberg",
                    5.0,
                ),
                ("Apotheke im KaDeWe", "pharmacy", "Schöneberg", 5.0),
                ("Kadewestraße", "street", "D", 1.0),
                ("Kurfürstendamm|Ku'damm", "street", "Halensee", 3.0),
            ],
            &[("Kurfürstendamm", "12")],
        );
        assert_eq!(
            names(&index, "kadewe"),
            [
                "Kaufhaus des Westens, Schöneberg",
                "Kadewestraße, D",
                "Apotheke im KaDeWe, Schöneberg"
            ]
        );
        // Prefixes work on every alternative name, not only the first.
        assert_eq!(names(&index, "k d")[0], "Kaufhaus des Westens, Schöneberg");
        assert_eq!(names(&index, "kade").len(), 3);
        assert_eq!(names(&index, "kudamm 12"), ["Kurfürstendamm 12, Halensee"]);
        // Bars in the query must not match the separators.
        assert!(names(&index, "|").is_empty());
    }

    #[test]
    fn categories() {
        let index = index(
            &[
                ("Far", "cafe", "Kreuzberg, Friedrichshain-Kreuzberg", 5.0),
                ("Near", "coffee", "Mitte", 1.0),
                ("Coffee Street", "street", "Mitte", 0.0),
                ("", "toilets", "Mitte", 2.0),
            ],
            &[],
        );
        let nearby = |query: &str, limit| -> Vec<String> {
            let offers = index.offers(query).unwrap();
            assert_eq!(offers.len(), 1, "{query}");
            let places = index.nearby(&offers[0], CENTRE, limit).unwrap();
            places.into_iter().map(|p| p.name).collect()
        };
        assert_eq!(nearby("coffee", 10), ["Near", "Far"]);
        assert_eq!(nearby("coffee", 1), ["Near"]);
        assert_eq!(nearby("coffee kreuzberg", 10), ["Far"]);
        assert_eq!(nearby("coffee friedrichshain-kreuzberg", 10), ["Far"]);
        // Without a name, but found by category. A search by name still finds only names.
        assert_eq!(nearby("toilets", 10), [""]);
        assert!(names(&index, "toilets").is_empty());
        assert_eq!(names(&index, "coffee"), ["Coffee Street, Mitte"]);
    }

    #[test]
    fn district_of_a_place_from_the_map() {
        let index = index(
            &[
                ("Anna", "cafe", "Mitte", 0.3),
                ("Bert", "bar", "Wedding", 0.1),
                ("Torstraße", "street", "Pankow", 0.0),
            ],
            &[],
        );
        let district = |name: &str, km: f64| {
            let place = Place {
                name: name.into(),
                kind: "pub".into(),
                district: String::new(),
                postcode: String::new(),
                lat: CENTRE.0 + km / 111.0,
                lon: CENTRE.1,
            };
            let found = index.complete(place.clone()).unwrap();
            assert_eq!((&found.name, found.lat), (&place.name, place.lat));
            found.district
        };
        // The same name counts more than the distance.
        assert_eq!(district("ANNA", 0.0), "Mitte");
        assert_eq!(district("Unknown", 0.0), "Wedding");
        assert_eq!(district("", 0.0), "Wedding");
        assert_eq!(district("Anna", 5.0), "");
    }

    #[test]
    fn typing_str_does_not_hide_other_words() {
        let index = index(
            &[
                ("Strandbad", "swimming_area", "D", 0.0),
                ("Castrop", "shop", "D", 0.0),
                ("Castraße", "street", "D", 1.0),
            ],
            &[],
        );
        assert_eq!(names(&index, "str"), ["Strandbad, D"]);
        assert_eq!(names(&index, "castr"), ["Castraße, D", "Castrop, D"]);
        assert_eq!(names(&index, "castr."), ["Castraße, D"]);
    }

    #[test]
    fn odd_input_is_harmless() {
        let index = index(&[("Tor", "street", "D", 0.0)], &[("Tor", "1")]);
        for query in [
            "",
            " ",
            "\"",
            "tor\"*",
            "12",
            "1 1 1",
            "name:",
            "AND OR NOT",
            "%",
            "tor NOT",
        ] {
            index.search(query, CENTRE, 10).unwrap();
        }
        assert_eq!(names(&index, "\"tor\""), ["Tor, D"]);
    }

    #[test]
    fn missing_file_is_an_error() {
        assert!(SearchIndex::open(Path::new("/nonexistent/search.db")).is_err());
    }
}
