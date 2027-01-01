//! Builds the search index and the list of rideable streets on the laptop, and queries and
//! benchmarks the index.

mod build;
mod osm;
mod region;
mod streets;
mod tags;

use std::error::Error;
use std::path::Path;
use std::process::ExitCode;
use std::time::{Duration, Instant};
use std::{env, fs};

use maps_core::{Category, CategoryOffer, Place, SearchIndex};

use crate::region::{Region, parse_position};

const USAGE: &str = "usage:
  cli build-index [--region NAME]
  cli build-streets [--region NAME]
  cli search QUERY [--near LAT,LON] [--region NAME]
  cli nearby CATEGORY [--near LAT,LON] [--region NAME]
  cli categories
  cli bench [--region NAME]";

const RESULTS: usize = 10;

fn main() -> ExitCode {
    match run(env::args().skip(1).collect()) {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            eprintln!("{error}");
            ExitCode::FAILURE
        }
    }
}

fn run(mut args: Vec<String>) -> Result<(), Box<dyn Error>> {
    let region = take_option(&mut args, "--region")?;
    let region = Region::load(region.as_deref().unwrap_or("berlin"))?;
    let near = match take_option(&mut args, "--near")? {
        Some(text) => parse_position(&text).ok_or("--near needs LAT,LON")?,
        None => region.center,
    };
    let args: Vec<&str> = args.iter().map(String::as_str).collect();
    match args[..] {
        ["build-index"] => build::build_index(&region),
        ["build-streets"] => streets::build_streets(&region),
        ["search", query] => search(&region, query, near),
        ["nearby", query] => nearby(&region, query, near),
        ["categories"] => {
            categories();
            Ok(())
        }
        ["bench"] => bench(&region),
        _ => Err(USAGE.into()),
    }
}

/// Removes `name VALUE` from the arguments and returns the value.
fn take_option(args: &mut Vec<String>, name: &str) -> Result<Option<String>, String> {
    let Some(i) = args.iter().position(|a| a == name) else {
        return Ok(None);
    };
    if i + 1 == args.len() {
        return Err(format!("{name} needs a value"));
    }
    args.remove(i);
    Ok(Some(args.remove(i)))
}

fn open(region: &Region) -> Result<SearchIndex, String> {
    SearchIndex::open(&region.search_db)
        .map_err(|e| format!("{}: {e}; run build-index first", region.search_db.display()))
}

fn search(region: &Region, query: &str, near: (f64, f64)) -> Result<(), Box<dyn Error>> {
    let index = open(region)?;
    let started = Instant::now();
    let offers = index.offers(query)?;
    let places = index.search(query, near, RESULTS)?;
    let elapsed = started.elapsed();
    for offer in &offers {
        println!("> {}", describe(offer));
    }
    print_places(&places);
    println!("{} results in {elapsed:.1?}", places.len());
    Ok(())
}

/// Lists the places of the first category that `query` offers, such as "coffee kreuzberg".
fn nearby(region: &Region, query: &str, near: (f64, f64)) -> Result<(), Box<dyn Error>> {
    let index = open(region)?;
    let offers = index.offers(query)?;
    let offer = offers.first().ok_or("no such category")?;
    let started = Instant::now();
    let places = index.nearby(offer, near, RESULTS)?;
    let elapsed = started.elapsed();
    println!("> {}", describe(offer));
    print_places(&places);
    println!("{} results in {elapsed:.1?}", places.len());
    Ok(())
}

/// Lists each category with its OSM types, such as "fast_food fast_food". Read by `build-style.py`.
/// The names are those of the app's categories in lower case.
fn categories() {
    for category in Category::ALL {
        let mut name = String::new();
        for c in format!("{category:?}").chars() {
            if c.is_uppercase() && !name.is_empty() {
                name.push('_');
            }
            name.extend(c.to_lowercase());
        }
        println!("{name} {}", category.kinds().join(" "));
    }
}

fn describe(offer: &CategoryOffer) -> String {
    let area = offer.area.as_deref().unwrap_or("everywhere");
    format!("{:?}, {area}", offer.category)
}

fn print_places(places: &[Place]) {
    for p in places {
        println!(
            "{:<40} {:<16} {:<36} {:<6} {:.5},{:.5}",
            p.name, p.kind, p.district, p.postcode, p.lat, p.lon
        );
    }
}

/// Types every query in `queries.txt` letter by letter and reports the time per keystroke,
/// then lists every category.
fn bench(region: &Region) -> Result<(), Box<dyn Error>> {
    const ROUNDS: usize = 5;
    if cfg!(debug_assertions) {
        println!("warning: not a release build, use cargo run --release");
    }
    let path = Path::new(env!("CARGO_MANIFEST_DIR")).join("../core/tests/queries.txt");
    let text = fs::read_to_string(path)?;
    let queries = (text.lines())
        .filter(|line| !line.is_empty() && !line.starts_with('#'))
        .filter_map(|line| line.split('|').next());
    let keystrokes: Vec<&str> = queries
        .map(str::trim)
        .flat_map(|q| q.char_indices().map(|(i, c)| &q[..i + c.len_utf8()]))
        .collect();

    let index = open(region)?;
    let mut times: Vec<(Duration, &str)> = Vec::new();
    for _ in 0..ROUNDS {
        for typed in &keystrokes {
            let started = Instant::now();
            index.offers(typed)?;
            index.search(typed, region.center, RESULTS)?;
            times.push((started.elapsed(), typed));
        }
    }
    times.sort();
    let percentile = |p: usize| times[(times.len() - 1) * p / 100].0;
    println!("{} keystrokes, {ROUNDS} rounds", keystrokes.len());
    for p in [50, 90, 95, 99] {
        println!("p{p}  {:.2?}", percentile(p));
    }
    println!("max  {:.2?}", percentile(100));

    let mut slowest: Vec<&str> = times.iter().rev().take(40).map(|(_, q)| *q).collect();
    let mut seen = std::collections::HashSet::new();
    slowest.retain(|q| seen.insert(*q));
    println!("slowest: {slowest:?}");

    let mut times: Vec<(Duration, Category)> = Vec::new();
    for _ in 0..ROUNDS {
        for category in Category::ALL {
            let offer = CategoryOffer {
                category,
                area: None,
            };
            let started = Instant::now();
            index.nearby(&offer, region.center, RESULTS)?;
            times.push((started.elapsed(), category));
        }
    }
    times.sort_by_key(|(time, _)| *time);
    let (slowest, category) = times[times.len() - 1];
    println!(
        "categories: median {:.2?}, max {slowest:.2?} ({category:?})",
        times[times.len() / 2].0
    );
    Ok(())
}
