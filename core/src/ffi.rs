//! What Kotlin sees of this crate.

use std::path::Path;
use std::sync::{Mutex, PoisonError};

use crate::{Place, SearchIndex};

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
        // Searching only reads, so a panic in an earlier search left nothing half-written.
        let index = self.index.lock().unwrap_or_else(PoisonError::into_inner);
        Ok(index.search(&query, (lat, lon), limit as usize)?)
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
