use std::path::{Path, PathBuf};
use std::{fs, io};

/// The settings of one region, read from `scripts/regions/<name>.env`, which the shell
/// pipeline uses too.
pub struct Region {
    pub extract: PathBuf,
    pub search_db: PathBuf,
    pub streets_db: PathBuf,
    pub center: (f64, f64),
    /// OSM `admin_level` values that name a district, most local first.
    pub district_levels: Vec<String>,
    /// OSM `admin_level` and name of the area whose streets can be explored.
    pub city: (String, String),
    /// Names the state of the map data, such as "berlin-261226".
    pub snapshot: String,
}

impl Region {
    pub fn load(name: &str) -> io::Result<Self> {
        let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("..");
        let path = root.join(format!("scripts/regions/{name}.env"));
        let text = fs::read_to_string(&path)
            .map_err(|e| io::Error::new(e.kind(), format!("{}: {e}", path.display())))?;
        let get = |key: &str| {
            text.lines()
                .find_map(|line| line.strip_prefix(key)?.strip_prefix('='))
                .ok_or_else(|| invalid(format!("{key} missing in {}", path.display())))
        };
        let region = get("REGION")?;
        Ok(Self {
            extract: root.join(format!("data/dl/{}.osm.pbf", get("OSM_SNAPSHOT")?)),
            search_db: root.join(format!("data/{region}/search.db")),
            streets_db: root.join(format!("data/{region}/streets.db")),
            center: parse_position(get("CENTER")?)
                .ok_or_else(|| invalid("CENTER must be \"lat,lon\"".into()))?,
            district_levels: get("DISTRICT_LEVELS")?
                .split(',')
                .map(String::from)
                .collect(),
            city: (get("CITY")?.split_once(','))
                .map(|(level, name)| (level.into(), name.into()))
                .ok_or_else(|| invalid("CITY must be \"level,name\"".into()))?,
            snapshot: get("OSM_SNAPSHOT")?.into(),
        })
    }
}

pub fn parse_position(text: &str) -> Option<(f64, f64)> {
    let (lat, lon) = text.split_once(',')?;
    Some((lat.trim().parse().ok()?, lon.trim().parse().ok()?))
}

fn invalid(message: String) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, message)
}
