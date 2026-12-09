-- classify_edges.py 결과(gid,grade)에 간선 중점 좌표를 붙여 적재용 CSV(gid,grade,lng,lat)를 만든다.
-- 간선 gid는 DB마다 다를 수 있어 좌표까지 넣은 CSV를 운영 DB에 적재한다(load.sql).
--   psql "$DB_URL" -At -f db/crime-zone/export_zone_csv.sql < edge_grades.csv > crime_zone.csv
CREATE TEMP TABLE _edge_grade (gid BIGINT PRIMARY KEY, grade INT NOT NULL);
\copy _edge_grade FROM pstdin WITH (FORMAT csv, HEADER true)
\copy (SELECT g.gid, g.grade, round(ST_X(m)::numeric, 7) AS lng, round(ST_Y(m)::numeric, 7) AS lat FROM _edge_grade g JOIN ways w ON w.gid = g.gid, LATERAL ST_LineInterpolatePoint(w.the_geom, 0.5) m ORDER BY g.gid) TO STDOUT WITH (FORMAT csv, HEADER true)
