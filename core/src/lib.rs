//! Offline place search: text normalisation, the search index and queries on it.

mod index;
mod normalize;
mod search;

pub use index::IndexWriter;
pub use normalize::{normalize, normalize_house_number};
pub use rusqlite::{Error, Result};
pub use search::SearchIndex;

uniffi::setup_scaffolding!();

/// One search result, and one row to index.
#[derive(Debug, Clone, PartialEq)]
pub struct Place {
    pub name: String,
    /// "street", "square", "address", or the OSM value such as "restaurant".
    pub kind: String,
    pub district: String,
    pub postcode: String,
    pub lat: f64,
    pub lon: f64,
}

/// M0 check: proves Kotlin can call Rust on the device. Replaced by search in M4.
#[uniffi::export]
pub fn hello(name: String) -> String {
    format!("Hello {name}, from Rust on {}", std::env::consts::ARCH)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hello_handles_non_ascii() {
        assert!(hello("Köpenick".into()).starts_with("Hello Köpenick, from Rust on "));
    }
}
