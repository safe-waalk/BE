package com.safewalk.route;

import java.util.Arrays;

/**
 * 경로 탐색 모드와 pgr_dijkstra에 넘길 비용 식.
 * 비용 식은 이 enum 상수에서만 나오므로 SQL에 그대로 끼워 넣어도 외부 입력이 섞이지 않는다.
 */
public enum RouteMode {
    SAFE("COALESCE(safety_cost, cost)", "COALESCE(safety_cost, cost)"),
    SHORTEST("cost", "reverse_cost"),
    HEAT("heat_cost", "heat_cost"),
    RAIN("rain_cost", "rain_cost");

    private final String costExpression;
    private final String reverseCostExpression;

    RouteMode(String costExpression, String reverseCostExpression) {
        this.costExpression = costExpression;
        this.reverseCostExpression = reverseCostExpression;
    }

    public static boolean isSupported(String mode) {
        return Arrays.stream(values()).anyMatch(m -> m.name().equals(mode));
    }

    /**
     * 탐색 범위(envelope) 안의 간선만 pgr_dijkstra에 넘긴다. 서울 전역 그래프(수십만 간선)를 매 요청마다
     * 통째로 읽지 않기 위함이다. envelope 값은 서버가 계산한 double이라 외부 문자열이 섞이지 않는다.
     */
    String edgesSql(SearchEnvelope envelope) {
        return edgesSql(envelope, false);
    }

    String edgesSql(SearchEnvelope envelope, boolean night) {
        return edgesSql(envelope, night, false);
    }

    /**
     * 상황에 따라 비용에 배수를 더 얹는다.
     * 밤(night)에는 인적이 드문 지하 구간을 피한다.
     *  - 폭염(HEAT): 낮에는 지붕 있는 지하보도가 좋은 그늘이라 밤에만 보행자 지하보도를 피한다(지하차도는 비용 식에서 이미 피함).
     *  - 안전(SAFE): 밤 귀갓길이 목적이라 보행자 지하보도와 지하차도 옆 보도를 모두 피한다.
     * 호우 경보(rainAlert) 중에는 안전(SAFE) 경로도 침수 흔적 구역을 호우 경로와 같은 배수로 피한다.
     * 최단·호우 모드는 상황에 따라 바뀌지 않는다(호우 경로는 침수 회피가 이미 비용 식에 있다).
     */
    String edgesSql(SearchEnvelope envelope, boolean night, boolean rainAlert) {
        StringBuilder factor = new StringBuilder();
        if (night && this == HEAT) {
            factor.append(" * CASE WHEN underpass = 'PEDESTRIAN' THEN ").append(NIGHT_UNDERPASS_FACTOR).append(" ELSE 1 END");
        } else if (night && this == SAFE) {
            factor.append(" * CASE WHEN underpass IN ('PEDESTRIAN', 'ROAD') THEN ").append(NIGHT_UNDERPASS_FACTOR).append(" ELSE 1 END");
        }
        if (rainAlert && this == SAFE) {
            factor.append(" * CASE WHEN in_flood_zone THEN ").append(RAIN_ALERT_FLOOD_FACTOR).append(" ELSE 1 END");
        }
        return "SELECT gid AS id, source, target, " + costExpression + factor + " AS cost, "
                + reverseCostExpression + factor + " AS reverse_cost FROM ways"
                + " WHERE the_geom && " + envelope.toSql();
    }

    static final int NIGHT_UNDERPASS_FACTOR = 10;

    // compute_costs.sql의 rain_cost 침수 배수와 같은 값
    static final int RAIN_ALERT_FLOOD_FACTOR = 8;
}
