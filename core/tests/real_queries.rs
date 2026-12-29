//! Runs `queries.txt` against the index built from the real Berlin extract.

use std::path::Path;

use maps_core::{Category, CategoryOffer, SearchIndex};

/// Map centre, the same as in `scripts/regions/berlin.env`.
const CENTRE: (f64, f64) = (52.5170, 13.3889);

fn open() -> SearchIndex {
    let core = Path::new(env!("CARGO_MANIFEST_DIR"));
    SearchIndex::open(&core.join("../data/berlin/search.db"))
        .expect("needs the Berlin index: run scripts/build-search.sh first")
}

#[test]
fn real_queries_find_the_expected_place() {
    let core = Path::new(env!("CARGO_MANIFEST_DIR"));
    let index = open();
    let queries = std::fs::read_to_string(core.join("tests/queries.txt")).unwrap();

    let mut checked = 0;
    let mut failures = Vec::new();
    for line in queries.lines() {
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let fields: Vec<&str> = line.split('|').map(str::trim).collect();
        let [query, name, district, within] = fields[..] else {
            panic!("expected 4 fields: {line}");
        };
        let results = index
            .search(query, CENTRE, within.parse().unwrap())
            .unwrap();
        if !results
            .iter()
            .any(|p| p.name == name && p.district.contains(district))
        {
            let got: Vec<String> = results
                .iter()
                .map(|p| format!("{} [{}, {}]", p.name, p.kind, p.district))
                .collect();
            failures.push(format!("{line}\n    got: {}", got.join("; ")));
        }
        checked += 1;
    }
    assert!(checked >= 30, "only {checked} queries in queries.txt");
    assert!(failures.is_empty(), "\n{}", failures.join("\n"));
}

#[test]
fn categories_have_places() {
    let index = open();
    for (query, category, area) in [
        ("coffee", Category::Coffee, None),
        ("kaffee", Category::Coffee, None),
        ("pharmacy", Category::Pharmacy, None),
        ("apotheke", Category::Pharmacy, None),
        ("toilets", Category::Toilet, None),
        ("coffee kreuzberg", Category::Coffee, Some("Kreuzberg")),
        ("wc neukölln", Category::Toilet, Some("Neukölln")),
    ] {
        let offers = index.offers(query).unwrap();
        assert_eq!(offers.len(), 1, "{query}: {offers:?}");
        assert_eq!(offers[0].category, category, "{query}");
        assert_eq!(offers[0].area.as_deref(), area, "{query}");
        let places = index.nearby(&offers[0], CENTRE, 20).unwrap();
        assert_eq!(places.len(), 20, "{query}");
        for place in places {
            assert!(category.kinds().contains(&&*place.kind), "{place:?}");
            assert!(place.district.contains(area.unwrap_or("")), "{place:?}");
        }
    }
}

#[test]
fn every_category_is_in_the_data() {
    let index = open();
    for category in Category::ALL {
        let offer = CategoryOffer {
            category,
            area: None,
        };
        let places = index.nearby(&offer, CENTRE, 5).unwrap();
        assert_eq!(places.len(), 5, "{category:?}");
    }
}
