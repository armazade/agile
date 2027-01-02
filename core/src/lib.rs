//! Offline place search: text normalisation, the search index and queries on it.

mod category;
mod ffi;
mod index;
mod normalize;
mod search;

pub use category::{Category, CategoryOffer};
pub use ffi::{SearchEngine, SearchError};
pub use index::IndexWriter;
pub use normalize::{matches, normalize, normalize_house_number};
pub use rusqlite::{Error, Result};
pub use search::SearchIndex;

uniffi::setup_scaffolding!();

/// One search result, and one row to index.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Place {
    /// Empty for useful things that have no name, such as most public toilets.
    pub name: String,
    /// "street", "square", "address", or the OSM value such as "restaurant".
    pub kind: String,
    pub district: String,
    pub postcode: String,
    pub lat: f64,
    pub lon: f64,
}
