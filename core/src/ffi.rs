//! What Kotlin sees of this crate.

use std::path::Path;
use std::sync::{Mutex, MutexGuard, PoisonError};

use crate::{Category, CategoryOffer, Place, SearchIndex};

#[derive(Debug, uniffi::Error)]
#[uniffi(flat_error)]
pub enum SearchError {
    Database(rusqlite::Error),
}

impl std::fmt::Display for SearchError {
    fn fmt(&self, f: &mut std::fmt::Formatter) -> std::fmt::Result {
        let Self::Database(error) = self;
        error.fmt(f)
    }
}

impl std::error::Error for SearchError {}

impl From<rusqlite::Error> for SearchError {
    fn from(error: rusqlite::Error) -> Self {
        Self::Database(error)
    }
}

/// See [`Category::kinds`].
#[uniffi::export]
pub fn category_kinds(category: Category) -> Vec<String> {
    category.kinds().iter().map(|k| k.to_string()).collect()
}

/// See [`crate::matches`]. Needs no index, so it also works without the map data.
#[uniffi::export]
pub fn matches(query: String, names: String, area: String) -> bool {
    crate::matches(&query, &names, &area)
}

/// A [`SearchIndex`] that may be called from any thread. Searches run one at a time.
#[derive(uniffi::Object)]
pub struct SearchEngine {
    // A SQLite connection must not be used by two threads at once.
    index: Mutex<SearchIndex>,
}

#[uniffi::export]
impl SearchEngine {
    #[uniffi::constructor]
    pub fn open(path: String) -> Result<Self, SearchError> {
        let index = SearchIndex::open(Path::new(&path))?;
        Ok(Self {
            index: Mutex::new(index),
        })
    }

    /// See [`SearchIndex::search`]. Results are ranked by distance to `(lat, lon)`.
    pub fn search(
        &self,
        query: String,
        lat: f64,
        lon: f64,
        limit: u32,
    ) -> Result<Vec<Place>, SearchError> {
        Ok(self.index().search(&query, (lat, lon), limit as usize)?)
    }

    /// See [`SearchIndex::offers`].
    pub fn offers(&self, query: String) -> Result<Vec<CategoryOffer>, SearchError> {
        Ok(self.index().offers(&query)?)
    }

    /// See [`SearchIndex::nearby`].
    pub fn nearby(
        &self,
        offer: CategoryOffer,
        lat: f64,
        lon: f64,
        limit: u32,
    ) -> Result<Vec<Place>, SearchError> {
        Ok(self.index().nearby(&offer, (lat, lon), limit as usize)?)
    }

    /// See [`SearchIndex::complete`].
    pub fn complete(&self, place: Place) -> Result<Place, SearchError> {
        Ok(self.index().complete(place)?)
    }
}

impl SearchEngine {
    fn index(&self) -> MutexGuard<'_, SearchIndex> {
        // Searching only reads, so a panic in an earlier search left nothing half-written.
        self.index.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn missing_file_is_reported() {
        let error = SearchEngine::open("/nonexistent/search.db".into()).err();
        assert!(error.unwrap().to_string().contains("unable to open"));
    }
}
