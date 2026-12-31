//! Reads the parts of an OSM extract that search needs, and resolves them to coordinates.

use std::collections::{HashMap, HashSet};
use std::path::Path;

use osmpbf::{Element, ElementReader, RelMemberType, Result};

use crate::tags::{Feature, Tags};

pub type Position = (f64, f64);

/// An administrative or postal area, as an unordered set of border segments.
pub struct Area {
    pub kind: AreaKind,
    pub name: String,
    segments: Vec<(Position, Position)>,
    min: Position,
    max: Position,
}

#[derive(Clone, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum AreaKind {
    /// Holds the OSM `admin_level`.
    District(String),
    Postcode,
}

impl Area {
    /// Even-odd rule, which needs neither ordered rings nor outer/inner roles.
    pub fn contains(&self, (lat, lon): Position) -> bool {
        if lat < self.min.0 || lat > self.max.0 || lon < self.min.1 || lon > self.max.1 {
            return false;
        }
        let crossings = self.segments.iter().filter(|(a, b)| {
            (a.0 > lat) != (b.0 > lat) && lon < (b.1 - a.1) * (lat - a.0) / (b.0 - a.0) + a.1
        });
        crossings.count() % 2 == 1
    }
}

pub struct Extract {
    /// Sorted, so that the same extract always gives the same index.
    pub features: Vec<(Feature, Position)>,
    pub areas: Vec<Area>,
    /// Areas whose border is cut off at the edge of the extract.
    pub incomplete_areas: usize,
}

struct Relation {
    id: i64,
    feature: Option<Feature>,
    area: Option<(AreaKind, String)>,
    ways: Vec<i64>,
    nodes: Vec<i64>,
}

struct Way {
    id: i64,
    feature: Option<Feature>,
    nodes: Vec<i64>,
}

struct Node {
    id: i64,
    feature: Option<Feature>,
    position: Position,
}

/// Relations refer to ways and ways to nodes, but the file stores nodes first. So it is read
/// three times, each time keeping only what the previous pass asked for.
pub fn read(path: &Path, district_levels: &[String]) -> Result<Extract> {
    let relations = collect(path, |element| match element {
        Element::Relation(r) => read_relation(&r, district_levels),
        _ => None,
    })?;

    let wanted: HashSet<i64> = relations.iter().flat_map(|r| &r.ways).copied().collect();
    let ways = collect(path, |element| match element {
        Element::Way(w) => {
            let feature = Feature::from_tags(&w.tags().collect());
            (feature.is_some() || wanted.contains(&w.id())).then(|| Way {
                id: w.id(),
                feature,
                nodes: w.refs().collect(),
            })
        }
        _ => None,
    })?;

    let wanted: HashSet<i64> = (ways.iter().flat_map(|w| &w.nodes))
        .chain(relations.iter().flat_map(|r| &r.nodes))
        .copied()
        .collect();
    let node = |id: i64, tags: Tags, position: Position| {
        let feature = Feature::from_tags(&tags);
        (feature.is_some() || wanted.contains(&id)).then_some(Node {
            id,
            feature,
            position,
        })
    };
    let nodes = collect(path, |element| match element {
        Element::DenseNode(n) => node(n.id(), n.tags().collect(), (n.lat(), n.lon())),
        Element::Node(n) => node(n.id(), n.tags().collect(), (n.lat(), n.lon())),
        _ => None,
    })?;

    Ok(resolve(nodes, ways, relations))
}

/// A line on the map with whatever its tags were turned into.
pub struct Line<T> {
    pub id: i64,
    pub kind: T,
    /// Node id and position. Two lines that share a node are connected there.
    pub nodes: Vec<(i64, Position)>,
}

/// The ways for which `kind` gives something, sorted by id.
pub fn read_lines<T: Send>(
    path: &Path,
    kind: impl Fn(&Tags) -> Option<T> + Sync + Send,
) -> Result<Vec<Line<T>>> {
    let mut ways = collect(path, |element| match element {
        Element::Way(w) => {
            let kind = kind(&w.tags().collect())?;
            Some((w.id(), kind, w.refs().collect::<Vec<i64>>()))
        }
        _ => None,
    })?;
    ways.sort_by_key(|(id, ..)| *id);

    let wanted: HashSet<i64> = ways.iter().flat_map(|(.., refs)| refs).copied().collect();
    let node = |id: i64, position: Position| wanted.contains(&id).then_some((id, position));
    let positions: HashMap<i64, Position> = collect(path, |element| match element {
        Element::DenseNode(n) => node(n.id(), (n.lat(), n.lon())),
        Element::Node(n) => node(n.id(), (n.lat(), n.lon())),
        _ => None,
    })?
    .into_iter()
    .collect();
    let locate = |refs: Vec<i64>| {
        (refs.iter())
            .filter_map(|id| Some((*id, *positions.get(id)?)))
            .collect()
    };
    Ok(ways
        .into_iter()
        .map(|(id, kind, refs)| Line {
            id,
            kind,
            nodes: locate(refs),
        })
        .collect())
}

fn collect<T: Send>(path: &Path, f: impl Fn(Element) -> Option<T> + Sync + Send) -> Result<Vec<T>> {
    ElementReader::from_path(path)?.par_map_reduce(
        |element| f(element).into_iter().collect(),
        Vec::new,
        |mut a: Vec<T>, mut b| {
            // Append the shorter one; the order is fixed later.
            if a.len() < b.len() {
                std::mem::swap(&mut a, &mut b);
            }
            a.append(&mut b);
            a
        },
    )
}

fn read_relation(relation: &osmpbf::Relation, district_levels: &[String]) -> Option<Relation> {
    let tags: Tags = relation.tags().collect();
    let area = match tags.get("boundary") {
        Some(&"administrative") => tags
            .get("admin_level")
            .filter(|level| district_levels.iter().any(|l| l == *level))
            .zip(tags.get("name"))
            .map(|(level, name)| (AreaKind::District(level.to_string()), name.to_string())),
        Some(&"postal_code") => tags
            .get("postal_code")
            .map(|code| (AreaKind::Postcode, code.to_string())),
        _ => None,
    };
    // Other types are bus routes, stop groups and the like.
    let is_place = matches!(
        tags.get("type"),
        Some(&("multipolygon" | "site" | "building" | "boundary"))
    ) && tags.get("boundary") != Some(&"administrative");
    let feature = is_place.then(|| Feature::from_tags(&tags)).flatten();
    if area.is_none() && feature.is_none() {
        return None;
    }
    let members = |kind: RelMemberType| {
        relation
            .members()
            .filter(move |m| m.member_type == kind)
            .map(|m| m.member_id)
            .collect()
    };
    Some(Relation {
        id: relation.id(),
        feature,
        area,
        ways: members(RelMemberType::Way),
        nodes: members(RelMemberType::Node),
    })
}

fn resolve(mut nodes: Vec<Node>, mut ways: Vec<Way>, mut relations: Vec<Relation>) -> Extract {
    nodes.sort_by_key(|n| n.id);
    ways.sort_by_key(|w| w.id);
    relations.sort_by_key(|r| r.id);

    let positions: HashMap<i64, Position> = nodes.iter().map(|n| (n.id, n.position)).collect();
    let locate = |ids: &[i64]| -> Vec<Position> {
        ids.iter()
            .filter_map(|id| positions.get(id).copied())
            .collect()
    };
    let lines: HashMap<i64, &[i64]> = ways.iter().map(|w| (w.id, &w.nodes[..])).collect();

    let mut areas = Vec::new();
    let mut incomplete_areas = 0;
    let mut relation_positions = Vec::new();
    for relation in &relations {
        let lines: Vec<&[i64]> = relation
            .ways
            .iter()
            .filter_map(|id| lines.get(id).copied())
            .collect();
        if let Some((kind, name)) = &relation.area {
            match border(&lines, &positions) {
                Some(segments) => areas.push(area(kind.clone(), name.clone(), segments)),
                None => incomplete_areas += 1,
            }
        }
        let mut points = locate(&relation.nodes);
        points.extend(lines.iter().flat_map(|line| locate(line)));
        relation_positions.push(middle_of_bounds(&points));
    }

    let way_positions: Vec<Option<Position>> = ways
        .iter()
        .map(|way| {
            let points = locate(&way.nodes);
            match way.nodes.first() == way.nodes.last() {
                true => middle_of_bounds(&points),
                false => points.get(points.len() / 2).copied(),
            }
        })
        .collect();

    let nodes = nodes.into_iter().map(|n| (n.feature, Some(n.position)));
    let ways = ways.into_iter().map(|w| w.feature).zip(way_positions);
    let relations = relations
        .into_iter()
        .map(|r| r.feature)
        .zip(relation_positions);
    Extract {
        features: nodes
            .chain(ways)
            .chain(relations)
            .filter_map(|(feature, position)| feature.zip(position))
            .collect(),
        areas,
        incomplete_areas,
    }
}

/// Returns the border segments, or `None` if they do not form closed rings.
fn border(
    lines: &[&[i64]],
    positions: &HashMap<i64, Position>,
) -> Option<Vec<(Position, Position)>> {
    let mut ends: HashMap<i64, usize> = HashMap::new();
    let mut segments = Vec::new();
    for line in lines {
        for id in [line.first()?, line.last()?] {
            *ends.entry(*id).or_default() += 1;
        }
        for pair in line.windows(2) {
            segments.push((*positions.get(&pair[0])?, *positions.get(&pair[1])?));
        }
    }
    let closed = !segments.is_empty() && ends.values().all(|n| n % 2 == 0);
    closed.then_some(segments)
}

fn area(kind: AreaKind, name: String, segments: Vec<(Position, Position)>) -> Area {
    let (min, max) = bounds(segments.iter().map(|(a, _)| *a)).expect("border has segments");
    Area {
        kind,
        name,
        segments,
        min,
        max,
    }
}

fn bounds(points: impl Iterator<Item = Position>) -> Option<(Position, Position)> {
    points.map(|p| (p, p)).reduce(|(min, max), (p, _)| {
        (
            (min.0.min(p.0), min.1.min(p.1)),
            (max.0.max(p.0), max.1.max(p.1)),
        )
    })
}

fn middle_of_bounds(points: &[Position]) -> Option<Position> {
    let (min, max) = bounds(points.iter().copied())?;
    Some(((min.0 + max.0) / 2.0, (min.1 + max.1) / 2.0))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn border_must_be_closed() {
        let positions: HashMap<i64, Position> = [
            (1, (0.0, 0.0)),
            (2, (0.0, 2.0)),
            (3, (2.0, 2.0)),
            (4, (2.0, 0.0)),
        ]
        .into();
        // Two ways in opposite directions, as in real boundary relations.
        let segments = border(&[&[1, 2, 3], &[1, 4, 3]], &positions).unwrap();
        let square = area(AreaKind::Postcode, "x".into(), segments);
        assert!(square.contains((1.0, 1.0)));
        assert!(!square.contains((1.0, 3.0)));
        assert!(!square.contains((-1.0, 1.0)));

        assert!(border(&[&[1, 2, 3]], &positions).is_none());
        assert!(border(&[&[1, 2, 9, 1]], &positions).is_none());
        assert!(border(&[], &positions).is_none());
    }
}
