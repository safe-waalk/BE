package com.safewalk.route;

import com.safewalk.config.ApiException;
import com.safewalk.config.ErrorCode;
import com.safewalk.route.dto.Coordinate;
import com.safewalk.route.dto.RefugePoint;
import com.safewalk.route.dto.RouteResponse;
import com.safewalk.route.dto.RouteShelter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
public class RouteService {

    private static final Logger log = LoggerFactory.getLogger(RouteService.class);

    static final double MAX_SNAP_DISTANCE_M = 500.0;

    /** 도보 귀갓길로 보기 어려운 거리. 서울 전역 그래프에서 과도한 탐색을 막는 상한이기도 하다. */
    static final double MAX_ROUTE_DISTANCE_M = 20_000.0;
    // 탐색 범위: 출발·도착을 감싼 사각형에 여유를 둔다. 1차에서 길이 없으면 넓혀서 한 번 더 찾는다.
    private static final double FIRST_MARGIN_MIN_M = 1_000.0;
    private static final double FIRST_MARGIN_RATIO = 0.25;
    private static final double FIRST_MARGIN_MAX_M = 2_500.0;
    // 2차 범위는 상한을 둔다. 없으면 먼 요청이 서울 전역 그래프로 pgr_dijkstra를 돌려 DB를 오래 붙잡는다.
    private static final double SECOND_MARGIN_MIN_M = 2_000.0;
    private static final double SECOND_MARGIN_RATIO = 0.5;
    private static final double SECOND_MARGIN_MAX_M = 4_000.0;

    private static final double SHELTER_RADIUS_M = 150.0;
    private static final int SHELTER_LIMIT = 20;

    private static final double REFUGE_SEARCH_RADIUS_M = 1000.0;
    private static final double REFUGE_BASE_RADIUS_M = 100.0;
    private static final double REFUGE_MIN_RISE_M = 3.0;
    // 연결성은 탐색 반경보다 조금 넓은 범위의 간선으로만 판단한다(서울 전역 연결 요소 계산을 피함).
    private static final double REFUGE_COMPONENT_MARGIN_M = 1_000.0;

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // 야간: 20시 ~ 다음 날 6시 (서울 시각)
    private static final LocalTime NIGHT_START = LocalTime.of(20, 0);
    private static final LocalTime NIGHT_END = LocalTime.of(6, 0);

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final TransactionTemplate routeTransaction;
    /** 경로 탐색 쿼리만의 시간 상한. 다른 쿼리는 전역 상한(spring.jdbc.template.query-timeout)을 그대로 쓴다 */
    private final Duration routeStatementTimeout;
    private final Clock clock;
    /** 본 연결망(꼭짓점이 가장 많은 연결 요소) 번호. 첫 요청에서 한 번 읽어 둔다. 비어 있으면 component 정보가 없는 DB */
    private volatile Optional<Long> mainComponent;

    @Autowired
    public RouteService(NamedParameterJdbcTemplate jdbcTemplate,
                        PlatformTransactionManager transactionManager,
                        @Value("${safewalk.route.statement-timeout:${SAFEWALK_ROUTE_STATEMENT_TIMEOUT:5s}}")
                        Duration routeStatementTimeout) {
        this(jdbcTemplate, transactionManager, routeStatementTimeout, Clock.system(SEOUL));
    }

    RouteService(NamedParameterJdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager,
                 Duration routeStatementTimeout, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.routeTransaction = new TransactionTemplate(transactionManager);
        this.routeTransaction.setReadOnly(true);
        this.routeTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.routeStatementTimeout = routeStatementTimeout;
        this.clock = clock;
    }

    /** pgr_dijkstra('...')의 문자열 리터럴 안에 넣을 SQL. 안쪽 작은따옴표를 두 번 써서 이스케이프한다 */
    static String sqlLiteralBody(String sql) {
        return sql.replace("'", "''");
    }

    static boolean isNight(LocalTime t) {
        return !t.isBefore(NIGHT_START) || t.isBefore(NIGHT_END);
    }

    public RouteResponse findRoute(
            double startLat, double startLng,
            double endLat, double endLng,
            String mode) {
        return findRoute(startLat, startLng, endLat, endLng, mode, false);
    }

    /**
     * @param rainAlert 호우 경보 중이면 true. 안전(SAFE) 경로도 침수 흔적 구역을 피한다
     */
    public RouteResponse findRoute(
            double startLat, double startLng,
            double endLat, double endLng,
            String mode, boolean rainAlert) {
        // 입력만으로 판단하는 검사는 DB에 닿기 전에 한다
        double straightM = SearchEnvelope.distanceMeters(startLat, startLng, endLat, endLng);
        if (straightM > MAX_ROUTE_DISTANCE_M) {
            throw new ApiException(ErrorCode.TOO_FAR,
                    "도보 경로는 직선거리 %dkm 이내에서만 찾을 수 있습니다".formatted((int) (MAX_ROUTE_DISTANCE_M / 1000)));
        }
        // 트랜잭션 밖에서 먼저 읽어 둔다(component 컬럼이 없는 DB면 그 오류가 경로 트랜잭션을 깨뜨리지 않도록)
        mainComponent();
        // 시간 초과(SQLState 57014)는 QueryTimeoutException 등으로 그대로 올려 전역 처리기가 503 QUERY_TIMEOUT으로 답한다
        return routeTransaction.execute(status -> {
            applyRouteSessionSettings();
            return findRouteInTransaction(startLat, startLng, endLat, endLng, mode, rainAlert);
        });
    }

    /**
     * 경로 탐색 트랜잭션 안에서만 유효한 설정(set_config(..., is_local := true) = SET LOCAL).
     * - statement_timeout: 경로 쿼리 전용 상한. 트랜잭션이 끝나면 풀의 연결은 원래 값으로 돌아간다.
     * - jit off: pgr_* 결과 행 수를 1000으로 추정해 계획 비용이 JIT 기준을 넘는데, 실제 행은 수백 개라
     *   JIT 컴파일(수백 ms)이 실행 시간보다 길다.
     */
    private void applyRouteSessionSettings() {
        jdbcTemplate.queryForList(
                "SELECT set_config('statement_timeout', :timeout, true), set_config('jit', 'off', true)",
                new MapSqlParameterSource("timeout", String.valueOf(Math.max(1, routeStatementTimeout.toMillis()))));
    }

    private RouteResponse findRouteInTransaction(
            double startLat, double startLng,
            double endLat, double endLng,
            String mode, boolean rainAlert) {

        double straightM = SearchEnvelope.distanceMeters(startLat, startLng, endLat, endLng);

        Snap source = findNearestNode(startLat, startLng);
        Snap target = findNearestNode(endLat, endLng);
        long sourceId = source.nodeId();
        long targetId = target.nodeId();
        if (!inSameComponent(source, target)) {
            // 본 연결망에만 스냅하므로 생기지 않아야 하지만, 서로 다른 연결 요소면 어느 범위로 찾아도 길이 없다
            throw new ApiException(ErrorCode.ROUTE_NOT_FOUND, "두 지점 사이 경로를 찾을 수 없습니다");
        }
        if (sourceId == targetId) {
            throw new ApiException(ErrorCode.TOO_CLOSE, "출발지와 도착지가 너무 가깝습니다");
        }

        // mode는 컨트롤러에서 이미 RouteMode 값으로 검증됨
        RouteMode routeMode = RouteMode.valueOf(mode);

        List<RouteEdge> edges = findRouteEdges(routeMode, rainAlert, sourceId, targetId, SearchEnvelope.around(
                startLat, startLng, endLat, endLng,
                Math.min(FIRST_MARGIN_MAX_M, Math.max(FIRST_MARGIN_MIN_M, straightM * FIRST_MARGIN_RATIO))));
        if (edges.isEmpty()) {
            edges = findRouteEdges(routeMode, rainAlert, sourceId, targetId, SearchEnvelope.around(
                    startLat, startLng, endLat, endLng,
                    Math.min(SECOND_MARGIN_MAX_M, Math.max(SECOND_MARGIN_MIN_M, straightM * SECOND_MARGIN_RATIO))));
        }
        if (edges.isEmpty()) {
            throw new ApiException(ErrorCode.ROUTE_NOT_FOUND, "두 지점 사이 경로를 찾을 수 없습니다");
        }

        List<Coordinate> coordinates = RouteAssembler.mergeCoordinates(edges);
        List<RouteShelter> shelters = routeMode == RouteMode.HEAT
                ? findSheltersAlongRoute(coordinates)
                : List.of();
        RefugePoint refuge = routeMode == RouteMode.RAIN
                ? findRefuge(startLat, startLng, sourceId, endLat, endLng, targetId)
                : null;

        return new RouteResponse(
                coordinates,
                RouteAssembler.totalDistanceMeters(edges),
                RouteAssembler.estimatedSafetyScore(edges),
                RouteAssembler.exposure(edges),
                shelters,
                refuge);
    }

    /**
     * pgr_dijkstra 결과를 간선 단위로 묶어 돌려준다. 각 간선의 형상점은 진행 방향으로 정렬된다.
     * pgr_dijkstra의 각 행은 (node, 그 node에서 다음 node로 가는 edge)이고 마지막 행의 edge는 -1이다.
     * directed := false라 간선을 target→source로 지날 수 있으므로, node가 source가 아니면 ST_Reverse로 뒤집는다.
     */
    private List<RouteEdge> findRouteEdges(RouteMode routeMode, boolean rainAlert, long sourceId, long targetId, SearchEnvelope envelope) {
        String sql = """
                WITH route AS (
                    SELECT seq, node, edge
                    FROM pgr_dijkstra('%s', :source, :target, directed := false)
                ),
                route_edges AS (
                    SELECT
                        r.seq,
                        w.gid,
                        COALESCE(w.length_m, ST_Length(w.the_geom::geography)) AS length_m,
                        COALESCE(w.shade_ratio, 0) AS shade_ratio,
                        COALESCE(w.in_flood_zone, false) AS in_flood_zone,
                        COALESCE(w.underpass, 'NONE') <> 'NONE' AS underpass,
                        w.safety_score,
                        CASE WHEN r.node = w.source THEN w.the_geom ELSE ST_Reverse(w.the_geom) END AS geom
                    FROM route r
                    JOIN ways w ON w.gid = r.edge
                )
                SELECT
                    e.seq, e.gid, e.length_m, e.shade_ratio, e.in_flood_zone, e.underpass, e.safety_score,
                    ST_Y(p.geom) AS lat,
                    ST_X(p.geom) AS lng
                FROM route_edges e
                CROSS JOIN LATERAL ST_DumpPoints(e.geom) AS p
                ORDER BY e.seq, p.path[1]
                """.formatted(sqlLiteralBody(routeMode.edgesSql(envelope, isNight(LocalTime.now(clock.withZone(SEOUL))), rainAlert)));

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("source", sourceId)
                .addValue("target", targetId);

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, params);

        List<RouteEdge> edges = new ArrayList<>();
        long currentSeq = Long.MIN_VALUE;
        List<Coordinate> points = null;
        for (Map<String, Object> row : rows) {
            long seq = ((Number) row.get("seq")).longValue();
            if (seq != currentSeq) {
                points = new ArrayList<>();
                edges.add(new RouteEdge(
                        ((Number) row.get("gid")).longValue(),
                        ((Number) row.get("length_m")).doubleValue(),
                        ((Number) row.get("shade_ratio")).doubleValue(),
                        (Boolean) row.get("in_flood_zone"),
                        (Boolean) row.get("underpass"),
                        row.get("safety_score") == null ? null : ((Number) row.get("safety_score")).doubleValue(),
                        points));
                currentSeq = seq;
            }
            double lat = ((Number) row.get("lat")).doubleValue();
            double lng = ((Number) row.get("lng")).doubleValue();
            points.add(new Coordinate(lat, lng));
        }
        return edges;
    }

    /**
     * 경로 선형을 WKT 하나로. 좌표가 하나뿐이면 POINT. 좌표는 서버가 DB에서 읽은 double이다.
     * 소수 7자리(약 1cm)로 적는다.
     */
    static String routeWkt(List<Coordinate> coordinates) {
        if (coordinates.size() == 1) {
            Coordinate c = coordinates.get(0);
            return String.format(Locale.ROOT, "POINT(%.7f %.7f)", c.lng(), c.lat());
        }
        StringBuilder sb = new StringBuilder("LINESTRING(");
        for (int i = 0; i < coordinates.size(); i++) {
            Coordinate c = coordinates.get(i);
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(String.format(Locale.ROOT, "%.7f %.7f", c.lng(), c.lat()));
        }
        return sb.append(')').toString();
    }

    /** 경로 선형에서 SHELTER_RADIUS_M 이내 무더위쉼터를 가까운 순으로. 경로는 선형 하나(WKT)로 넘긴다. */
    private List<RouteShelter> findSheltersAlongRoute(List<Coordinate> coordinates) {
        if (coordinates.isEmpty()) {
            return List.of();
        }
        String sql = """
                WITH route AS (
                    SELECT ST_GeomFromText(:routeWkt, 4326)::geography AS geog
                )
                SELECT
                    s.id, s.name,
                    ST_Y(s.geom) AS lat,
                    ST_X(s.geom) AS lng,
                    ST_Distance(s.geom::geography, route.geog) AS distance_m
                FROM cooling_shelter s, route
                WHERE ST_DWithin(s.geom::geography, route.geog, :radius)
                ORDER BY distance_m
                LIMIT %d
                """.formatted(SHELTER_LIMIT);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("routeWkt", routeWkt(coordinates))
                .addValue("radius", SHELTER_RADIUS_M);

        return jdbcTemplate.query(sql, params, (ResultSet rs, int rowNum) -> new RouteShelter(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getDouble("lat"),
                rs.getDouble("lng"),
                rs.getDouble("distance_m")
        ));
    }

    /**
     * 출발지가 침수 흔적 구역 안이면 출발지 기준, 아니고 도착지가 구역 안이면 도착지 기준으로 대피 지점을 찾는다.
     * 둘 다 구역 밖이면 null.
     */
    private RefugePoint findRefuge(double startLat, double startLng, long sourceId,
                                   double endLat, double endLng, long targetId) {
        if (isInFloodZone(startLat, startLng)) {
            return findRefugeNear(startLat, startLng, sourceId);
        }
        if (isInFloodZone(endLat, endLng)) {
            return findRefugeNear(endLat, endLng, targetId);
        }
        return null;
    }

    private boolean isInFloodZone(double lat, double lng) {
        String sql = """
                SELECT EXISTS (
                    SELECT 1 FROM flood_trace
                    WHERE ST_Intersects(geom, ST_SetSRID(ST_MakePoint(:lng, :lat), 4326))
                )
                """;

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("lat", lat)
                .addValue("lng", lng);

        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(sql, params, Boolean.class));
    }

    /**
     * 기준 지점에서 REFUGE_SEARCH_RADIUS_M 안의 꼭짓점 중
     * (a) 어떤 침수 흔적 폴리곤에도 들지 않고
     * (b) 기준 지점 주변 고도(반경 REFUGE_BASE_RADIUS_M 안 꼭짓점 고도 평균)보다 REFUGE_MIN_RISE_M 이상 높은
     * 가장 가까운 꼭짓점. 없으면 null — 조건에 맞지 않는 점을 대신 내놓지 않는다.
     * (c) 기준 지점이 스냅된 꼭짓점(baseNodeId)과 같은 연결 컴포넌트여야 한다 — 걸어서 갈 수 없는 점은 내놓지 않는다.
     */
    private RefugePoint findRefugeNear(double lat, double lng, long baseNodeId) {
        String sql = """
                WITH cc AS (
                    SELECT node, component
                    FROM pgr_connectedComponents(
                        'SELECT gid AS id, source, target, cost, reverse_cost FROM ways WHERE the_geom && %s')
                ),
                reachable AS (
                    SELECT node FROM cc
                    WHERE component = (SELECT component FROM cc WHERE node = :baseNode)
                ),
                p AS (
                    SELECT ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography AS geog
                ),
                base AS (
                    SELECT AVG(v.elevation_m) AS elevation_m
                    FROM ways_vertices_pgr v, p
                    WHERE ST_DWithin(v.the_geom::geography, p.geog, :baseRadius)
                )
                SELECT
                    v.lat, v.lon, v.elevation_m,
                    ST_Distance(v.the_geom::geography, p.geog) AS distance_m
                FROM ways_vertices_pgr v, p, base
                WHERE ST_DWithin(v.the_geom::geography, p.geog, :searchRadius)
                  AND v.elevation_m >= base.elevation_m + :minRise
                  AND v.id IN (SELECT node FROM reachable)
                  AND NOT EXISTS (
                      SELECT 1 FROM flood_trace f WHERE ST_Intersects(f.geom, v.the_geom)
                  )
                ORDER BY distance_m
                LIMIT 1
                """.formatted(SearchEnvelope.around(lat, lng, REFUGE_SEARCH_RADIUS_M + REFUGE_COMPONENT_MARGIN_M).toSql());

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("lat", lat)
                .addValue("lng", lng)
                .addValue("baseRadius", REFUGE_BASE_RADIUS_M)
                .addValue("searchRadius", REFUGE_SEARCH_RADIUS_M)
                .addValue("minRise", REFUGE_MIN_RISE_M)
                .addValue("baseNode", baseNodeId);

        List<RefugePoint> refuges = jdbcTemplate.query(sql, params, (ResultSet rs, int rowNum) -> new RefugePoint(
                rs.getDouble("lat"),
                rs.getDouble("lon"),
                rs.getDouble("elevation_m"),
                rs.getDouble("distance_m")
        ));
        return refuges.isEmpty() ? null : refuges.get(0);
    }

    /**
     * 본 연결망 번호. ways_vertices_pgr.component(pgr_connectedComponents 결과)에서 꼭짓점이 가장 많은 요소를 고른다.
     * 그래프는 적재 때만 바뀌므로 프로세스당 한 번만 계산한다(component 인덱스만 읽어 수십 ms).
     * component 컬럼이 없거나 비어 있는 DB(옛 스키마)면 빈 값 — 이때는 연결 요소를 가리지 않고 스냅한다.
     */
    Optional<Long> mainComponent() {
        Optional<Long> cached = mainComponent;
        if (cached != null) {
            return cached;
        }
        Optional<Long> found;
        try {
            List<Long> rows = jdbcTemplate.getJdbcTemplate().queryForList("""
                    SELECT component FROM ways_vertices_pgr
                    WHERE component IS NOT NULL
                    GROUP BY component
                    ORDER BY count(*) DESC, component
                    LIMIT 1
                    """, Long.class);
            found = rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
        } catch (DataAccessException e) {
            found = Optional.empty();
        }
        if (found.isEmpty()) {
            log.warn("ways_vertices_pgr.component가 비어 있어 연결 요소를 가리지 않고 스냅합니다");
        }
        mainComponent = found;
        return found;
    }

    /** 스냅된 꼭짓점과 그 연결 요소 번호(component 정보가 없는 DB면 null). */
    record Snap(long nodeId, Long component) {
    }

    /** 연결 요소를 아는 두 꼭짓점이 서로 다른 요소에 있으면 false. 모르면(null) 탐색을 막지 않는다. */
    static boolean inSameComponent(Snap a, Snap b) {
        return a.component() == null || b.component() == null || a.component().equals(b.component());
    }

    /** 가장 가까운 꼭짓점 SQL. 본 연결망 번호가 있으면 그 요소의 꼭짓점만 본다(GIST KNN 순서 스캔 + 필터). */
    static String nearestNodeSql(boolean filterComponent) {
        return """
                SELECT
                    id,%s
                    ST_Distance(the_geom::geography,
                        ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)::geography) AS dist_m
                FROM ways_vertices_pgr
                %s
                ORDER BY the_geom <-> ST_SetSRID(ST_MakePoint(:lng, :lat), 4326)
                LIMIT 1
                """.formatted(filterComponent ? " component," : "", filterComponent ? "WHERE component = :component" : "");
    }

    private Snap findNearestNode(double lat, double lng) {
        Optional<Long> component = mainComponent();
        String sql = nearestNodeSql(component.isPresent());

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("lat", lat)
                .addValue("lng", lng);
        component.ifPresent(c -> params.addValue("component", c));

        Map<String, Object> row;
        try {
            row = jdbcTemplate.queryForMap(sql, params);
        } catch (EmptyResultDataAccessException e) {
            throw new ApiException(ErrorCode.ROUTE_NOT_FOUND, "경로 탐색 가능 구역이 아닙니다");
        }
        double distM = ((Number) row.get("dist_m")).doubleValue();

        if (distM > MAX_SNAP_DISTANCE_M) {
            throw new ApiException(ErrorCode.ROUTE_NOT_FOUND, "경로 탐색 가능 구역이 아닙니다");
        }

        Object snappedComponent = row.get("component");
        return new Snap(((Number) row.get("id")).longValue(),
                snappedComponent == null ? null : ((Number) snappedComponent).longValue());
    }
}
