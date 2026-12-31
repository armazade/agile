//! Turns the extract into search index rows: joins street segments, merges duplicates and
//! finds the district and postcode of everything.

use std::collections::{BTreeMap, BTreeSet, HashMap};
use std::error::Error;
use std::fs;
use std::time::Instant;

use maps_core::{IndexWriter, Place, normalize, normalize_house_number};

use crate::osm::{self, Area, AreaKind, Position};
use crate::region::Region;
use crate::tags::{Address, Class, Feature};

/// Places with the same name and type closer than this are one place: a tram stop is mapped
/// once per platform, a school once per building.
const SAME_PLACE_METRES: f64 = 300.0;

/// The same for places without a name, where only the type says that they are the same: the
/// doors of one public toilet, but not the cash machines of two banks in one street.
const SAME_UNNAMED_METRES: f64 = 30.0;

type Counts = BTreeMap<String, usize>;

/// All parts of one street in one district.
#[derive(Default)]
struct Street {
    names: Counts,
    aliases: BTreeSet<String>,
    is_square: bool,
    is_place: bool,
    /// One point per mapped piece of the street itself.
    pieces: Vec<Position>,
    postcodes: Counts,
    addresses: Vec<House>,
}

struct Poi {
    place: Place,
    aliases: BTreeSet<String>,
}

struct House {
    number: String,
    postcode: String,
    position: Position,
    /// Not also a shop or the like, so probably the entrance or the building.
    is_plain: bool,
}

pub fn build_index(region: &Region) -> Result<(), Box<dyn Error>> {
    let started = Instant::now();
    let extract = osm::read(&region.extract, &region.district_levels)
        .map_err(|e| format!("{}: {e}", region.extract.display()))?;
    println!(
        "read {} objects and {} areas in {:.1?}; {} areas cut off at the edge",
        extract.features.len(),
        extract.areas.len(),
        started.elapsed(),
        extract.incomplete_areas
    );
    let areas = Areas::new(extract.areas, &region.district_levels);

    // Keyed by normalised name and district, so street names that repeat stay apart.
    let mut streets: BTreeMap<(String, String), Street> = BTreeMap::new();
    let mut pois: BTreeMap<(String, String), Vec<Poi>> = BTreeMap::new();
    let mut without_district = 0;
    for (feature, position) in extract.features {
        let Feature {
            named,
            aliases,
            address,
            postcode,
            tagged_district,
        } = feature;
        // Only happens past the city limits, where the extract is a ragged strip.
        let Some(district) = areas.district(position).or(tagged_district) else {
            without_district += 1;
            continue;
        };
        let postcode = postcode
            .or_else(|| areas.postcode(position))
            .unwrap_or_default();

        if let Some(address) = address {
            let key = (normalize(&address.street), district.clone());
            let street = streets.entry(key).or_default();
            street.add_house(address, &postcode, position, named.is_none());
        }
        let Some((name, class)) = named else { continue };
        let norm = normalize(&name);
        if norm.is_empty() && !name.is_empty() {
            continue; // only punctuation
        }
        let (kind, merges_anywhere) = match class {
            Class::Street | Class::Square => {
                let street = streets.entry((norm, district)).or_default();
                street.add_piece(name, class == Class::Square, postcode, position);
                street.aliases.extend(aliases);
                continue;
            }
            Class::Waterway(kind) => (kind, true),
            Class::Poi(kind) => (kind, false),
        };
        let same = pois.entry((norm, kind.clone())).or_default();
        let place = Place {
            name,
            kind,
            district,
            postcode,
            lat: position.0,
            lon: position.1,
        };
        let aliases = aliases.into_iter().collect();
        add_poi(same, Poi { place, aliases }, merges_anywhere);
    }

    let part = region.search_db.with_extension("db.part");
    if let Some(dir) = part.parent() {
        fs::create_dir_all(dir)?;
    }
    if part.exists() {
        fs::remove_file(&part)?;
    }
    let writer = IndexWriter::create(&part)?;
    let (mut addresses, mut address_only) = (0, 0);
    for ((_, district), street) in &streets {
        address_only += usize::from(street.pieces.is_empty());
        addresses += street.write(&writer, district)?;
    }
    let mut poi_count = 0;
    for Poi { place, aliases } in pois.values().flatten() {
        let aliases: Vec<&str> = aliases.iter().map(String::as_str).collect();
        writer.add_place(place, &[&place.postcode], &aliases)?;
        poi_count += 1;
    }
    writer.finish()?;
    fs::rename(&part, &region.search_db)?;

    println!(
        "{} streets ({address_only} known only from addresses), {addresses} addresses, \
         {poi_count} places; skipped {without_district} objects without a district",
        streets.len()
    );
    println!(
        "wrote {} ({:.1} MB) in {:.1?}",
        region.search_db.display(),
        fs::metadata(&region.search_db)?.len() as f64 / 1e6,
        started.elapsed()
    );
    Ok(())
}

impl Street {
    fn add_piece(&mut self, name: String, is_square: bool, postcode: String, position: Position) {
        *self.names.entry(name).or_default() += 1;
        *self.postcodes.entry(postcode).or_default() += 1;
        self.is_square |= is_square;
        self.pieces.push(position);
    }

    fn add_house(&mut self, address: Address, postcode: &str, position: Position, is_plain: bool) {
        *self.names.entry(address.street).or_default() += 1;
        *self.postcodes.entry(postcode.to_string()).or_default() += 1;
        self.is_place |= address.is_place;
        self.addresses.push(House {
            number: address.number,
            postcode: postcode.to_string(),
            position,
            is_plain,
        });
    }

    /// Returns the number of distinct addresses.
    fn write(&self, writer: &IndexWriter, district: &str) -> maps_core::Result<usize> {
        let kind = match () {
            () if self.is_square => "square",
            () if self.is_place && self.pieces.is_empty() => "locality",
            () => "street",
        };
        let houses: Vec<Position> = self.addresses.iter().map(|a| a.position).collect();
        let (lat, lon) = most_central(match self.pieces.is_empty() {
            true => &houses,
            false => &self.pieces,
        });
        let place = Place {
            name: most_common(&self.names),
            kind: kind.into(),
            district: district.into(),
            postcode: most_common(&self.postcodes),
            lat,
            lon,
        };
        let aliases: Vec<&str> = self.aliases.iter().map(String::as_str).collect();
        let postcodes: Vec<&str> = self.postcodes.keys().map(String::as_str).collect();
        let id = writer.add_place(&place, &postcodes, &aliases)?;

        // The writer keeps the first entry for a number, so the best ones go first.
        let mut houses: Vec<&House> = self.addresses.iter().collect();
        houses.sort_by_key(|house| !house.is_plain);
        let mut distinct: HashMap<String, &House> = HashMap::new();
        for house in &houses {
            distinct
                .entry(normalize_house_number(&house.number))
                .or_insert(house);
        }
        for house in &houses {
            let House {
                number,
                postcode,
                position,
                ..
            } = house;
            writer.add_address(id, number, number, postcode, *position)?;
        }
        // "12-14" can also be found as "12" or "14", unless those exist themselves.
        for house in &houses {
            let House {
                number,
                postcode,
                position,
                ..
            } = house;
            let parts = number.split(['-', '–', '/', ';', ',']).map(str::trim);
            for part in parts.filter(|p| p.starts_with(|c: char| c.is_ascii_digit())) {
                writer.add_address(id, part, number, postcode, *position)?;
            }
        }
        Ok(distinct.len())
    }
}

/// Adds a place, or only its alternative names if the place is already known.
fn add_poi(same: &mut Vec<Poi>, poi: Poi, merges_anywhere: bool) {
    let new = &poi.place;
    let limit = match new.name.is_empty() {
        true => SAME_UNNAMED_METRES,
        false => SAME_PLACE_METRES,
    };
    let known = same.iter_mut().find(|known| {
        let known = &known.place;
        let near = metres((known.lat, known.lon), (new.lat, new.lon)) < limit;
        near || (merges_anywhere && known.district == new.district)
    });
    match known {
        Some(known) => known.aliases.extend(poi.aliases),
        None => same.push(poi),
    }
}

/// Finds the district and postcode of a position.
pub struct Areas {
    /// One list per configured level, most local first.
    districts: Vec<Vec<Area>>,
    postcodes: Vec<Area>,
}

impl Areas {
    pub fn new(areas: Vec<Area>, levels: &[String]) -> Self {
        let (postcodes, districts): (Vec<Area>, Vec<Area>) = areas
            .into_iter()
            .partition(|a| a.kind == AreaKind::Postcode);
        let mut by_level: Vec<Vec<Area>> = levels.iter().map(|_| Vec::new()).collect();
        for area in districts {
            let level = levels
                .iter()
                .position(|l| area.kind == AreaKind::District(l.clone()));
            by_level[level.expect("only configured levels are read")].push(area);
        }
        Self {
            districts: by_level,
            postcodes,
        }
    }

    /// The two most local district names, such as "Prenzlauer Berg, Pankow".
    pub fn district(&self, position: Position) -> Option<String> {
        let mut names: Vec<&str> = (self.districts.iter())
            .filter_map(|level| level.iter().find(|a| a.contains(position)))
            .map(|a| a.name.as_str())
            .collect();
        names.dedup();
        names.truncate(2);
        (!names.is_empty()).then(|| names.join(", "))
    }

    fn postcode(&self, position: Position) -> Option<String> {
        let area = self.postcodes.iter().find(|a| a.contains(position))?;
        Some(area.name.clone())
    }
}

fn most_common(counts: &Counts) -> String {
    let best = counts
        .iter()
        .max_by_key(|(value, n)| (!value.is_empty(), **n));
    best.map(|(value, _)| value.clone()).unwrap_or_default()
}

/// The point closest to the average, so that a curved street's position is on the street.
fn most_central(points: &[Position]) -> Position {
    let n = points.len() as f64;
    let sum = (points.iter()).fold((0.0, 0.0), |sum, p| (sum.0 + p.0, sum.1 + p.1));
    let mean = (sum.0 / n, sum.1 / n);
    let distance = |p: &Position| metres(*p, mean);
    *points
        .iter()
        .min_by(|a, b| distance(a).total_cmp(&distance(b)))
        .expect("a street has a piece or an address")
}

/// Flat approximation, good enough within a city.
fn metres(a: Position, b: Position) -> f64 {
    let north = (a.0 - b.0) * 111_200.0;
    let east = (a.1 - b.1) * 111_200.0 * a.0.to_radians().cos();
    north.hypot(east)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn street_position_is_on_the_street() {
        let curve = [(0.0, 0.0), (1.0, 0.1), (0.0, 1.0)];
        assert!(curve.contains(&most_central(&curve)));
    }

    #[test]
    fn unknown_postcode_loses_to_a_known_one() {
        let counts = Counts::from([("".into(), 9), ("10119".into(), 1)]);
        assert_eq!(most_common(&counts), "10119");
    }

    #[test]
    fn nearby_duplicates_are_merged() {
        let stop = |lat, alias: &str| Poi {
            place: Place {
                name: "Tor".into(),
                kind: "tram_stop".into(),
                district: "Mitte".into(),
                postcode: String::new(),
                lat,
                lon: 13.4,
            },
            aliases: [alias.to_string()].into(),
        };
        let mut stops = Vec::new();
        add_poi(&mut stops, stop(52.5000, "a"), false);
        add_poi(&mut stops, stop(52.5005, "b"), false);
        add_poi(&mut stops, stop(52.5100, "c"), false);
        assert_eq!(stops.len(), 2);
        // The merged stop keeps the alternative names of both.
        assert_eq!(stops[0].aliases, ["a".into(), "b".into()].into());
        // Without a name, only neighbours are the same.
        let mut unnamed = Vec::new();
        for lat in [52.5000, 52.5002, 52.5010] {
            let mut toilet = stop(lat, "");
            toilet.place.name.clear();
            add_poi(&mut unnamed, toilet, false);
        }
        assert_eq!(unnamed.len(), 2);
        // Pieces of one river, far apart.
        add_poi(&mut stops, stop(52.6000, "d"), true);
        assert_eq!(stops.len(), 2);
    }
}
