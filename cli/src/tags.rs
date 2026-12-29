//! Decides from its tags whether an OSM object belongs in the index, and as what.

use std::collections::HashMap;

pub type Tags<'a> = HashMap<&'a str, &'a str>;

#[derive(Debug, PartialEq)]
pub struct Feature {
    /// The name is empty for the types in `USEFUL_WITHOUT_NAME`.
    pub named: Option<(String, Class)>,
    /// Other names in use today, such as "KaDeWe".
    pub aliases: Vec<String>,
    pub address: Option<Address>,
    pub postcode: Option<String>,
    /// District as tagged, for places outside every known district area.
    pub tagged_district: Option<String>,
}

#[derive(Debug, PartialEq)]
pub enum Class {
    /// Part of a street; streets are mapped as many short ways.
    Street,
    Square,
    /// Holds the OSM value, such as "restaurant".
    Poi(String),
    /// A river or canal, mapped as many ways like a street.
    Waterway(String),
}

#[derive(Debug, PartialEq)]
pub struct Address {
    pub street: String,
    /// The address names a settlement (`addr:place`) instead of a street.
    pub is_place: bool,
    pub number: String,
}

const STREETS: &[&str] = &[
    "motorway",
    "motorway_link",
    "trunk",
    "trunk_link",
    "primary",
    "primary_link",
    "secondary",
    "secondary_link",
    "tertiary",
    "tertiary_link",
    "unclassified",
    "residential",
    "living_street",
    "service",
    "pedestrian",
    "road",
    "busway",
    "track",
    "path",
    "footway",
    "cycleway",
    "bridleway",
    "steps",
];

/// The first key that applies gives the type. An empty list accepts every value.
const POIS: &[(&str, &[&str])] = &[
    ("railway", &["station", "halt", "tram_stop"]),
    ("aeroway", &["aerodrome", "terminal"]),
    ("amenity", &[]),
    ("shop", &[]),
    ("tourism", &[]),
    ("leisure", &[]),
    ("healthcare", &[]),
    ("office", &[]),
    ("craft", &[]),
    ("highway", &["bus_stop"]),
    ("public_transport", &["station"]),
    ("place", &[]),
    ("historic", &[]),
    ("natural", &[]),
    ("landuse", &[]),
    ("man_made", &[]),
    ("club", &[]),
    ("boundary", &["protected_area", "national_park"]),
    ("building", &[]),
];

/// People look for these by type, and most have no name.
const USEFUL_WITHOUT_NAME: &[&str] =
    &["toilets", "atm", "drinking_water", "bicycle_repair_station"];

/// `old_name` is left out: it would lead to renamed streets with no explanation.
const ALIASES: &[&str] = &["alt_name", "short_name", "loc_name", "official_name"];

/// Values that say an object is gone, or give no usable type.
const NOT_A_PLACE: &[&str] = &[
    "no",
    "vacant",
    "disused",
    "abandoned",
    "razed",
    "demolished",
    "proposed",
    "construction",
    "railway",
    "surveillance",
    "monitoring_station",
    "tree",
];

impl Feature {
    pub fn from_tags(tags: &Tags) -> Option<Self> {
        let named = name_and_class(tags).or_else(|| useful_without_name(tags));
        let address = address(tags);
        if named.is_none() && address.is_none() {
            return None;
        }
        let text = |keys: &[&str]| {
            let value = keys.iter().find_map(|key| tags.get(key))?.trim();
            (!value.is_empty()).then(|| value.to_string())
        };
        let aliases = (ALIASES.iter())
            .filter_map(|key| tags.get(key))
            .flat_map(|value| value.split(';'))
            .map(|name| name.trim().to_string())
            .collect();
        Some(Self {
            named,
            aliases,
            address,
            postcode: text(&["addr:postcode", "postal_code"]),
            tagged_district: text(&["addr:suburb", "addr:city"]),
        })
    }
}

fn name_and_class(tags: &Tags) -> Option<(String, Class)> {
    let name = tags.get("name")?.trim();
    if name.is_empty() {
        return None;
    }
    let class = if tags.get("place") == Some(&"square") {
        Class::Square
    } else if tags.get("highway").is_some_and(|v| STREETS.contains(v)) {
        Class::Street
    } else if let Some(kind) = tags
        .get("waterway")
        .filter(|v| ["river", "canal", "stream"].contains(v))
    {
        Class::Waterway(kind.to_string())
    } else {
        Class::Poi(poi_kind(tags)?)
    };
    Some((name.to_string(), class))
}

fn useful_without_name(tags: &Tags) -> Option<(String, Class)> {
    let kind = poi_kind(tags)?;
    let is_public = !matches!(tags.get("access"), Some(&("private" | "no")));
    (is_public && USEFUL_WITHOUT_NAME.contains(&&*kind)).then(|| (String::new(), Class::Poi(kind)))
}

fn poi_kind(tags: &Tags) -> Option<String> {
    POIS.iter().find_map(|(key, accepted)| {
        let value = *tags.get(key)?;
        if NOT_A_PLACE.contains(&value) || !(accepted.is_empty() || accepted.contains(&value)) {
            return None;
        }
        let kind = match value {
            "yes" => key,
            // Railway jargon for a small station; many are mapped as both.
            "halt" => "station",
            _ => value,
        };
        Some(kind.to_string())
    })
}

fn address(tags: &Tags) -> Option<Address> {
    let number = tags.get("addr:housenumber")?.trim();
    let (street, is_place) = match (tags.get("addr:street"), tags.get("addr:place")) {
        (Some(street), _) => (street.trim(), false),
        (None, Some(place)) => (place.trim(), true),
        (None, None) => return None,
    };
    if number.is_empty() || street.is_empty() {
        return None;
    }
    Some(Address {
        street: street.to_string(),
        is_place,
        number: number.to_string(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn class(tags: &[(&'static str, &'static str)]) -> Option<Class> {
        let mut tags: Tags = tags.iter().copied().collect();
        tags.insert("name", "X");
        Feature::from_tags(&tags)?.named.map(|(_, class)| class)
    }

    #[test]
    fn classes() {
        let poi = |kind: &str| Some(Class::Poi(kind.into()));
        assert_eq!(class(&[("highway", "residential")]), Some(Class::Street));
        assert_eq!(
            class(&[("place", "square"), ("highway", "pedestrian")]),
            Some(Class::Square)
        );
        assert_eq!(
            class(&[("waterway", "river")]),
            Some(Class::Waterway("river".into()))
        );
        assert_eq!(
            class(&[("amenity", "cafe"), ("building", "yes")]),
            poi("cafe")
        );
        assert_eq!(class(&[("building", "yes")]), poi("building"));
        // A vacant shop is still a named building.
        assert_eq!(
            class(&[("shop", "vacant"), ("building", "retail")]),
            poi("retail")
        );
        assert_eq!(class(&[("highway", "construction")]), None);
        assert_eq!(class(&[("railway", "stop")]), None);
        assert_eq!(class(&[]), None);
    }

    #[test]
    fn useful_places_need_no_name() {
        let named = |tags: &[(&'static str, &'static str)]| {
            Feature::from_tags(&tags.iter().copied().collect()).and_then(|f| f.named)
        };
        let toilet = Some((String::new(), Class::Poi("toilets".into())));
        assert_eq!(named(&[("amenity", "toilets")]), toilet);
        assert_eq!(named(&[("amenity", "toilets"), ("access", "yes")]), toilet);
        assert_eq!(
            named(&[("amenity", "toilets"), ("access", "private")]),
            None
        );
        assert_eq!(named(&[("amenity", "restaurant")]), None);
    }

    #[test]
    fn aliases() {
        let tags = [
            ("name", "Kottbusser Tor"),
            ("place", "square"),
            ("loc_name", "Kotti; Kottbusser"),
            ("old_name", "Gone"),
        ];
        let feature = Feature::from_tags(&tags.into()).unwrap();
        assert_eq!(feature.aliases, ["Kotti", "Kottbusser"]);
    }

    #[test]
    fn addresses() {
        let parse = |tags: &[(&'static str, &'static str)]| {
            Feature::from_tags(&tags.iter().copied().collect()).and_then(|f| f.address)
        };
        let address = parse(&[("addr:street", "Torstraße"), ("addr:housenumber", "12")]).unwrap();
        assert_eq!((&*address.street, &*address.number), ("Torstraße", "12"));
        assert!(!address.is_place);
        assert!(
            parse(&[("addr:place", "Pfaueninsel"), ("addr:housenumber", "1")])
                .unwrap()
                .is_place
        );
        assert!(parse(&[("addr:housenumber", "12")]).is_none());
    }
}
