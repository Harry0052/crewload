PRAGMA foreign_keys=ON;
CREATE TABLE scenario (id TEXT PRIMARY KEY);
CREATE TABLE crew (id TEXT PRIMARY KEY);
CREATE TABLE assignment (id TEXT PRIMARY KEY);
CREATE TABLE interval (
  scenario TEXT NOT NULL REFERENCES scenario(id),
  id TEXT NOT NULL,
  crew TEXT NOT NULL REFERENCES crew(id),
  kind TEXT NOT NULL CHECK(kind IN ('DUTY','TRAVEL','OFF_DUTY','UNKNOWN')),
  assignment TEXT REFERENCES assignment(id),
  start_min INTEGER NOT NULL,
  end_min INTEGER NOT NULL,
  CHECK (start_min < end_min),
  CHECK (assignment IS NULL OR kind='DUTY'),
  PRIMARY KEY (scenario,id)
);
CREATE INDEX interval_scenario_crew_start
ON interval(scenario,crew,start_min,end_min);
