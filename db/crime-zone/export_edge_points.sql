-- 보행 간선을 5m 간격으로 찍은 표본점(gid,lng,lat). classify_edges.py의 입력이다.
--   psql "$DB_URL" -At -f db/crime-zone/export_edge_points.sql > edge_points.csv
COPY (
    SELECT w.gid, ST_X(p.geom), ST_Y(p.geom)
    FROM ways w,
         LATERAL (
             SELECT (ST_DumpPoints(
                 CASE WHEN ST_Length(w.the_geom::geography) > 6
                      THEN ST_LineInterpolatePoints(w.the_geom, LEAST(1.0, 5.0 / ST_Length(w.the_geom::geography)))
                      ELSE ST_LineInterpolatePoint(w.the_geom, 0.5) END)).geom
         ) p
    WHERE w.the_geom IS NOT NULL
) TO STDOUT WITH CSV;
