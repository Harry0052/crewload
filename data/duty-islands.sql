-- Java validates overlap before producing ledger rows.
WITH clipped AS (
  SELECT crew, kind, max(start_min,:window_start) AS s, min(end_min,:window_end) AS e
  FROM interval WHERE scenario=:scenario AND crew=:crew
    AND kind IN ('DUTY','TRAVEL') AND start_min < :window_end AND end_min > :window_start
), edges AS (
  SELECT *, CASE WHEN s=lag(e) OVER (ORDER BY s,e) THEN 0 ELSE 1 END AS begins
  FROM clipped
), islands AS (
  SELECT *, sum(begins) OVER (ORDER BY s,e ROWS UNBOUNDED PRECEDING) AS run
  FROM edges
), totals AS (
  SELECT run, sum(e-s) AS duty, sum(CASE WHEN kind='TRAVEL' THEN e-s ELSE 0 END) AS travel
  FROM islands GROUP BY run
)
SELECT coalesce(sum(duty),0), coalesce(sum(travel),0), coalesce(max(duty),0) FROM totals;
