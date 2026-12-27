//! Runs `queries.txt` against the index built from the real Berlin extract.

use std::path::Path;

use maps_core::SearchIndex;

/// Map centre, the same as in `scripts/regions/berlin.env`.
const CENTRE: (f64, f64) = (52.5170, 13.3889);

#[test]
fn real_queries_find_the_expected_place() {
    let core = Path::new(env!("CARGO_MANIFEST_DIR"));
    let index = SearchIndex::open(&core.join("../data/berlin/search.db"))
        .expect("needs the Berlin index: run scripts/build-search.sh first");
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
