//! Builds `streets.db`: every street that can be explored by bike, cut into pieces between
//! junctions.
//!
//! A street is often mapped as several parallel lines: two carriageways, service lanes, bike
//! paths on both sides. GPS cannot tell them apart, and they are one street to a rider. So only
//! one of them counts, and the others are stored as lying *beside* it: riding them counts for it.
//! What has no name never counts itself.
//!
//! Each piece is divided into slots of about 10 m, which is how a phone notes what was ridden.

use std::collections::{BTreeMap, BTreeSet, HashMap};
use std::error::Error;
use std::fs;
use std::hash::{DefaultHasher, Hash, Hasher};
use std::time::Instant;

use rusqlite::{Connection, params};

use crate::build::Areas;
use crate::osm::{self, AreaKind, Line, Position};
use crate::region::Region;
use crate::tags::Tags;

const SLOT_METRES: f64 = 10.0;

/// How far apart parallel lines may be to count as one street. Two carriageways are the
/// furthest apart; a path belongs to a street if GPS could confuse them.
const CARRIAGEWAYS_METRES: f64 = 50.0;
const SAME_NAME_METRES: f64 = 30.0;
const PATH_TO_STREET_METRES: f64 = 25.0;
const PATH_TO_PATH_METRES: f64 = 15.0;

/// Lines count as parallel up to this angle.
const PARALLEL_DEGREES: f64 = 30.0;

/// Paths up to this length that never leave a street only connect it to something.
const CONNECTOR_METRES: f64 = 50.0;

const SCHEMA: &str = "
    PRAGMA journal_mode = OFF;
    PRAGMA synchronous = OFF;
    -- One row. Piece ids mean nothing in a file with another version.
    CREATE TABLE info (version TEXT NOT NULL, snapshot TEXT NOT NULL);
    CREATE TABLE district (id INTEGER PRIMARY KEY, name TEXT NOT NULL, meters REAL NOT NULL);
    -- `shape` is a polyline with six decimals. `district` is null for a piece that does not
    -- count itself, because it lies beside others.
    CREATE TABLE piece (
        id INTEGER PRIMARY KEY,
        way INTEGER NOT NULL,
        slots INTEGER NOT NULL,
        meters REAL NOT NULL,
        district INTEGER REFERENCES district (id),
        shape TEXT NOT NULL
    );
    CREATE INDEX piece_way ON piece (way);
    -- Riding `side_slot` of the piece `side` counts as riding `slot` of `piece`.
    CREATE TABLE beside (
        side INTEGER NOT NULL REFERENCES piece (id),
        side_slot INTEGER NOT NULL,
        piece INTEGER NOT NULL REFERENCES piece (id),
        slot INTEGER NOT NULL,
        PRIMARY KEY (side, side_slot, piece, slot)
    ) WITHOUT ROWID;
    BEGIN;
";

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
enum Class {
    Street,
    /// Counts if it has a name, unless it runs beside a street.
    Path,
    /// Never counts itself, but may run beside a street: driveways, parking aisles, yards.
    Access,
}

#[derive(Debug, Clone, PartialEq)]
struct Kind {
    class: Class,
    name: Option<String>,
    oneway: bool,
}

impl Kind {
    /// `None` if a bike may not go there, or if nobody would call it a street.
    fn from_tags(tags: &Tags) -> Option<Self> {
        let get = |key: &str| tags.get(key).copied().unwrap_or_default();
        let bicycle = get("bicycle");
        let invited = matches!(bicycle, "yes" | "designated" | "permissive");
        let barred = matches!(bicycle, "no" | "private" | "dismount" | "customers")
            || get("motorroad") == "yes"
            || get("area") == "yes"
            || !invited
                && ["access", "vehicle"].iter().any(|key| {
                    !matches!(
                        get(key),
                        "" | "yes" | "permissive" | "destination" | "designated"
                    )
                });
        if barred {
            return None;
        }
        let name = (tags.get("name").map(|name| name.trim().to_string())).filter(|n| !n.is_empty());
        let class = match get("highway") {
            // Not trunk roads and slip roads: they are made for cars.
            "primary" | "secondary" | "tertiary" | "unclassified" | "residential"
            | "living_street" | "road" => Class::Street,
            "pedestrian" | "busway" if invited => Class::Street,
            "cycleway" | "track" => Class::Path,
            // Without a bicycle tag these are mostly pavements and trails.
            "path" | "footway" | "bridleway" if invited => Class::Path,
            "service" if get("service").is_empty() && name.is_some() => Class::Street,
            "service" if get("service").is_empty() && invited => Class::Path,
            "service" => Class::Access,
            _ => return None,
        };
        let oneway = matches!(get("oneway"), "yes" | "-1" | "1");
        Some(Self {
            class,
            name,
            oneway,
        })
    }
}

/// Metres east and north of (0, 0), true to scale near the region's centre.
#[derive(Clone, Copy, Debug, PartialEq)]
struct Xy(f64, f64);

impl Xy {
    fn minus(self, other: Xy) -> Xy {
        Xy(self.0 - other.0, self.1 - other.1)
    }
    fn dot(self, other: Xy) -> f64 {
        self.0 * other.0 + self.1 * other.1
    }
    fn length(self) -> f64 {
        self.0.hypot(self.1)
    }
}

#[derive(Debug)]
struct Piece {
    way: i64,
    kind: Kind,
    shape: Vec<Position>,
    points: Vec<Xy>,
    metres: f64,
    slots: usize,
}

impl Piece {
    fn new(way: i64, kind: Kind, shape: Vec<Position>, scale: f64) -> Self {
        let points: Vec<Xy> = (shape.iter())
            .map(|(lat, lon)| Xy(lon * 111_200.0 * scale, lat * 111_200.0))
            .collect();
        let metres = points.windows(2).map(|p| p[1].minus(p[0]).length()).sum();
        Self {
            way,
            kind,
            shape,
            points,
            metres,
            slots: ((metres / SLOT_METRES).round() as usize).max(1),
        }
    }

    /// The middle of a slot and the direction of the piece there.
    fn slot(&self, slot: usize) -> (Xy, Xy) {
        let mut left = (slot as f64 + 0.5) * self.metres / self.slots as f64;
        for p in self.points.windows(2) {
            let step = p[1].minus(p[0]);
            let length = step.length();
            if left <= length && length > 0.0 {
                let t = left / length;
                let direction = Xy(step.0 / length, step.1 / length);
                return (Xy(p[0].0 + t * step.0, p[0].1 + t * step.1), direction);
            }
            left -= length;
        }
        (self.points[self.points.len() - 1], Xy(1.0, 0.0)) // only by rounding
    }

    /// From one end to the other.
    fn heading(&self) -> Xy {
        self.points[self.points.len() - 1].minus(self.points[0])
    }

    fn is_same_street(&self, other: &Piece) -> bool {
        self.way == other.way || self.kind.name.is_some() && self.kind.name == other.kind.name
    }

    fn middle(&self) -> Position {
        self.shape[self.shape.len() / 2]
    }
}

/// Finds pieces near a point.
#[derive(Default)]
struct Grid {
    cells: HashMap<(i32, i32), Vec<Segment>>,
}

struct Segment {
    piece: usize,
    /// Its first point.
    point: usize,
    /// How far along the piece it starts.
    along: f64,
}

const CELL_METRES: f64 = 50.0; // not less than the longest distance searched

fn cell(p: Xy) -> (i32, i32) {
    (
        (p.0 / CELL_METRES).floor() as i32,
        (p.1 / CELL_METRES).floor() as i32,
    )
}

struct Near {
    piece: usize,
    slot: usize,
    metres: f64,
}

impl Grid {
    fn add(&mut self, index: usize, piece: &Piece) {
        let mut along = 0.0;
        for (i, p) in piece.points.windows(2).enumerate() {
            let (a, b) = (cell(p[0]), cell(p[1]));
            for x in a.0.min(b.0)..=a.0.max(b.0) {
                for y in a.1.min(b.1)..=a.1.max(b.1) {
                    self.cells.entry((x, y)).or_default().push(Segment {
                        piece: index,
                        point: i,
                        along,
                    });
                }
            }
            along += p[1].minus(p[0]).length();
        }
    }

    /// The nearest slot of every piece for which `limit` gives a distance that is not exceeded.
    /// With a `direction`, only what runs parallel to it at that point, not what continues it.
    fn near(
        &self,
        pieces: &[Piece],
        point: Xy,
        direction: Option<Xy>,
        limit: impl Fn(&Piece) -> Option<f64>,
    ) -> Vec<Near> {
        let mut found: BTreeMap<usize, Near> = BTreeMap::new();
        let (cx, cy) = cell(point);
        let around = (cx - 1..=cx + 1).flat_map(|x| (cy - 1..=cy + 1).map(move |y| (x, y)));
        for &Segment {
            piece: index,
            point: i,
            along,
        } in around.filter_map(|c| self.cells.get(&c)).flatten()
        {
            let piece = &pieces[index];
            let Some(limit) = limit(piece) else { continue };
            let start = piece.points[i];
            let step = piece.points[i + 1].minus(start);
            let length = step.length();
            if length == 0.0 {
                continue;
            }
            let t = (point.minus(start).dot(step) / (length * length)).clamp(0.0, 1.0);
            let offset = Xy(start.0 + t * step.0, start.1 + t * step.1).minus(point);
            let metres = offset.length();
            if metres > limit || found.get(&index).is_some_and(|f| f.metres <= metres) {
                continue;
            }
            if let Some(direction) = direction {
                let parallel = direction.dot(step).abs() / length;
                let ahead = offset.dot(direction).abs();
                if parallel < PARALLEL_DEGREES.to_radians().cos() || ahead > metres / 2.0 {
                    continue;
                }
            }
            let slot = (along + t * length) / piece.metres * piece.slots as f64;
            let near = Near {
                piece: index,
                slot: (slot as usize).min(piece.slots - 1),
                metres,
            };
            found.insert(index, near);
        }
        found.into_values().collect()
    }
}

/// A slot of a piece, by its index.
type Slot = (usize, usize);

/// Which pieces count, and which slots of others count for them.
struct Network {
    pieces: Vec<Piece>,
    counts: Vec<bool>,
    /// The first slot lies beside the second.
    beside: BTreeSet<(Slot, Slot)>,
}

fn same_street_limit(a: &Piece, b: &Piece) -> Option<f64> {
    let same = a.kind.name.is_some() && a.kind.name == b.kind.name;
    same.then_some(match a.kind.oneway && b.kind.oneway {
        true => CARRIAGEWAYS_METRES,
        false => SAME_NAME_METRES,
    })
}

/// `pieces` must be sorted as `cut` does. Of parallel ones, the first counts.
fn network(pieces: Vec<Piece>) -> Network {
    // A nameless street is treated like a path: it may only count for something beside it.
    let is_street = |piece: &Piece| piece.kind.class == Class::Street && piece.kind.name.is_some();
    let mut counts = vec![false; pieces.len()];
    let mut beside = BTreeSet::new();

    // Streets beside the same street.
    let mut counting = Grid::default();
    let mut streets = Grid::default();
    for (i, piece) in pieces.iter().enumerate().filter(|(_, p)| is_street(p)) {
        streets.add(i, piece);
        counts[i] = !mostly(piece, |point, direction| {
            let limit = |other: &Piece| same_street_limit(piece, other);
            !counting
                .near(&pieces, point, Some(direction), limit)
                .is_empty()
        });
        if counts[i] {
            counting.add(i, piece);
        }
    }

    // Paths beside a street. Each part of a path belongs to the nearest one only.
    let mut paths = Grid::default(); // those beside a street
    let mut own_paths = Grid::default(); // those that count
    let mut side_paths = Grid::default(); // those beside a path that counts
    let mut host: HashMap<Slot, usize> = HashMap::new();
    for (i, piece) in pieces.iter().enumerate().filter(|(_, p)| !is_street(p)) {
        let hosts: Vec<Option<usize>> = (0..piece.slots)
            .map(|slot| {
                let (point, direction) = piece.slot(slot);
                let near = streets.near(&pieces, point, Some(direction), |_| {
                    Some(PATH_TO_STREET_METRES)
                });
                let nearest = near.iter().min_by(|a, b| a.metres.total_cmp(&b.metres));
                nearest.map(|n| n.piece)
            })
            .collect();
        if hosts.iter().flatten().count() * 2 >= piece.slots {
            paths.add(i, piece);
            for (slot, street) in hosts.iter().enumerate() {
                host.extend(street.map(|street| ((i, slot), street)));
            }
            continue;
        }
        let is_connector = piece.metres <= CONNECTOR_METRES
            && (0..piece.slots).all(|slot| {
                let (point, _) = piece.slot(slot);
                !streets
                    .near(&pieces, point, None, |_| Some(PATH_TO_STREET_METRES))
                    .is_empty()
            });
        if piece.kind.class == Class::Access || is_connector {
            continue;
        }
        let is_double = mostly(piece, |point, direction| {
            !own_paths
                .near(&pieces, point, Some(direction), |_| {
                    Some(PATH_TO_PATH_METRES)
                })
                .is_empty()
        });
        if is_double {
            side_paths.add(i, piece);
        } else if piece.kind.name.is_some() {
            counts[i] = true;
            own_paths.add(i, piece);
        }
    }

    // Seen from the slot that counts, so that none is left out where a street bends.
    let paths_of = |i: usize, slot: usize| -> Vec<Slot> {
        let (point, direction) = pieces[i].slot(slot);
        let near = paths.near(&pieces, point, Some(direction), |_| {
            Some(PATH_TO_STREET_METRES)
        });
        (near.into_iter().map(|n| (n.piece, n.slot)))
            .filter(|path| {
                host.get(path)
                    .is_some_and(|h| pieces[*h].is_same_street(&pieces[i]))
            })
            .collect()
    };
    for (i, piece) in pieces.iter().enumerate().filter(|(i, _)| counts[*i]) {
        for slot in 0..piece.slots {
            let (point, direction) = piece.slot(slot);
            let mut sides: Vec<Slot> = Vec::new();
            if is_street(piece) {
                sides.extend(paths_of(i, slot));
                let limit = |other: &Piece| same_street_limit(piece, other);
                for n in streets.near(&pieces, point, Some(direction), limit) {
                    if !counts[n.piece] {
                        sides.push((n.piece, n.slot));
                        sides.extend(paths_of(n.piece, n.slot));
                    }
                }
            } else {
                let near = side_paths.near(&pieces, point, Some(direction), |_| {
                    Some(PATH_TO_PATH_METRES)
                });
                sides.extend(near.into_iter().map(|n| (n.piece, n.slot)));
            }
            beside.extend(sides.into_iter().map(|side| (side, (i, slot))));
        }
    }
    Network {
        pieces,
        counts,
        beside,
    }
}

/// Whether `test` holds for at least half of the slots.
fn mostly(piece: &Piece, test: impl Fn(Xy, Xy) -> bool) -> bool {
    let yes = (0..piece.slots).filter(|slot| {
        let (point, direction) = piece.slot(*slot);
        test(point, direction)
    });
    yes.count() * 2 >= piece.slots
}

/// Cuts every line where it meets another one, sorted so that `network` prefers what comes first.
fn cut(lines: Vec<Line<Kind>>, scale: f64) -> Vec<Piece> {
    // Yards and driveways do not make a junction.
    let mut uses: HashMap<i64, usize> = HashMap::new();
    for line in lines.iter().filter(|l| l.kind.class != Class::Access) {
        for (id, _) in &line.nodes {
            *uses.entry(*id).or_default() += 1;
        }
    }
    let mut pieces = Vec::new();
    for line in lines {
        let mut shape: Vec<Position> = Vec::new();
        let last = line.nodes.len().saturating_sub(1);
        for (i, (id, position)) in line.nodes.iter().enumerate() {
            shape.push(*position);
            let is_junction = uses.get(id).is_some_and(|n| *n > 1);
            if shape.len() > 1 && (i == last || is_junction) {
                let shape = std::mem::replace(&mut shape, vec![*position]);
                pieces.push(Piece::new(line.id, line.kind.clone(), shape, scale));
            }
        }
    }
    pieces.retain(|p| p.metres > 0.0);

    // All of one carriageway before the other, or some of both would count.
    let mut longest: HashMap<Option<String>, (f64, Xy)> = HashMap::new();
    for piece in &pieces {
        let best = longest
            .entry(piece.kind.name.clone())
            .or_insert((0.0, Xy(0.0, 0.0)));
        if piece.metres > best.0 {
            *best = (piece.metres, piece.heading());
        }
    }
    pieces.sort_by_cached_key(|p| {
        let goes_back = p.kind.oneway && p.heading().dot(longest[&p.kind.name].1) < 0.0;
        let nameless = p.kind.name.is_none(); // last, so that they find what they lie beside
        (
            nameless,
            p.kind.class,
            p.kind.name.clone(),
            goes_back,
            p.way,
        )
    });
    pieces
}

pub fn build_streets(region: &Region) -> Result<(), Box<dyn Error>> {
    let started = Instant::now();
    let failed = |e| format!("{}: {e}", region.extract.display());
    let (level, city) = &region.city;
    let mut levels = region.district_levels.clone();
    levels.push(level.clone());
    let areas = osm::read(&region.extract, &levels).map_err(failed)?.areas;
    let (mut cities, areas): (Vec<_>, Vec<_>) =
        (areas.into_iter()).partition(|a| a.kind == AreaKind::District(level.clone()));
    cities.retain(|a| a.name == *city);
    let city = cities
        .first()
        .ok_or_else(|| format!("no complete area {city}"))?;
    let areas = Areas::new(areas, &region.district_levels);

    let lines = osm::read_lines(&region.extract, Kind::from_tags).map_err(failed)?;
    let network = network(cut(lines, region.center.0.to_radians().cos()));
    write(region, network, |position| {
        let is_inside = city.contains(position);
        is_inside
            .then(|| most_local_district(&areas, position))
            .flatten()
    })?;
    println!(
        "wrote {} ({:.1} MB) in {:.1?}",
        region.streets_db.display(),
        fs::metadata(&region.streets_db)?.len() as f64 / 1e6,
        started.elapsed()
    );
    Ok(())
}

/// District borders often run along a street, where a point may be in neither or only in the
/// larger area. So this also looks a few metres to each side.
fn most_local_district(areas: &Areas, (lat, lon): Position) -> Option<String> {
    const STEP: f64 = 0.0001;
    let around = [
        (0.0, 0.0),
        (STEP, 0.0),
        (-STEP, 0.0),
        (0.0, STEP),
        (0.0, -STEP),
    ];
    let names = around
        .iter()
        .filter_map(|(n, e)| areas.district((lat + n, lon + e)));
    // The first of those with the most levels.
    names.reduce(
        |best, name| match name.matches(", ").count() > best.matches(", ").count() {
            true => name,
            false => best,
        },
    )
}

fn write(
    region: &Region,
    network: Network,
    district: impl Fn(Position) -> Option<String>,
) -> Result<(), Box<dyn Error>> {
    let Network {
        pieces,
        counts,
        beside,
    } = network;
    let districts: Vec<Option<String>> = (pieces.iter().zip(&counts))
        .map(|(piece, counts)| counts.then(|| district(piece.middle())).flatten())
        .collect();
    let mut totals: BTreeMap<&str, f64> = BTreeMap::new();
    for (piece, name) in pieces.iter().zip(&districts) {
        if let Some(name) = name {
            *totals.entry(name).or_default() += piece.metres;
        }
    }
    let beside: Vec<(Slot, Slot)> = (beside.into_iter())
        .filter(|(_, (piece, _))| districts[*piece].is_some())
        .collect();
    let sides: BTreeSet<usize> = beside.iter().map(|((side, _), _)| *side).collect();

    let part = region.streets_db.with_extension("db.part");
    if part.exists() {
        fs::remove_file(&part)?;
    }
    let db = Connection::open(&part)?;
    db.execute_batch(SCHEMA)?;
    let mut version = DefaultHasher::new();
    let mut ids: HashMap<&str, i64> = HashMap::new();
    for (id, (name, metres)) in (1i64..).zip(&totals) {
        ids.insert(name, id);
        db.execute(
            "INSERT INTO district VALUES (?, ?, ?)",
            params![id, name, metres],
        )?;
    }
    for (i, piece) in pieces.iter().enumerate() {
        let district = districts[i].as_deref().map(|name| ids[name]);
        if district.is_none() && !sides.contains(&i) {
            continue;
        }
        let shape = polyline(&piece.shape);
        (i, piece.way, piece.slots, district, &shape).hash(&mut version);
        db.prepare_cached("INSERT INTO piece VALUES (?, ?, ?, ?, ?, ?)")?
            .execute(params![
                i as i64,
                piece.way,
                piece.slots as i64,
                piece.metres,
                district,
                shape
            ])?;
    }
    for ((side, side_slot), (piece, slot)) in &beside {
        (side, side_slot, piece, slot).hash(&mut version);
        db.prepare_cached("INSERT INTO beside VALUES (?, ?, ?, ?)")?
            .execute(params![
                *side as i64,
                *side_slot as i64,
                *piece as i64,
                *slot as i64
            ])?;
    }
    let version = format!("{}-{:016x}", region.snapshot, version.finish());
    db.execute(
        "INSERT INTO info VALUES (?, ?)",
        params![version, region.snapshot],
    )?;
    db.execute_batch("COMMIT; ANALYZE;")?;
    db.close().map_err(|(_, e)| e)?;
    fs::rename(&part, &region.streets_db)?;

    println!(
        "{version}: {} pieces in {} districts, {:.0} km; {} pieces beside them",
        districts.iter().flatten().count(),
        totals.len(),
        totals.values().sum::<f64>() / 1000.0,
        sides.len()
    );
    Ok(())
}

/// Google's polyline encoding, but with six decimals as Valhalla does.
fn polyline(shape: &[Position]) -> String {
    let mut text = String::new();
    let mut last = (0, 0);
    for (lat, lon) in shape {
        let now = ((lat * 1e6).round() as i64, (lon * 1e6).round() as i64);
        for change in [now.0 - last.0, now.1 - last.1] {
            let mut rest = (change << 1) ^ (change >> 63);
            while rest >= 0x20 {
                text.push(char::from((rest & 0x1f | 0x20) as u8 + 63));
                rest >>= 5;
            }
            text.push(char::from(rest as u8 + 63));
        }
        last = now;
    }
    text
}

#[cfg(test)]
mod tests {
    use super::*;

    fn kind(tags: &[(&'static str, &'static str)]) -> Option<Class> {
        Kind::from_tags(&tags.iter().copied().collect()).map(|kind| kind.class)
    }

    #[test]
    fn only_what_a_bike_may_use() {
        let street = Some(Class::Street);
        assert_eq!(kind(&[("highway", "residential")]), street);
        // The bike path beside it is compulsory, and riding that counts for the street.
        assert_eq!(
            kind(&[("highway", "primary"), ("bicycle", "use_sidepath")]),
            street
        );
        assert_eq!(
            kind(&[("highway", "residential"), ("access", "destination")]),
            street
        );
        assert_eq!(
            kind(&[("highway", "residential"), ("access", "private")]),
            None
        );
        assert_eq!(
            kind(&[("highway", "living_street"), ("bicycle", "no")]),
            None
        );
        assert_eq!(kind(&[("highway", "motorway")]), None);
        assert_eq!(kind(&[("highway", "trunk"), ("name", "A")]), None);
        assert_eq!(kind(&[("highway", "trunk"), ("bicycle", "yes")]), None);
        assert_eq!(kind(&[("highway", "primary_link"), ("name", "A")]), None);
        assert_eq!(kind(&[("highway", "primary"), ("motorroad", "yes")]), None);
        assert_eq!(kind(&[("highway", "steps")]), None);
        assert_eq!(kind(&[("highway", "pedestrian")]), None);
        assert_eq!(
            kind(&[("highway", "pedestrian"), ("bicycle", "yes")]),
            street
        );
        assert_eq!(kind(&[("highway", "footway")]), None);
        assert_eq!(
            kind(&[("highway", "footway"), ("bicycle", "yes")]),
            Some(Class::Path)
        );
        assert_eq!(kind(&[("highway", "track")]), Some(Class::Path));
        assert_eq!(kind(&[("highway", "track"), ("vehicle", "no")]), None);
        assert_eq!(kind(&[("highway", "service"), ("name", "Am Hof")]), street);
        let driveway = [
            ("highway", "service"),
            ("service", "driveway"),
            ("name", "Am Hof"),
        ];
        assert_eq!(kind(&driveway), Some(Class::Access));
    }

    /// Class, name, whether it is one-way, and points in metres east and north.
    type Drawn<'a> = (Class, &'a str, bool, &'a [(i32, i32)]);

    /// Points at the same place are the same node.
    fn lines(lines: &[Drawn]) -> Network {
        let line = |(id, (class, name, oneway, points)): (i64, &Drawn)| Line {
            id,
            kind: Kind {
                class: *class,
                name: (!name.is_empty()).then(|| name.to_string()),
                oneway: *oneway,
            },
            nodes: (points.iter())
                .map(|(x, y)| {
                    let position = (f64::from(*y) / 111_200.0, f64::from(*x) / 111_200.0);
                    (i64::from(*x) * 100_000 + i64::from(*y), position)
                })
                .collect(),
        };
        network(cut((1..).zip(lines).map(line).collect(), 1.0))
    }

    impl Network {
        /// Way and length of what counts.
        fn counting(&self) -> Vec<(i64, i64)> {
            let counting = self
                .pieces
                .iter()
                .zip(&self.counts)
                .filter(|(_, counts)| **counts);
            let mut found: Vec<_> = counting
                .map(|(p, _)| (p.way, p.metres.round() as i64))
                .collect();
            found.sort();
            found
        }

        /// How many slots of `piece_way` count when all of `side_way` is ridden.
        fn covered(&self, side_way: i64, piece_way: i64) -> usize {
            let slots = (self.beside.iter())
                .filter(|((side, _), (piece, _))| {
                    self.pieces[*side].way == side_way && self.pieces[*piece].way == piece_way
                })
                .map(|(_, slot)| slot);
            slots.collect::<BTreeSet<_>>().len()
        }
    }

    use Class::{Access, Path, Street};

    #[test]
    fn streets_are_cut_at_junctions() {
        let network = lines(&[
            (Street, "A", false, &[(0, 0), (100, 0), (300, 0)]),
            (Street, "B", false, &[(100, 0), (100, 200)]),
            (Access, "", false, &[(300, 0), (300, 50)]),
        ]);
        assert_eq!(network.counting(), [(1, 100), (1, 200), (2, 200)]);
        // B only starts at A, and the end of A only continues its start.
        assert!(network.beside.is_empty());
    }

    #[test]
    fn two_carriageways_and_their_bike_paths_are_one_street() {
        let network = lines(&[
            (Street, "A", true, &[(0, 0), (300, 0)]),
            (Street, "A", true, &[(300, 40), (0, 40)]),
            (Path, "", false, &[(0, -12), (300, -12)]),
            (Path, "", false, &[(0, 52), (300, 52)]),
            (Access, "", false, &[(0, 58), (300, 58)]),
        ]);
        assert_eq!(network.counting().len(), 1);
        let (way, _) = network.counting()[0];
        for side in (1..=5).filter(|side| *side != way) {
            assert_eq!(network.covered(side, way), 30, "way {side}");
        }
    }

    #[test]
    fn parallel_streets_with_other_names_stay_apart() {
        let network = lines(&[
            (Street, "A", false, &[(0, 0), (300, 0)]),
            (Street, "B", false, &[(0, 20), (300, 20)]),
            // Nearer to A, so it only counts for A.
            (Path, "", false, &[(0, 8), (300, 8)]),
        ]);
        assert_eq!(network.counting(), [(1, 300), (2, 300)]);
        assert_eq!((network.covered(3, 1), network.covered(3, 2)), (30, 0));
    }

    #[test]
    fn a_path_counts_itself_unless_it_runs_beside_something() {
        let network = lines(&[
            (Street, "A", false, &[(0, 0), (300, 0)]),
            (Path, "P", false, &[(150, 100), (150, 400)]),
            (Path, "Q", false, &[(158, 100), (158, 400)]),
            // From the street to the path: only a connection.
            (Path, "R", false, &[(100, 0), (110, 20)]),
            // A yard away from any street.
            (Access, "", false, &[(0, 200), (100, 200)]),
        ]);
        assert_eq!(
            network
                .counting()
                .iter()
                .filter(|(way, _)| *way > 1)
                .count(),
            1
        );
        let covered = network.covered(3, 2) + network.covered(2, 3);
        assert_eq!(covered, 30);
    }

    #[test]
    fn what_has_no_name_only_counts_for_what_it_lies_beside() {
        let network = lines(&[
            (Street, "A", false, &[(0, 0), (300, 0)]),
            (Path, "P", false, &[(0, 500), (300, 500)]),
            // Beside the street and beside the named path.
            (Path, "", false, &[(0, 12), (300, 12)]),
            (Street, "", false, &[(0, -12), (300, -12)]),
            (Path, "", false, &[(0, 510), (300, 510)]),
            (Street, "", false, &[(0, 490), (300, 490)]),
            // An alley and a path away from everything.
            (Street, "", false, &[(0, 200), (300, 200)]),
            (Path, "", false, &[(0, 300), (300, 300)]),
        ]);
        assert_eq!(network.counting(), [(1, 300), (2, 300)]);
        assert_eq!((network.covered(3, 1), network.covered(4, 1)), (30, 30));
        assert_eq!((network.covered(5, 2), network.covered(6, 2)), (30, 30));
        for alone in [7, 8] {
            assert!(
                network
                    .beside
                    .iter()
                    .all(|((side, _), _)| network.pieces[*side].way != alone)
            );
        }
    }

    #[test]
    fn a_path_round_a_bend_leaves_no_slot_out() {
        let network = lines(&[
            (
                Street,
                "A",
                false,
                &[(0, 0), (200, 0), (300, 60), (400, 200)],
            ),
            (
                Path,
                "",
                false,
                &[(0, -12), (203, -12), (308, 51), (411, 194)],
            ),
        ]);
        let street = network.pieces.iter().find(|p| p.way == 1).unwrap();
        assert!(network.covered(2, 1) >= street.slots - 1);
    }

    #[test]
    fn shapes_are_encoded_like_valhalla_does() {
        // The example from Google's description, with six decimals instead of five.
        let shape = [(3.85, -12.02), (4.07, -12.095), (4.3252, -12.6453)];
        assert_eq!(polyline(&shape), "_p~iF~ps|U_ulLnnqC_mqNvxq`@");
    }
}
